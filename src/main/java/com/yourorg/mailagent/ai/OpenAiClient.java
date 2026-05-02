package com.yourorg.mailagent.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourorg.mailagent.common.exception.IntegrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OpenAI LLM 调用客户端。§8 所有硬约束。
 * 使用 RestTemplate + 手动 JSON 解析，避免消息转换器兼容问题。
 */
@Service
public class OpenAiClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiClient.class);
    private static final double COST_PER_1K_INPUT = 0.0025;
    private static final double COST_PER_1K_OUTPUT = 0.01;

    private final RestTemplate restTemplate;
    private final OpenAiProperties properties;
    private final ObjectMapper objectMapper;

    public OpenAiClient(OpenAiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restTemplate = new RestTemplate();
    }

    /** 调用 LLM，返回结构化结果。 */
    public <T> LlmCallResult<T> call(String promptKey, String promptVersion,
                                      String systemPrompt, String userPrompt,
                                      Class<T> responseType, T fallbackOnParseError) {
        String traceId = UUID.randomUUID().toString();
        long start = System.currentTimeMillis();

        Map<String, Object> requestBody = Map.of(
                "model", properties.getModel(),
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                ),
                "temperature", 0.1
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(properties.getApiKey());
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    properties.getBaseUrl() + "/v1/chat/completions",
                    HttpMethod.POST, entity, String.class);

            long latencyMs = System.currentTimeMillis() - start;
            Map<String, Object> body = objectMapper.readValue(response.getBody(),
                    new TypeReference<Map<String, Object>>() {});
            return parseResponse(body, traceId, latencyMs, promptKey, promptVersion,
                    responseType, fallbackOnParseError);

        } catch (Exception e) {
            long latencyMs = System.currentTimeMillis() - start;
            log.error("LLM call failed traceId={} latencyMs={} promptKey={}: {}",
                    traceId, latencyMs, promptKey, e.getMessage());
            throw new IntegrationException("LLM call failed: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private <T> LlmCallResult<T> parseResponse(Map<String, Object> response, String traceId,
                                                long latencyMs, String promptKey,
                                                String promptVersion, Class<T> responseType,
                                                T fallbackOnParseError) {
        String model = (String) response.getOrDefault("model", properties.getModel());

        List<Map<String, Object>> choices = (List<Map<String, Object>>) response.get("choices");
        Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
        String content = (String) message.get("content");

        Map<String, Object> usage = (Map<String, Object>) response.get("usage");
        int tokensIn = usage != null ? ((Number) usage.get("prompt_tokens")).intValue() : 0;
        int tokensOut = usage != null ? ((Number) usage.get("completion_tokens")).intValue() : 0;
        double costEstimate = (tokensIn / 1000.0) * COST_PER_1K_INPUT
                + (tokensOut / 1000.0) * COST_PER_1K_OUTPUT;

        log.info("LLM call traceId={} model={} latencyMs={} tokensIn={} tokensOut={} costEstimate={} promptKey={} promptVersion={}",
                traceId, model, latencyMs, tokensIn, tokensOut,
                String.format("%.6f", costEstimate), promptKey, promptVersion);

        T parsed = safeParse(content, responseType, fallbackOnParseError);
        return new LlmCallResult<>(traceId, model, latencyMs, tokensIn, tokensOut,
                costEstimate, parsed, content);
    }

    private <T> T safeParse(String content, Class<T> type, T fallback) {
        if (content == null || content.isBlank()) {
            log.warn("LLM returned empty content, using fallback");
            return fallback;
        }
        try {
            String json = extractJson(content);
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            log.warn("Failed to parse LLM response as {}: {}. Raw: {}", type.getSimpleName(),
                    e.getMessage(), content);
            if (fallback != null) {
                return fallback;
            }
            throw new IntegrationException("LLM returned unparseable response");
        }
    }

    /** 从 LLM 输出中提取 JSON（处理 markdown code block 包裹等情况）。 */
    static String extractJson(String content) {
        if (content == null || content.isBlank()) return "{}";
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int start = trimmed.indexOf("\n");
            int end = trimmed.lastIndexOf("```");
            if (start >= 0 && end > start) {
                trimmed = trimmed.substring(start + 1, end).trim();
            }
        }
        int braceStart = trimmed.indexOf('{');
        int braceEnd = trimmed.lastIndexOf('}');
        if (braceStart >= 0 && braceEnd > braceStart) {
            return trimmed.substring(braceStart, braceEnd + 1);
        }
        return trimmed;
    }
}
