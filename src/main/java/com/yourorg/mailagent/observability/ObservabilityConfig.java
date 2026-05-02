package com.yourorg.mailagent.observability;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 可观测性配置，§2 + §8.1。
 * - Traces：当前使用 OpenTelemetry API + SLF4J 日志记录（生产环境接入 OTLP Collector）
 * - Metrics：Micrometer（自动暴露给 Prometheus via Actuator）
 * - Logs：SLF4J（接入 Loki）
 * - LLM 调用可观测字段在 OpenAiClient 中已实现（traceId/model/latencyMs/tokensIn/tokensOut/costEstimate）
 *
 * 生产部署时，将 OpenTelemetry SDK + OTLP Exporter 加入 classpath 并取消 noop 替换。
 */
@Configuration
public class ObservabilityConfig {

    private static final Logger log = LoggerFactory.getLogger(ObservabilityConfig.class);

    @Bean
    public Tracer tracer() {
        log.info("OpenTelemetry Tracer initialized (noop mode — add OTLP exporter for production)");
        return OpenTelemetry.noop().getTracer("mail-agent", "0.0.1");
    }
}
