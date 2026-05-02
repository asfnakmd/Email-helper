package com.yourorg.mailagent.config;

import com.yourorg.mailagent.common.model.IdempotencyKey;
import com.yourorg.mailagent.common.model.IdempotencyKeyRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * 幂等键拦截过滤器，§3.6。
 * 基于请求头 X-Idempotency-Key 实现幂等性：
 * - 首次请求：执行业务逻辑，缓存响应体，写入 idempotency_keys 表
 * - 重复请求：返回缓存的响应体，跳过业务逻辑
 * 幂等键有效期 24 小时。
 */
@Component
public class IdempotencyFilter extends OncePerRequestFilter {

    private final IdempotencyKeyRepository repository;

    public IdempotencyFilter(IdempotencyKeyRepository repository) {
        this.repository = repository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String key = request.getHeader("X-Idempotency-Key");
        if (key == null || key.isBlank()) {
            chain.doFilter(request, response);
            return;
        }

        String scope = request.getRequestURI();

        // 检查是否已有缓存响应
        Optional<IdempotencyKey> existing = repository.findByKeyAndScope(key.trim(), scope);
        if (existing.isPresent() && !existing.get().isExpired()) {
            IdempotencyKey record = existing.get();
            String cachedBody = record.getResponseBody();
            if (cachedBody != null) {
                response.setStatus(HttpStatus.OK.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write(cachedBody);
                return;
            }
        }

        // 首次请求：包装 request/response 以捕获内容
        ContentCachingRequestWrapper requestWrapper = new ContentCachingRequestWrapper(request);
        ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);

        chain.doFilter(requestWrapper, responseWrapper);

        // 仅缓存成功的响应
        int status = responseWrapper.getStatus();
        if (status >= 200 && status < 300) {
            byte[] requestBytes = requestWrapper.getContentAsByteArray();
            String requestHash = DigestUtils.md5DigestAsHex(requestBytes);
            byte[] responseBytes = responseWrapper.getContentAsByteArray();
            String responseBody = new String(responseBytes, StandardCharsets.UTF_8);

            IdempotencyKey record = new IdempotencyKey();
            record.setKey(key.trim());
            record.setScope(scope);
            record.setRequestHash(requestHash);
            record.setResponseBody(responseBody);
            record.setExpiredAt(Instant.now().plus(24, ChronoUnit.HOURS));
            repository.save(record);
        }

        responseWrapper.copyBodyToResponse();
    }
}
