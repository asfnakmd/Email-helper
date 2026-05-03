package com.yourorg.mailagent.common.model;

import jakarta.persistence.*;
import java.time.Instant;

/** 工作流实例实体。currentState 为流程状态唯一真源（§3.4），禁止通过 Email.status 驱动状态迁移。 */
@Entity
@Table(name = "workflow_instances")
public class WorkflowInstance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "instance_id", nullable = false, length = 64)
    private String instanceId;

    @Column(name = "email_id", nullable = false)
    private Long emailId;

    @Column(name = "current_state", nullable = false, length = 32)
    private String currentState;

    @Column(name = "retry_count", nullable = false)
    private Integer retryCount = 0;

    @Column(name = "loop_count", nullable = false)
    private Integer loopCount = 0;

    @Column(name = "idempotency_key", length = 255)
    private String idempotencyKey;

    /** 审批修改意见（仅内存传递，不持久化）。 */
    @Transient
    private String correctionFeedback;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public WorkflowInstance() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getInstanceId() { return instanceId; }
    public void setInstanceId(String instanceId) { this.instanceId = instanceId; }

    public Long getEmailId() { return emailId; }
    public void setEmailId(Long emailId) { this.emailId = emailId; }

    public String getCurrentState() { return currentState; }
    public void setCurrentState(String currentState) { this.currentState = currentState; }

    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }

    public Integer getLoopCount() { return loopCount; }
    public void setLoopCount(Integer loopCount) { this.loopCount = loopCount; }

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }

    public String getCorrectionFeedback() { return correctionFeedback; }
    public void setCorrectionFeedback(String correctionFeedback) { this.correctionFeedback = correctionFeedback; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
