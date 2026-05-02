package com.yourorg.mailagent.common.model;

import jakarta.persistence.*;
import java.time.Instant;

/** 草稿实体。version 仅表示内容版本号（§6.9），不得用于流程控制判断。回流仅基于 Review.loopCount。 */
@Entity
@Table(name = "drafts")
public class Draft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email_id", nullable = false)
    private Long emailId;

    @Lob
    @Column(columnDefinition = "LONGTEXT")
    private String content;

    @Column(length = 32)
    private String tone;

    @Column(length = 64)
    private String model;

    @Column(nullable = false)
    private Integer version = 1;

    @Column(nullable = false, length = 32)
    private String status = "DRAFT";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Draft() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getEmailId() { return emailId; }
    public void setEmailId(Long emailId) { this.emailId = emailId; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getTone() { return tone; }
    public void setTone(String tone) { this.tone = tone; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Instant getCreatedAt() { return createdAt; }
}
