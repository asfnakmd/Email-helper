# Java Mail Agent

基于 Java 17 + Spring Boot 3.5 + DeepSeek LLM 的智能邮件 Agent 系统。自动拉取 IMAP 邮件 → AI 分类 → 生成回复草稿 → 人工审批 → SMTP 发送。

## 架构

```mermaid
graph TD
    A[QQ邮箱/IMAP] -->|每30s轮询| B[EmailSyncService]
    B --> C[MailFetchService]
    C --> D[MailAgentWorkflow]

    D --> E[INGESTED]
    E -->|classify| F[TriageClassifierWorker]
    F -->|DeepSeek LLM| G[REPLY_REQUIRED / SPAM / NOTIFICATION]

    G -->|REPLY_REQUIRED| H[DRAFTED]
    H -->|generate| I[DraftGenerationWorker]
    I -->|DeepSeek LLM + 记忆| J[Draft]

    J --> K[REVIEWED]
    K -->|judge| L[ReviewWorker]
    L -->|score>=4.2| M{ApprovalPolicy}
    L -->|score<4.2 & loop<2| H

    M -->|敏感/外部| N[WAITING_APPROVAL]
    M -->|正常| O[APPROVED]

    N -->|API approve| O
    N -->|API reject| P[REJECTED]
    N -->|API changes| H

    O --> Q[SendEmailWorker]
    Q -->|SMTP| R[SENT ✓]

    subgraph Memory
        S[(MySQL Preferences)]
        T[ES Vector Search]
        U[DashScope Embedding]
    end

    I -.-> S
    I -.-> T
    I -.-> U

    subgraph Infrastructure
        V[IdempotencyFilter]
        W[OutboxPublisher]
        X[OpenTelemetry]
        Y[WebSocket Notify]
    end

    D --> V
    D --> W
    N --> Y
```

## 快速启动

### 环境

- JDK 17+
- MySQL 8.x
- Redis (可选)
- Elasticsearch 8.x (可选，语义记忆降级可用)

### 配置

```bash
# MySQL
export DB_PASSWORD=your_password

# DeepSeek API
export OPENAI_API_KEY=sk-your-key
export OPENAI_BASE_URL=https://api.deepseek.com
export OPENAI_MODEL=deepseek-chat

# QQ邮箱 IMAP/SMTP
export QQ_EMAIL=your-email@qq.com
```

所有配置见 `src/main/resources/application.yml`。

### 运行

```bash
# 创建数据库
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS mail_agent CHARACTER SET utf8mb4;"

# 编译测试
./mvnw clean test

# 启动（端口 9797）
./mvnw spring-boot:run
```

## 项目结构（60 个 Java 源文件）

```
mail-agent/
├── MailAgentApplication.java        # 启动入口 @EnableScheduling
├── ai/                              # LLM 客户端
│   ├── OpenAiClient.java            # DeepSeek API (RestTemplate + 手动 JSON)
│   ├── OpenAiProperties.java        # mail.agent.openai.*
│   └── LlmCallResult.java           # <T> traceId/model/latency/tokens/cost
├── api/                             # REST API
│   ├── ApprovalController.java      # 审批 approve/reject/request-changes
│   ├── MailAgentController.java     # 邮件/工作流 CRUD + inbox sync
│   └── TestEchoController.java      # 幂等测试 Echo
├── approval/                        # 审批模块 §6.4 §6.7 §7.7
│   ├── ApprovalPolicy.java          # 敏感关键词检测 + 高风险外部域
│   ├── ApprovalService.java         # 审批任务 CRUD + Outbox 通知
│   └── NotificationService.java     # WebSocket 实时推送
├── common/
│   ├── exception/                   # Domain/Integration/SystemException
│   └── model/                       # 9 个 JPA Entity + 8 个 Repository
├── config/                          # Spring 配置
│   ├── MailClientConfig.java        # IMAP Session + SMTP JavaMailSender
│   ├── MailClientProperties.java    # mail.agent.* 属性
│   ├── IdempotencyFilter.java       # X-Idempotency-Key 24h §3.6
│   ├── WebSocketConfig.java         # STOMP /ws/notifications
│   └── ElasticsearchConfig.java     # ES Client (HTTPS + 认证)
├── draft/
│   ├── DraftGenerationWorker.java   # DeepSeek 生成草稿 + 记忆融合
│   └── DraftGenerationService.java  # (骨架)
├── inbox/                           # 邮件接入
│   ├── MailFetchService.java        # IMAP 拉取 (重试2次 + MIME解析)
│   ├── EmailSyncService.java        # @Scheduled 30s 轮询 + autoAdvance
│   ├── InboxCompensationJob.java    # §7.6 每6h补偿
│   └── MailClient.java              # (骨架)
├── judge/                           # LLM-as-Judge
│   ├── LlmJudgeService.java         # §10.1 分类评估 + §10.2 草稿评分
│   ├── JudgeResult.java             # DTO
│   └── JudgeEvaluationRunner.java   # 离线评测 CLI
├── memory/                          # 长期记忆 §9
│   ├── MemoryService.java           # MySQL偏好 + ES向量召回 + 采纳写入
│   ├── MemoryPreference.java        # JPA Entity
│   ├── EmbeddingService.java        # DashScope text-embedding-v4
│   └── EmbeddingProperties.java     # embedding.* 属性
├── observability/
│   └── ObservabilityConfig.java     # OpenTelemetry Tracer (noop→OTLP)
├── outbox/
│   └── OutboxPublisher.java         # §3.5 至少一次投递
├── review/
│   ├── ReviewWorker.java            # §10.2 评分(1-5) + §6.3 回流(loopCount)
│   └── ReviewService.java           # (骨架)
├── send/
│   └── SendEmailWorker.java         # SMTP 真实发送 (sandbox模式跳过)
├── triage/                          # 邮件分类
│   ├── TriageClassifierWorker.java  # LLM 分类 + 自纠错 (§6.3)
│   ├── ClassificationResult.java    # DTO
│   └── Category.java                # SPAM/NOTIFICATION/REPLY_REQUIRED
└── workflow/                        # 自研状态机引擎
    ├── MailAgentWorkflow.java       # 核心编排 (start/advance/resumeAfterApproval)
    ├── WorkflowState.java           # 12 状态枚举
    ├── WorkflowEvent.java           # 13 事件枚举
    ├── Transition.java              # 迁移定义
    ├── Guard.java / Action.java     # 守卫/动作抽象
    ├── WorkflowContextKeys.java     # 上下文字段常量
    └── WorkflowEngine.java          # (骨架)
```

## API 端点

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/inbox/sync` | 手动触发邮件拉取 |
| GET | `/api/v1/workflows/{id}` | 查询工作流状态 |
| GET | `/api/v1/workflows` | 列出所有工作流 |
| GET | `/api/v1/emails/{id}` | 查询邮件详情 |
| GET | `/api/v1/approvals/pending` | 待审批列表 |
| POST | `/api/v1/approvals/{id}/approve` | 审批通过 → 自动 SMTP 发送 |
| POST | `/api/v1/approvals/{id}/reject` | 审批拒绝 |
| POST | `/api/v1/approvals/{id}/request-changes` | 要求修改 → 回 Draft 重生成 |
| WS | `/ws/notifications` | WebSocket 审批通知 |

## 完整工作流

```
QQ邮箱收到新邮件
 → EmailSyncService 30s轮询拉取
 → 幂等去重入库
 → MailAgentWorkflow.startWorkflow (INGESTED)
 → autoAdvance:
     INGESTED → TriageClassifierWorker (DeepSeek分类)
     TRIAGED → 路由 (REPLY_REQUIRED → DRAFTED)
     DRAFTED → DraftGenerationWorker (DeepSeek+记忆融合生成草稿)
     REVIEWED → ReviewWorker (Judge评分 1-5)
        score>=4.2 → ApprovalPolicy判断
           敏感 → WAITING_APPROVAL (创建审批任务 + WebSocket通知)
           正常 → APPROVED → SendEmailWorker (SMTP发送)
        score<4.2 & loop<2 → 自动回流重新生成
        loop>=2 → NEEDS_HUMAN_REVIEW
 → 人工审批:
     approve → APPROVED → SENT ✓
     reject → REJECTED
     request-changes → DRAFTED → 自动重生成 → 重评审 → 重回WAITING_APPROVAL
```

## 测试（31 个，全部通过）

| 测试类 | 数量 | 类型 |
|--------|------|------|
| `MailFetchServiceTest` | 6 | Mockito 单元测试 (IMAP) |
| `TriageClassifierWorkerTest` | 4 | WireMock 集成测试 (LLM) |
| `ReviewWorkerTest` | 5 | Mockito 单元测试 (Judge) |
| `EndToEndWorkflowTest` | 2 | WireMock 端到端 (INGESTED→WAITING_APPROVAL) |
| `ApprovalIntegrationTest` | 5 | 集成测试 (approve/reject/changes/policy) |
| `OutboxPublisherTest` | 4 | 集成测试 (Outbox) |
| `IdempotencyIntegrationTest` | 3 | 集成测试 (幂等) |
| `LocalStartupTest` | 2 | Flyway 建表验证 |

```bash
# 全部测试需要 MySQL
./mvnw test

# 仅 AI 测试 (H2 内存库，无需 MySQL)
./mvnw test -Dtest=TriageClassifierWorkerTest,ReviewWorkerTest,EndToEndWorkflowTest
```

## 关键设计决策

### 状态机 (§6)
- **currentState 真源**: `WorkflowInstance.currentState` 是唯一状态真源，`Email.status` 仅为查询投影 (§3.4)
- **自纠错回流**: 评审分数 < 4.2 且 `loopCount < 2` → 回到 DRAFTED 重新生成 (§6.3)
- **审批中断恢复**: `WAITING_APPROVAL` 仅可由审批事件恢复，校验 `taskId` 归属 (§6.7)

### LLM 调用 (§8)
- 所有调用记录: `traceId` / `model` / `latencyMs` / `tokensIn` / `tokensOut` / `costEstimate`
- Prompt 版本化存储在 `resources/prompts/`
- 降级: 主模型失败 → 备选模型 → 人工草稿模式 (§7.3)

### 记忆系统 (§9)
- MySQL: 结构化偏好 (语气/签名/禁用词/审批策略)
- ES: 向量索引 (DashScope text-embedding-v4 → kNN 搜索)
- 检索顺序: 权限过滤 → kNN 向量召回 → 规则重排
- 写入策略: 仅用户确认"采用回复"后写入

### 安全
- 邮箱凭据通过环境变量注入，不明文入库
- Sandbox 模式: 不发送真实邮件 (`mail.agent.sandbox: true`)
- 敏感关键词 (合同/财务/法务) 触发强制审批
- 幂等键 24h 有效期，防重复操作
- 审批动作全量审计
