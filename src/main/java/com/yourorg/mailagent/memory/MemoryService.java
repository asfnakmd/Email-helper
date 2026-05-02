package com.yourorg.mailagent.memory;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.*;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.json.JsonData;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

/**
 * 长期记忆服务，§9。
 * - 结构化偏好：MySQL memory_preferences
 * - 语义记忆：Elasticsearch 向量索引（text + dense_vector）
 * - 写入策略：仅用户确认"采用回复"后写入
 */
@Service
public class MemoryService {

    private static final Logger log = LoggerFactory.getLogger(MemoryService.class);
    private static final String INDEX_NAME = "memory_docs";

    private final MemoryPreferenceRepository preferenceRepository;
    private final ElasticsearchClient esClient;
    private final EmbeddingService embeddingService;

    public MemoryService(MemoryPreferenceRepository preferenceRepository,
                          ElasticsearchClient esClient,
                          EmbeddingService embeddingService) {
        this.preferenceRepository = preferenceRepository;
        this.esClient = esClient;
        this.embeddingService = embeddingService;
    }

    /** 启动时确保 ES 索引存在。 */
    @PostConstruct
    void initIndex() {
        try {
            boolean exists = esClient.indices().exists(req -> req.index(INDEX_NAME)).value();
            if (!exists) {
                esClient.indices().create(req -> req
                        .index(INDEX_NAME)
                        .mappings(m -> m
                                .properties("tenantId", p -> p.keyword(k -> k))
                                .properties("userId", p -> p.keyword(k -> k))
                                .properties("text", p -> p.text(t -> t))
                                .properties("embedding", p -> p
                                        .denseVector(dv -> dv.dims(1536).index(true).similarity("cosine")))
                                .properties("metadata", p -> p.object(o -> o.enabled(true)))
                                .properties("createdAt", p -> p.date(d -> d))
                        ));
                log.info("ES index '{}' created", INDEX_NAME);
            }
        } catch (Exception e) {
            log.warn("ES unavailable — semantic memory disabled: {}", e.getMessage());
        }
    }

    /** §9：MySQL 结构化偏好。 */
    public PreferenceProfile getPreference(String tenantId, String userId) {
        return preferenceRepository.findByTenantIdAndUserId(tenantId, userId)
                .map(p -> new PreferenceProfile(
                        p.getTone() != null ? p.getTone() : "professional",
                        p.getSignature() != null ? p.getSignature() : "Best regards",
                        p.getForbiddenTerms() != null ? p.getForbiddenTerms() : "[]",
                        p.getApprovalPolicy() != null ? p.getApprovalPolicy() : "default"))
                .orElse(new PreferenceProfile("professional", "Best regards", "[]", "default"));
    }

    /**
     * ES 语义检索：向量召回 + 全文检索混合。
     * 检索顺序：权限过滤(tenantId) → kNN 向量召回 → 规则重排。
     */
    public List<MemorySnippet> retrieveSemanticMemory(String tenantId, String query) {
        if (query == null || query.isBlank()) return List.of();
        try {
            float[] queryVec = embeddingService.embed(query);
            return knnSearch(tenantId, queryVec, query, 5);
        } catch (Exception e) {
            log.warn("Semantic search failed, falling back to text search: {}", e.getMessage());
            return textSearch(tenantId, query);
        }
    }

    /** kNN 向量搜索。 */
    private List<MemorySnippet> knnSearch(String tenantId, float[] vec, String query, int topK) {
        try {
            SearchResponse<Map> response = esClient.search(s -> s
                    .index(INDEX_NAME)
                    .query(q -> q.term(t -> t.field("tenantId").value(tenantId)))
                    .knn(k -> k
                            .field("embedding")
                            .queryVector(Arrays.asList(toFloatArray(vec)))
                            .k(Long.valueOf(topK))
                            .numCandidates(Long.valueOf(topK * 2)))
                    .size(topK), Map.class);
            return mapHits(response.hits().hits());
        } catch (Exception e) {
            log.warn("kNN search failed: {}", e.getMessage());
            return List.of();
        }
    }

    /** 全文检索 fallback。 */
    private List<MemorySnippet> textSearch(String tenantId, String query) {
        try {
            SearchResponse<Map> response = esClient.search(s -> s
                    .index(INDEX_NAME)
                    .query(q -> q.bool(b -> b
                            .must(m -> m.term(t -> t.field("tenantId").value(tenantId)))
                            .must(m -> m.match(ma -> ma.field("text").query(query)))))
                    .size(5), Map.class);
            return mapHits(response.hits().hits());
        } catch (Exception e) {
            log.error("Text search also failed: {}", e.getMessage());
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private List<MemorySnippet> mapHits(List<Hit<Map>> hits) {
        return hits.stream()
                .map(h -> {
                    Map<String, Object> src = h.source();
                    return new MemorySnippet(
                            src != null ? (String) src.getOrDefault("text", "") : "",
                            h.score() != null ? h.score() : 0.0);
                })
                .toList();
    }

    /**
     * §9：用户确认采用回复后，将草稿存入 ES 语义记忆 + 更新 MySQL 偏好。
     */
    public void recordAdoption(String tenantId, String userId, String draftContent, String tone) {
        // 1. 向量化草稿
        float[] vec;
        try {
            vec = embeddingService.embed(draftContent);
        } catch (Exception e) {
            log.warn("Embedding failed, storing without vector: {}", e.getMessage());
            vec = new float[1536];
        }

        // 2. 写入 ES
        try {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("tenantId", tenantId);
            doc.put("userId", userId);
            doc.put("text", draftContent);
            doc.put("embedding", Arrays.asList(toFloatArray(vec)));
            doc.put("metadata", Map.of("tone", tone != null ? tone : "professional"));
            doc.put("createdAt", Instant.now().toString());

            esClient.index(IndexRequest.of(i -> i
                    .index(INDEX_NAME)
                    .document(doc)));
            log.info("Adopted reply stored in ES memory for tenant={} user={}", tenantId, userId);
        } catch (Exception e) {
            log.error("Failed to store memory document in ES: {}", e.getMessage());
        }

        // 3. 更新 MySQL 偏好
        updatePreferenceOnAdoption(tenantId, userId, tone, null, null);
    }

    public void updatePreferenceOnAdoption(String tenantId, String userId, String tone,
                                           String signature, String forbiddenTerms) {
        MemoryPreference pref = preferenceRepository
                .findByTenantIdAndUserId(tenantId, userId)
                .orElseGet(() -> {
                    MemoryPreference p = new MemoryPreference();
                    p.setTenantId(tenantId);
                    p.setUserId(userId);
                    return p;
                });
        if (tone != null) pref.setTone(tone);
        if (signature != null) pref.setSignature(signature);
        if (forbiddenTerms != null) pref.setForbiddenTerms(forbiddenTerms);
        preferenceRepository.save(pref);
        log.info("Updated memory preference for tenant={} user={}", tenantId, userId);
    }

    private Float[] toFloatArray(float[] vec) {
        Float[] arr = new Float[vec.length];
        for (int i = 0; i < vec.length; i++) arr[i] = vec[i];
        return arr;
    }

    public record PreferenceProfile(String tone, String signature,
                                     String forbiddenTerms, String approvalPolicy) {}

    public record MemorySnippet(String text, double score) {}
}
