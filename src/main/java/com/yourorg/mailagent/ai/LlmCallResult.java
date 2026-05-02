package com.yourorg.mailagent.ai;

/** LLM 调用结果，包含 §8.1 要求的全部可观测性字段。 */
public class LlmCallResult<T> {

    private final String traceId;
    private final String model;
    private final long latencyMs;
    private final int tokensIn;
    private final int tokensOut;
    private final double costEstimate;
    private final T parsedResponse;
    private final String rawContent;

    public LlmCallResult(String traceId, String model, long latencyMs, int tokensIn,
                         int tokensOut, double costEstimate, T parsedResponse, String rawContent) {
        this.traceId = traceId;
        this.model = model;
        this.latencyMs = latencyMs;
        this.tokensIn = tokensIn;
        this.tokensOut = tokensOut;
        this.costEstimate = costEstimate;
        this.parsedResponse = parsedResponse;
        this.rawContent = rawContent;
    }

    public String traceId() { return traceId; }
    public String model() { return model; }
    public long latencyMs() { return latencyMs; }
    public int tokensIn() { return tokensIn; }
    public int tokensOut() { return tokensOut; }
    public double costEstimate() { return costEstimate; }
    public T parsedResponse() { return parsedResponse; }
    public String rawContent() { return rawContent; }
}
