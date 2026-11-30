import asyncio
from types import SimpleNamespace

from app.config import settings
from app.messaging import consumer as consumer_module


class FakeConsumer:
    instance = None

    def __init__(self, *args, **kwargs):
        self.kwargs = kwargs
        self.events: list[str] = []
        FakeConsumer.instance = self

    async def start(self):
        pass

    async def stop(self):
        pass

    async def commit(self):
        self.events.append("commit")

    def __aiter__(self):
        return self._messages()

    async def _messages(self):
        yield SimpleNamespace(value={"job_id": "job-1"}, partition=0, offset=7)


class FakeProducer:
    def __init__(self, *args, **kwargs):
        pass

    async def start(self):
        pass

    async def stop(self):
        pass

    async def send_and_wait(self, topic, value):
        FakeConsumer.instance.events.append(f"dlq:{topic}")


def _patch_kafka(monkeypatch):
    monkeypatch.setattr(consumer_module, "AIOKafkaConsumer", FakeConsumer)
    monkeypatch.setattr(consumer_module, "AIOKafkaProducer", FakeProducer)


def test_offset_is_committed_only_after_processing(monkeypatch):
    _patch_kafka(monkeypatch)

    async def fake_process(payload, notify_failure=True):
        FakeConsumer.instance.events.append("process")

    monkeypatch.setattr(consumer_module, "process_request", fake_process)

    asyncio.run(consumer_module.consume_requests())

    consumer = FakeConsumer.instance
    assert consumer.kwargs["enable_auto_commit"] is False
    assert consumer.kwargs["auto_offset_reset"] == "earliest"
    assert consumer.events == ["process", "commit"]


def test_failed_message_is_committed_after_dlq(monkeypatch):
    _patch_kafka(monkeypatch)
    monkeypatch.setattr(settings, "kafka_max_retries", 1)

    async def failing_process(payload, notify_failure=True):
        raise RuntimeError("boom")

    async def noop_report(job_id, error_code):
        pass

    monkeypatch.setattr(consumer_module, "process_request", failing_process)
    monkeypatch.setattr(consumer_module, "_safe_report_failed", noop_report)

    asyncio.run(consumer_module.consume_requests())

    assert FakeConsumer.instance.events == [f"dlq:{settings.kafka_dlq_topic}", "commit"]
