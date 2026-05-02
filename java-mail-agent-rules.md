# java-mail-agent-rules.md

## 1. 目标范围
构建基于 Java 的智能邮件 Agent 系统，支持：
- 邮件自动分类：`spam` / `notification` / `reply_required`
- 智能回复生成
- 三阶段工作流：`Triage -> Draft -> Review`
- 条件路由与自纠错回流
- Human-in-the-Loop 审批（敏感操作必须人工确认）
- 长期记忆（学习用户偏好）
- LLM-as-Judge 评估：分类准确率 >= 95%，回复质量 >= 4.2/5

---

## 2. 技术选型（已确认）

- **JDK**: 17 (LTS)
- **Framework**: Spring Boot 3.x
- **Workflow Engine**: 自研状态机引擎（模拟 LangGraph：节点执行 + 条件路由 + 回流重试 + 人工审批中断恢复）
- **AI Integration**: Spring AI
- **LLM Provider**: OpenAI（通过 Spring AI 适配）
- **Database**: MySQL 8.x（事务与业务主存储）
- **Search & Memory Retrieval**: Elasticsearch 8.x（全文检索 + 向量召回）
- **Cache**: Redis
- **Email Client**: IMAP/SMTP（Jakarta Mail + Spring Boot Mail Starter）
- **Mail Sync Mode**: 默认 IMAP IDLE 实时监听，失败回退定时批量拉取（IMAP SEARCH SINCE）
- **Build**: Maven（默认）
- **Migration**: Flyway
- **Observability**: OpenTelemetry SDK + OpenTelemetry Collector（Metrics 导出 Prometheus，Traces 导出 Jaeger/Tempo，Logs 导出 Loki）
- **Testing**: JUnit 5 + Testcontainers + WireMock

---

## 3. 存储分工与一致性规范（MySQL + Elasticsearch）

### 3.1 MySQL 职责
- 用户、租户、邮箱账号配置
- 邮件元数据（messageId/threadId/状态）
- 工作流状态与审批记录
- 评估结果与审计日志
- 用户偏好（结构化长期记忆）

### 3.2 Elasticsearch 职责
- 邮件正文全文检索
- 历史回复语料召回
- 向量索引（语义记忆）
- 检索重排所需特征字段

### 3.3 一致性策略（强制）
- 业务写入以 **MySQL 为真源**
- 使用 **Outbox（或 CDC）+ 异步索引** 同步到 Elasticsearch
- 所有索引写入必须幂等（基于 `tenantId + messageId + version`）
- 接受短暂最终一致；查询接口需返回 `dataVersion/indexedAt`
- 索引失败进入重试队列，超过阈值告警并进入死信

### 3.4 状态真源与投影约束（强制）
- **WorkflowInstance.currentState** 是流程状态唯一真源（State of Truth）
- **Email.status** 保留为查询投影字段，仅用于列表检索与聚合统计
- 禁止通过 `Email.status` 驱动状态迁移；所有迁移必须经状态机事件完成
- 每次状态迁移后同步刷新 `Email.status` 投影，并记录 `stateVersion`

### 3.5 Outbox 实现约束（强制）
- 默认采用**应用层 Outbox 表 + 定时轮询发布**（本阶段不引入 Debezium）
- Outbox 事件字段至少包含：`eventId`, `tenantId`, `aggregateId`, `eventType`, `payload`, `createdAt`, `publishedAt`
- 发布器必须保证至少一次投递；消费端基于 `eventId` 幂等去重
- 失败重试超过阈值进入死信并告警

### 3.6 幂等键生命周期（强制）
- API/事件幂等键默认保留 **24 小时**
- 幂等存储需记录：`idempotencyKey`, `scope`, `requestHash`, `createdAt`, `expiredAt`
- 到期数据由后台任务定时清理

---

## 4. Maven/Gradle 目录结构规范

```text
java-mail-agent/
├─ pom.xml                          # 或 build.gradle.kts
├─ README.md
├─ .env.example
├─ docs/
│  ├─ architecture/
│  └─ api/
├─ src/
│  ├─ main/
│  │  ├─ java/com/yourorg/mailagent/
│  │  │  ├─ MailAgentApplication.java
│  │  │  ├─ common/                 # 通用异常、常量、工具
│  │  │  ├─ config/                 # Spring 配置
│  │  │  ├─ inbox/                  # 邮件接入与同步（IMAP/SMTP）
│  │  │  ├─ workflow/               # 自研状态机编排（节点/边/条件路由/回流）
│  │  │  ├─ triage/                 # 分类阶段
│  │  │  ├─ draft/                  # 草稿生成阶段
│  │  │  ├─ review/                 # 审核与自纠错阶段
│  │  │  ├─ approval/               # 人工审批
│  │  │  ├─ memory/                 # 长期记忆（偏好与召回）
│  │  │  ├─ judge/                  # LLM-as-Judge
│  │  │  ├─ observability/          # tracing/metrics/logging
│  │  │  └─ api/                    # REST API
│  │  └─ resources/
│  │     ├─ application.yml
│  │     ├─ db/migration/           # Flyway
│  │     ├─ state-machine/          # 状态机定义（节点、转移、守卫、策略）
│  │     └─ prompts/                # Prompt 模板与版本
│  └─ test/
│     ├─ java/com/yourorg/mailagent/
│     └─ resources/
```

---

## 5. 命名规范

### 5.1 包命名
- 全小写：`com.yourorg.mailagent.<domain>`
- 优先领域内聚，不做大而全技术分层根包

### 5.2 类命名
- Worker：`<Stage><Action>Worker`（如 `TriageClassifierWorker`）
- Service：`<Domain>Service`（如 `DraftGenerationService`）
- Client：`<Provider>Client`（如 `MailClient`, `OpenAiClient`）
- Policy：`<Action>Policy`（如 `SendEmailPolicy`）
- Repository：`<Aggregate>Repository`

### 5.3 方法命名
- 动词开头：`classifyEmail`, `generateDraft`, `requestApproval`
- 布尔返回以 `is/has/can` 开头
- 禁止含糊命名：`doProcess`, `handleData`

---

## 6. 状态管理规范（Workflow）

### 6.0 工作流事件枚举（强制）
- `EMAIL_INGESTED`
- `EMAIL_CLASSIFIED`
- `DRAFT_GENERATED`
- `REVIEW_COMPLETED`
- `REVIEW_FAILED`
- `APPROVAL_REQUESTED`
- `APPROVAL_APPROVED`
- `APPROVAL_REJECTED`
- `APPROVAL_CHANGES_REQUESTED`
- `SEND_REQUESTED`
- `SEND_SUCCEEDED`
- `SEND_FAILED`
- `FORCE_RETRY_REQUESTED`

### 6.1 主状态流
`INGESTED -> TRIAGED -> DRAFTED -> REVIEWED -> WAITING_APPROVAL -> APPROVED -> SENT`


### 6.2 路由规则
- `TRIAGED` 后：
  - `SPAM` -> `ARCHIVED`
  - `NOTIFICATION` -> `SUMMARIZED`
  - `REPLY_REQUIRED` -> `DRAFTED`

### 6.3 自纠错
- `REVIEWED` 分数低于阈值回流 `DRAFTED`
- 最大回流次数默认 2（可配置）
- 超限进入 `NEEDS_HUMAN_REVIEW`

### 6.4 人工审批强制场景
- 对外发信
- 涉及财务/法务/合同关键词
- 收件人为高风险外部域

### 6.5 幂等与重试
- 每阶段处理幂等键：`tenantId + messageId + stage`
- 外部调用失败使用指数退避重试
- 超阈值进入死信并触发告警

### 6.6 发送触发与失败处理
- `APPROVED` 后由 `SendEmailWorker` 触发 SMTP 发送
- 发送成功：`APPROVED -> SENT`
- 发送失败：`APPROVED -> SEND_FAILED`
- `SEND_FAILED` 按指数退避重试；超过阈值进入 `NEEDS_HUMAN_REVIEW`
- 发送调用幂等键：`tenantId + draftId + sendAttemptVersion`

### 6.7 人工审批交互协议
- 当命中审批策略时：状态进入 `WAITING_APPROVAL` 并生成审批任务（taskId）
- 审批任务必须包含：`taskId`, `workflowInstanceId`, `emailId`, `draftId`, `status`, `reason`
- 审批任务生成后，后端通过消息机制通知前端（WebSocket/消息总线/待办中心至少一种）
- 后端提供审批 API：`approve(taskId)` / `reject(taskId)` / `request_changes(taskId)`
- `approve`：`WAITING_APPROVAL -> APPROVED`
- `reject`：`WAITING_APPROVAL -> REJECTED`
- `request_changes`：`WAITING_APPROVAL -> DRAFTED`（附带修改意见）
- 状态机恢复必须基于同一 `taskId` 幂等处理，避免重复审批回调
- 恢复前必须校验：`approvalTask.workflowInstanceId == workflowInstance.id`

### 6.8 人工复跑机制（NEEDS_HUMAN_REVIEW）
- `NEEDS_HUMAN_REVIEW` 默认作为人工介入终态
- 提供管理端点：`POST /api/v1/workflows/{instanceId}/force-retry`
- 仅具备运维权限角色可触发复跑，且必须填写 `reason`
- 复跑事件为 `FORCE_RETRY_REQUESTED`，由状态机决定回到 `DRAFTED` 或 `APPROVED`
- 所有复跑动作必须落审计日志（操作者、原因、时间、原状态、目标状态）

### 6.9 草稿轮次语义约束
- `Review.loopCount` 作为回流轮次唯一语义来源
- `Draft.version` 仅表示草稿内容版本号（技术版本），不得用于流程控制判断
- 回流判断仅基于 `loopCount` 与阈值，不基于 `Draft.version`

---

## 7. 错误处理模式

### 7.1 异常分层
- `DomainException`：业务规则错误
- `IntegrationException`：外部依赖错误（IMAP-SMTP/OpenAI/ES）
- `SystemException`：系统级异常

### 7.2 API 错误返回
统一结构：
- `code`
- `message`
- `traceId`
- `retryable`

### 7.3 降级策略
- LLM 降级链（固定顺序）：主模型 -> 备选模型 -> 人工草稿模式
- 触发条件：超时、5xx、限流或健康检查失败
- 每次降级都必须记录：`traceId`、原模型、目标模型、触发原因
- IMAP/SMTP 限流：排队 + 延迟重试（IMAP IDLE 中断时退避重连）
- ES 不可用：回退 MySQL 基础检索并标记“语义召回降级”

### 7.4 记忆检索性能约束
- 语义召回默认按需触发：仅在 `REPLY_REQUIRED` 且草稿上下文缺失时启用
- 同一 `tenantId + threadId + senderDomain` 的召回结果允许 **5 分钟 TTL 缓存**
- 迭代 4 性能压测必须关注记忆链路 P95/P99，并输出容量建议

### 7.5 模型降级终态定义
- “人工草稿模式”定义为：系统生成最小回复模板并转入人工补全，不再自动调用 LLM
- 当主模型与备选模型均不可用时，状态机必须转入 `NEEDS_HUMAN_REVIEW`
- 同时创建人工任务类型：`MANUAL_DRAFT_REQUIRED`

### 7.6 IMAP 同步可靠性补偿
- IDLE 监听链路之外必须配置定时补偿任务：每 **6 小时** 执行一次 IMAP SEARCH SINCE 增量拉取
- 提供全量初始化接口：`POST /api/v1/inbox/full-sync`（需权限与频率限制）
- 若因历史窗口限制无法补齐，必须进入人工告警并触发全量重建流程

### 7.7 审批通知可靠性
- 待办中心必须持久化（MySQL），WebSocket 仅作为实时通道，不作为唯一投递保证
- 通知发送失败需进入重试队列，超过阈值告警
- 前端可通过待办查询接口兜底拉取，避免消息丢失

### 7.8 邮箱凭证失败处理
- IMAP/SMTP 认证失败时，账号状态置为 `AUTH_RECONNECT_REQUIRED`
- 自动暂停该账号收发任务并触发告警
- 需提供人工重新配置凭证流程；恢复后允许从断点继续同步

---

## 8. LLM 调用硬约束（项目特有）

1. 所有 LLM 调用必须可观测：
   - `traceId`, `model`, `latencyMs`, `tokensIn`, `tokensOut`, `costEstimate`
2. 所有 LLM 输出必须结构化（JSON Schema 或强类型 DTO）
3. Prompt 必须版本化（`promptKey`, `promptVersion`）
4. 高风险动作必须经过策略校验与审批
5. 日志必须脱敏（邮箱、手机号、合同号等）
6. 评估结果必须落 MySQL，支持按日回溯

---

## 9. 长期记忆规范（MySQL + ES）

- 偏好记忆（结构化）：MySQL（语气、签名、禁用词、审批偏好）
- 语义记忆（非结构化）：Elasticsearch 向量索引
- 检索顺序：权限过滤 -> 语义召回 -> 规则重排
- 写入策略：仅在用户确认“采用回复”后写入长期偏好
- 多租户隔离：ES 使用租户前缀索引别名（或等效逻辑隔离），并强制查询过滤 `tenantId`

---

## 10. 评估与质量门禁（LLM-as-Judge）

### 10.1 分类任务
- 指标：Accuracy / Precision / Recall / F1
- 门槛：Accuracy >= 95%

### 10.2 回复任务
- 指标：相关性、礼貌性、可执行性、事实一致性（1~5）
- 门槛：综合评分 >= 4.2/5

### 10.3 发布规则
- 模型或 Prompt 变更必须跑离线评测集
- 任一核心指标不达标禁止上线
- 离线评测不达标：CI/CD 必须阻止部署
- 线上滚动窗口（每 1000 封邮件）低于阈值：触发告警并自动切换备用 Prompt 版本

---

## 11. 安全与合规

- 邮箱账号凭据使用密钥管理，不明文入库
- 邮箱账号权限最小化（仅启用必要协议）
- 所有审批动作全量审计
- 支持数据删除与审计导出

---

## 12. 工程默认约定

- 新功能先补测试，再实现（或同时提交）
- 所有外部调用必须设置超时与重试策略
- 任何会发送真实邮件的逻辑，必须区分 `sandbox` 与 `production` 模式
- 默认不允许跳过审批策略
