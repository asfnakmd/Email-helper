package com.yourorg.mailagent.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** 测试用 Echo 端点，供 IdempotencyIntegrationTest 使用。 */
@RestController
@RequestMapping("/api/v1/test")
public class TestEchoController {

    private final AtomicInteger callCount = new AtomicInteger(0);

    @PostMapping("/echo")
    public ResponseEntity<Map<String, Object>> echo(@RequestBody Map<String, Object> body) {
        int count = callCount.incrementAndGet();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("echo", body);
        result.put("callCount", count);
        result.put("timestamp", Instant.now().toString());
        return ResponseEntity.ok(result);
    }

    public int getCallCount() {
        return callCount.get();
    }
}
