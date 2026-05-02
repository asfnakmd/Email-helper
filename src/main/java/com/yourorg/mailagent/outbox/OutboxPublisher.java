package com.yourorg.mailagent.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourorg.mailagent.common.model.OutboxEvent;
import com.yourorg.mailagent.common.model.OutboxEventRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Outbox 发布器，§3.5。
 * 负责将事件写入 outbox_events 表，保证至少一次投递。
 * 异步索引同步到 ES 由定时轮询任务负责，本阶段仅实现写入与标记已发布。
 */
@Service
public class OutboxPublisher {

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public OutboxPublisher(OutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void publish(String eventType, String tenantId, String aggregateId, Object payload) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId(UUID.randomUUID().toString());
        event.setTenantId(tenantId);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(toJson(payload));
        repository.save(event);
    }

    @Transactional
    public boolean markPublished(String eventId) {
        return repository.findByEventId(eventId).map(e -> {
            e.setPublishedAt(Instant.now());
            repository.save(e);
            return true;
        }).orElse(false);
    }

    public List<OutboxEvent> findUnpublished(int limit) {
        return repository.findByPublishedAtIsNullOrderByCreatedAtAsc(PageRequest.ofSize(limit));
    }

    private String toJson(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize outbox payload", e);
        }
    }
}
