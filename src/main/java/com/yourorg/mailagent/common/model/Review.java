package com.yourorg.mailagent.common.model;

import jakarta.persistence.*;
import java.time.Instant;

/** 评审实体。loopCount 是回流轮次唯一语义来源（§6.9）。 */
@Entity
@Table(name = "reviews")
public class Review {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "draft_id", nullable = false)
    private Long draftId;

    @Column
    private Double score;

    @Column(length = 32)
    private String verdict;

    @Column(columnDefinition = "TEXT")
    private String feedback;

    @Column(name = "loop_count", nullable = false)
    private Integer loopCount = 0;

    @Column(name = "reviewed_at", nullable = false)
    private Instant reviewedAt;

    @PrePersist
    void prePersist() {
        if (reviewedAt == null) reviewedAt = Instant.now();
    }

    public Review() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getDraftId() { return draftId; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }

    public Double getScore() { return score; }
    public void setScore(Double score) { this.score = score; }

    public String getVerdict() { return verdict; }
    public void setVerdict(String verdict) { this.verdict = verdict; }

    public String getFeedback() { return feedback; }
    public void setFeedback(String feedback) { this.feedback = feedback; }

    public Integer getLoopCount() { return loopCount; }
    public void setLoopCount(Integer loopCount) { this.loopCount = loopCount; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
}
