package com.yourorg.mailagent.common.model;

import jakarta.persistence.*;
import java.time.Instant;

/** 邮件分类结果。category 取值决定 §6.2 路由：SPAM->ARCHIVED, NOTIFICATION->SUMMARIZED, REPLY_REQUIRED->DRAFTED。 */
@Entity
@Table(name = "classifications")
public class Classification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email_id", nullable = false)
    private Long emailId;

    @Column(nullable = false, length = 32)
    private String category;

    @Column
    private Double confidence;

    @Column(length = 64)
    private String model;

    @Column(name = "prompt_key", length = 64)
    private String promptKey;

    @Column(name = "prompt_version", length = 16)
    private String promptVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Classification() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getEmailId() { return emailId; }
    public void setEmailId(Long emailId) { this.emailId = emailId; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public String getPromptKey() { return promptKey; }
    public void setPromptKey(String promptKey) { this.promptKey = promptKey; }

    public String getPromptVersion() { return promptVersion; }
    public void setPromptVersion(String promptVersion) { this.promptVersion = promptVersion; }

    public Instant getCreatedAt() { return createdAt; }
}
