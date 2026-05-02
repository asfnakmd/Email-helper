package com.yourorg.mailagent;

import com.yourorg.mailagent.api.TestEchoController;
import com.yourorg.mailagent.common.model.IdempotencyKeyRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** IdempotencyFilter 集成测试：验证幂等键拦截与响应缓存。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local-test")
class IdempotencyIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestEchoController testController;

    @Autowired
    private IdempotencyKeyRepository repository;

    @Test
    void shouldReturnSameResponseForDuplicateIdempotencyKey() {
        String idempotencyKey = UUID.randomUUID().toString();
        String requestBody = "{\"message\":\"hello\"}";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Idempotency-Key", idempotencyKey);

        HttpEntity<String> entity = new HttpEntity<>(requestBody, headers);

        // 第一次请求
        ResponseEntity<String> response1 = restTemplate.postForEntity(
                "/api/v1/test/echo", entity, String.class);

        assertThat(response1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response1.getBody()).contains("hello");
        assertThat(response1.getBody()).contains("\"callCount\":1");

        // 第二次请求（相同幂等键）
        ResponseEntity<String> response2 = restTemplate.postForEntity(
                "/api/v1/test/echo", entity, String.class);

        assertThat(response2.getStatusCode()).isEqualTo(HttpStatus.OK);
        // 返回缓存的第一次响应，callCount 仍为 1
        assertThat(response2.getBody()).isEqualTo(response1.getBody());
        assertThat(response2.getBody()).contains("\"callCount\":1");
    }

    @Test
    void shouldAllowDifferentKeysToExecuteNormally() {
        String requestBody = "{\"message\":\"world\"}";

        String key1 = UUID.randomUUID().toString();
        HttpHeaders headers1 = new HttpHeaders();
        headers1.setContentType(MediaType.APPLICATION_JSON);
        headers1.set("X-Idempotency-Key", key1);

        String key2 = UUID.randomUUID().toString();
        HttpHeaders headers2 = new HttpHeaders();
        headers2.setContentType(MediaType.APPLICATION_JSON);
        headers2.set("X-Idempotency-Key", key2);

        ResponseEntity<String> r1 = restTemplate.postForEntity(
                "/api/v1/test/echo", new HttpEntity<>(requestBody, headers1), String.class);
        ResponseEntity<String> r2 = restTemplate.postForEntity(
                "/api/v1/test/echo", new HttpEntity<>(requestBody, headers2), String.class);

        // 不同 key 各自执行，callCount 不同
        assertThat(r1.getBody()).contains("\"callCount\":");
        assertThat(r2.getBody()).contains("\"callCount\":");
        assertThat(r1.getBody()).isNotEqualTo(r2.getBody());
    }

    @Test
    void shouldPassThroughWhenNoIdempotencyKeyHeader() {
        String requestBody = "{\"message\":\"no-key\"}";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        HttpEntity<String> entity = new HttpEntity<>(requestBody, headers);

        ResponseEntity<String> r1 = restTemplate.postForEntity(
                "/api/v1/test/echo", entity, String.class);
        ResponseEntity<String> r2 = restTemplate.postForEntity(
                "/api/v1/test/echo", entity, String.class);

        // 无幂等键，每次都是新请求，callCount 递增
        assertThat(r1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r1.getBody()).isNotEqualTo(r2.getBody());
    }
}
