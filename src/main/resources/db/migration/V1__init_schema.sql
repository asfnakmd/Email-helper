-- ============================================================
-- V1: Core schema — emails, workflow, drafts, reviews,
--     approval_tasks, memory_preferences, outbox, idempotency
-- 严格遵循 java-mail-agent-rules.md §3 各节约束
-- ============================================================

-- 3.1 MySQL 职责：用户/租户/邮箱配置
-- emails 表是邮件聚合根，Email.status 为查询投影字段（§3.4）
CREATE TABLE emails (
    id              BIGINT          AUTO_INCREMENT PRIMARY KEY,
    tenant_id       VARCHAR(64)     NOT NULL,
    message_id      VARCHAR(255)    NOT NULL,
    thread_id       VARCHAR(255)    NULL,
    sender_email    VARCHAR(255)    NOT NULL,
    sender_name     VARCHAR(255)    NULL,
    recipient_email VARCHAR(255)    NOT NULL,
    subject         VARCHAR(512)    NULL,
    body            LONGTEXT        NULL,
    status          VARCHAR(32)     NOT NULL DEFAULT 'INGESTED',
    data_version    BIGINT          NOT NULL DEFAULT 0,
    state_version   BIGINT          NOT NULL DEFAULT 0,
    indexed_at      TIMESTAMP       NULL,
    received_at     TIMESTAMP       NULL,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_tenant_message (tenant_id, message_id),
    INDEX      idx_tenant_status  (tenant_id, status),
    INDEX      idx_thread_id      (thread_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3.4 状态真源：WorkflowInstance.currentState 是流程状态唯一真源
CREATE TABLE workflow_instances (
    id               BIGINT          AUTO_INCREMENT PRIMARY KEY,
    instance_id      VARCHAR(64)     NOT NULL,
    email_id         BIGINT          NOT NULL,
    current_state    VARCHAR(32)     NOT NULL DEFAULT 'INGESTED',
    retry_count      INT             NOT NULL DEFAULT 0,
    loop_count       INT             NOT NULL DEFAULT 0,
    idempotency_key  VARCHAR(255)    NULL,
    created_at       TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_instance_id (instance_id),
    UNIQUE KEY uk_email_id    (email_id),
    INDEX      idx_current_state (current_state),
    CONSTRAINT fk_wf_email FOREIGN KEY (email_id) REFERENCES emails(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 分类结果，关联 triage 阶段
CREATE TABLE classifications (
    id              BIGINT          AUTO_INCREMENT PRIMARY KEY,
    email_id        BIGINT          NOT NULL,
    category        VARCHAR(32)     NOT NULL,
    confidence      DOUBLE          NULL,
    model           VARCHAR(64)     NULL,
    prompt_key      VARCHAR(64)     NULL,
    prompt_version  VARCHAR(16)     NULL,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_class_email FOREIGN KEY (email_id) REFERENCES emails(id),
    INDEX idx_email_id (email_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 草稿实体。§6.9：Draft.version 仅表示内容版本号，不得用于流程控制
CREATE TABLE drafts (
    id          BIGINT          AUTO_INCREMENT PRIMARY KEY,
    email_id    BIGINT          NOT NULL,
    content     LONGTEXT        NULL,
    tone        VARCHAR(32)     NULL,
    model       VARCHAR(64)     NULL,
    version     INT             NOT NULL DEFAULT 1,
    status      VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    created_at  TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_draft_email FOREIGN KEY (email_id) REFERENCES emails(id),
    INDEX idx_email_id (email_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 评审实体。§6.9：Review.loopCount 作为回流轮次唯一语义来源
CREATE TABLE reviews (
    id          BIGINT          AUTO_INCREMENT PRIMARY KEY,
    draft_id    BIGINT          NOT NULL,
    score       DOUBLE          NULL,
    verdict     VARCHAR(32)     NULL,
    feedback    TEXT            NULL,
    loop_count  INT             NOT NULL DEFAULT 0,
    reviewed_at TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_review_draft FOREIGN KEY (draft_id) REFERENCES drafts(id),
    INDEX idx_draft_id (draft_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 6.7 人工审批任务
CREATE TABLE approval_tasks (
    id                    BIGINT          AUTO_INCREMENT PRIMARY KEY,
    task_id               VARCHAR(64)     NOT NULL,
    workflow_instance_id  VARCHAR(64)     NOT NULL,
    email_id              BIGINT          NOT NULL,
    draft_id              BIGINT          NOT NULL,
    status                VARCHAR(32)     NOT NULL DEFAULT 'PENDING',
    reason                TEXT            NULL,
    assignee              VARCHAR(255)    NULL,
    created_at            TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at            TIMESTAMP       NULL,
    UNIQUE KEY uk_task_id (task_id),
    CONSTRAINT fk_approval_email FOREIGN KEY (email_id) REFERENCES emails(id),
    CONSTRAINT fk_approval_draft FOREIGN KEY (draft_id) REFERENCES drafts(id),
    INDEX idx_workflow_instance (workflow_instance_id),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- §9 长期记忆：结构化偏好存储（MySQL 侧）
CREATE TABLE memory_preferences (
    id               BIGINT          AUTO_INCREMENT PRIMARY KEY,
    tenant_id        VARCHAR(64)     NOT NULL,
    user_id          VARCHAR(64)     NOT NULL,
    tone             VARCHAR(32)     NULL,
    signature        TEXT            NULL,
    forbidden_terms  JSON            NULL,
    approval_policy  VARCHAR(32)     NULL,
    created_at       TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_tenant_user (tenant_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3.5 Outbox 事件表（应用层 Outbox + 定时轮询）
CREATE TABLE outbox_events (
    id            BIGINT          AUTO_INCREMENT PRIMARY KEY,
    event_id      VARCHAR(64)     NOT NULL,
    tenant_id     VARCHAR(64)     NOT NULL,
    aggregate_id  VARCHAR(128)    NOT NULL,
    event_type    VARCHAR(64)     NOT NULL,
    payload       JSON            NULL,
    created_at    TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at  TIMESTAMP       NULL,
    UNIQUE KEY uk_event_id (event_id),
    INDEX idx_published (published_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3.6 幂等键存储，API/事件幂等键默认保留 24 小时
CREATE TABLE idempotency_keys (
    id               BIGINT          AUTO_INCREMENT PRIMARY KEY,
    idempotency_key  VARCHAR(128)    NOT NULL,
    scope            VARCHAR(64)     NOT NULL,
    request_hash     VARCHAR(255)    NOT NULL,
    created_at       TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expired_at       TIMESTAMP       NOT NULL,
    UNIQUE KEY uk_key_scope (idempotency_key, scope),
    INDEX idx_expired_at (expired_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
