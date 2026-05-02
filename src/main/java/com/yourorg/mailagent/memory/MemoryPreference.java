package com.yourorg.mailagent.memory;

import jakarta.persistence.*;
import java.time.Instant;

/** 长期偏好记忆，MySQL 存储结构化偏好（§9）。仅用户确认"采用回复"后写入。 */
@Entity
@Table(name = "memory_preferences")
public class MemoryPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(length = 32)
    private String tone;

    @Column(columnDefinition = "TEXT")
    private String signature;

    @Column(name = "forbidden_terms", columnDefinition = "JSON")
    private String forbiddenTerms;

    @Column(name = "approval_policy", length = 32)
    private String approvalPolicy;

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

    public MemoryPreference() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getTone() { return tone; }
    public void setTone(String tone) { this.tone = tone; }

    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }

    public String getForbiddenTerms() { return forbiddenTerms; }
    public void setForbiddenTerms(String forbiddenTerms) { this.forbiddenTerms = forbiddenTerms; }

    public String getApprovalPolicy() { return approvalPolicy; }
    public void setApprovalPolicy(String approvalPolicy) { this.approvalPolicy = approvalPolicy; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
