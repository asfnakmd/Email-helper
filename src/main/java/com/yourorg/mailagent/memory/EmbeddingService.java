package com.yourorg.mailagent.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

/**
 * 文本向量化服务。
 * 默认使用 DeepSeek API（OpenAI-compatible /v1/embeddings 端点）。
 * 也可配置为阿里云 DashScope 或其他兼容服务。
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiUrl;
    private final String apiKey;
    private final String model;

    public EmbeddingService(EmbeddingProperties props, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.restTemplate = new RestTemplate();
        this.apiUrl = props.getUrl();
        this.apiKey = props.getKey();
        this.model = props.getModel();
    }

    /** 将文本转为向量。 */
    @SuppressWarnings("unchecked")
    public float[] embed(String text) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> body = Map.of(
                "model", model,
                "input", text
        );

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                    apiUrl + "/embeddings", HttpMethod.POST,
                    new HttpEntity<>(body, headers), Map.class);

            Map<String, Object> respBody = response.getBody();
            List<Map<String, Object>> data = (List<Map<String, Object>>) respBody.get("data");
            List<Double> embedding = (List<Double>) data.get(0).get("embedding");

            float[] vec = new float[embedding.size()];
            for (int i = 0; i < embedding.size(); i++) {
                vec[i] = embedding.get(i).floatValue();
            }
            log.debug("Embedding generated: model={} dims={}", model, vec.length);
            return vec;

        } catch (Exception e) {
            log.error("Embedding failed (returning zero vector): {}", e.getMessage());
            return new float[1536]; // fallback: zero vector of common dim size
        }
    }
}
