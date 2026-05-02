package com.yourorg.mailagent.triage;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** 邮件分类结果 DTO。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClassificationResult {

    @JsonProperty("category")
    private String category;

    @JsonProperty("confidence")
    private double confidence;

    @JsonProperty("reasoning")
    private String reasoning;

    private boolean afterRetry;
    private String traceId;

    public ClassificationResult() {}

    public ClassificationResult(String category, double confidence, String reasoning) {
        this.category = category;
        this.confidence = confidence;
        this.reasoning = reasoning;
    }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }

    public String getReasoning() { return reasoning; }
    public void setReasoning(String reasoning) { this.reasoning = reasoning; }

    public boolean isAfterRetry() { return afterRetry; }
    public void setAfterRetry(boolean afterRetry) { this.afterRetry = afterRetry; }

    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
}
