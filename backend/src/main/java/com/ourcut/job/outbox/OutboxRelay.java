package com.ourcut.job.outbox;

import com.ourcut.job.domain.ComposeJobStatus;
import com.ourcut.job.repository.ComposeJobRepository;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxEventRepository events;
    private final ComposeJobRepository jobs;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactionTemplate;
    private final String topic;
    private final int batchSize;
    private final Counter publishedCounter;
    private final Counter failedCounter;

    public OutboxRelay(OutboxEventRepository events,
                       ComposeJobRepository jobs,
                       KafkaTemplate<String, String> kafka,
                       TransactionTemplate transactionTemplate,
                       MeterRegistry meterRegistry,
                       @Value("${app.outbox.topic}") String topic,
                       @Value("${app.outbox.batch-size}") int batchSize) {
        this.events = events;
        this.jobs = jobs;
        this.kafka = kafka;
        this.transactionTemplate = transactionTemplate;
        this.publishedCounter = Counter.builder("outbox_publish_total")
            .description("Number of outbox events published to Kafka")
            .tag("topic", topic)
            .tag("result", "success")
            .register(meterRegistry);
        this.failedCounter = Counter.builder("outbox_publish_total")
            .description("Number of outbox events that failed to publish")
            .tag("topic", topic)
            .tag("result", "failure")
            .register(meterRegistry);
        this.topic = topic;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-ms}")
    public void relayPendingEvents() {
        // 같은 클래스 안의 호출은 @Transactional 프록시를 거치지 않으므로 트랜잭션을 직접 연다.
        // 행 잠금(SKIP LOCKED), 이벤트 상태, 잡 QUEUED 전이가 이 트랜잭션에서 함께 커밋된다.
        transactionTemplate.executeWithoutResult(status -> publish(events.lockReadyBatch(batchSize)));
    }

    public void publish(List<OutboxEvent> pending) {
        for (OutboxEvent event : pending) {
            try {
                var result = kafka.send(topic, event.getAggregateId().toString(), event.getPayload())
                    .get(5, TimeUnit.SECONDS);
                event.markPublished();
                events.save(event);
                jobs.findById(event.getAggregateId()).ifPresent(job -> {
                    if (job.getStatus() == ComposeJobStatus.PENDING) job.queue();
                });
                publishedCounter.increment();
                var metadata = result == null ? null : result.getRecordMetadata();
                log.info("outbox event published: eventId={}, aggregateId={}, topic={}, partition={}, offset={}",
                    event.getId(), event.getAggregateId(), topic,
                    metadataPartition(metadata), metadata == null ? -1L : metadata.offset());
            } catch (Exception exception) {
                event.markFailed(exception);
                events.save(event);
                failedCounter.increment();
                log.warn("outbox event publish failed: eventId={}, aggregateId={}, topic={}, retryCount={}, nextAttemptAt={}",
                    event.getId(), event.getAggregateId(), topic, event.getRetryCount(), event.getAvailableAt(), exception);
            }
        }
    }

    private static int metadataPartition(RecordMetadata metadata) {
        return metadata == null ? -1 : metadata.partition();
    }
}
