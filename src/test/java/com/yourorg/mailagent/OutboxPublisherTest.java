package com.yourorg.mailagent;

import com.yourorg.mailagent.common.model.OutboxEvent;
import com.yourorg.mailagent.common.model.OutboxEventRepository;
import com.yourorg.mailagent.outbox.OutboxPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** OutboxPublisher 单元测试：验证事件写入与标记已发布。 */
@SpringBootTest
@ActiveProfiles("local-test")
class OutboxPublisherTest {

    @Autowired
    private OutboxPublisher publisher;

    @Autowired
    private OutboxEventRepository repository;

    @AfterEach
    void cleanup() {
        repository.deleteAll();
    }

    @Test
    void shouldPersistOutboxEventWithCorrectFields() {
        publisher.publish("EMAIL_INGESTED", "tenant-1", "agg-email-42",
                Map.of("messageId", "msg-001", "subject", "Hello"));

        List<OutboxEvent> all = repository.findAll();
        OutboxEvent saved = all.stream()
                .filter(e -> "EMAIL_INGESTED".equals(e.getEventType()))
                .findFirst().orElseThrow();

        assertThat(saved.getTenantId()).isEqualTo("tenant-1");
        assertThat(saved.getAggregateId()).isEqualTo("agg-email-42");
        assertThat(saved.getPayload()).contains("msg-001");
        assertThat(saved.getPayload()).contains("Hello");
        assertThat(saved.getEventId()).isNotBlank();
        assertThat(saved.getPublishedAt()).isNull();
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    void shouldMarkEventAsPublished() {
        publisher.publish("DRAFT_GENERATED", "tenant-1", "agg-draft-7", "data");
        List<OutboxEvent> all = repository.findAll();
        String eventId = all.stream()
                .filter(e -> "DRAFT_GENERATED".equals(e.getEventType()))
                .findFirst().orElseThrow().getEventId();

        boolean marked = publisher.markPublished(eventId);
        assertThat(marked).isTrue();

        OutboxEvent updated = repository.findByEventId(eventId).orElseThrow();
        assertThat(updated.getPublishedAt()).isNotNull();
    }

    @Test
    void shouldReturnFalseWhenMarkingUnknownEvent() {
        boolean marked = publisher.markPublished("non-existent-event-id");
        assertThat(marked).isFalse();
    }

    @Test
    void shouldReturnUnpublishedEventsOrderedByCreatedAt() {
        publisher.publish("EVENT_A", "t1", "a1", "payload-a");
        publisher.publish("EVENT_B", "t1", "a2", "payload-b");
        publisher.publish("EVENT_C", "t1", "a3", "payload-c");

        List<OutboxEvent> unpublished = publisher.findUnpublished(10);

        assertThat(unpublished).hasSize(3);
        // 按 created_at ASC 排序
        assertThat(unpublished.get(0).getEventType()).isEqualTo("EVENT_A");
        assertThat(unpublished.get(1).getEventType()).isEqualTo("EVENT_B");
        assertThat(unpublished.get(2).getEventType()).isEqualTo("EVENT_C");
    }
}
