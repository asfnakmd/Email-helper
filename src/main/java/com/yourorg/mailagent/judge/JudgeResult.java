package com.yourorg.mailagent.judge;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** LLM-as-Judge 评审结果 DTO，§10.1。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class JudgeResult {

    @JsonProperty("score")
    private double score;

    @JsonProperty("correct")
    private boolean correct;

    @JsonProperty("suggestedCategory")
    private String suggestedCategory;

    @JsonProperty("feedback")
    private String feedback;

    private String traceId;

    public JudgeResult() {}

    public double getScore() { return score; }
    public void setScore(double score) { this.score = score; }

    public boolean isCorrect() { return correct; }
    public void setCorrect(boolean correct) { this.correct = correct; }

    public String getSuggestedCategory() { return suggestedCategory; }
    public void setSuggestedCategory(String suggestedCategory) { this.suggestedCategory = suggestedCategory; }

    public String getFeedback() { return feedback; }
    public void setFeedback(String feedback) { this.feedback = feedback; }

    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
}
