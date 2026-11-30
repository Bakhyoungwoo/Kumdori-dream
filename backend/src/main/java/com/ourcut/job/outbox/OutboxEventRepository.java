package com.ourcut.job.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    // backend 인스턴스가 여러 개여도 같은 이벤트를 중복 발행하지 않도록, 다른 트랜잭션이 잠근 행은 건너뛴다.
    @Query(value = """
        select * from outbox_events
        where status in ('PENDING', 'FAILED')
          and available_at <= now()
        order by created_at asc
        limit :limit
        for update skip locked
        """, nativeQuery = true)
    List<OutboxEvent> lockReadyBatch(@Param("limit") int limit);
}
