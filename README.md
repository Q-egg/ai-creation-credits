<p align="center">
  <img src="frontend/html/ai-creation-credits/logo.svg" width="68" height="68" alt="造相">
</p>

<h1 align="center">造相</h1>

<p align="center">
  <strong>可自部署的 AI 图像创作社区</strong><br>
  用文字和参考图创作，按实际出图张数结算。
</p>

<p align="center">
  <a href="#演示视频"><strong>▶ 演示视频</strong></a> ·
  <a href="#技术难点">技术难点</a> ·
  <a href="#实测结果">实测结果</a> ·
  <a href="#本地体验">本地体验</a>
</p>

## 演示视频

从「霓虹映亮雨夜，撑着黑伞的人走过街口」开始，生成两张图，选一张发布到个人主页。录屏来自本地演示环境，使用内置样图。

[![造相演示视频动态预览，从输入提示词到发布作品](docs/images/demo-preview.webp)](docs/zaoxiang-demo.mp4)

<p align="center">
  <a href="docs/zaoxiang-demo.mp4"><strong>▶ 完整视频 · 28 秒</strong></a> ·
  <a href="https://github.com/Q-egg/ai-creation-credits/raw/refs/heads/main/docs/zaoxiang-demo.mp4">下载 MP4</a> ·
  <a href="docs/images/creation-flow.webp">创作流程图</a>
</p>

## 项目亮点

**一篇作品里的每张图，都可以成为下一次创作的起点。** 读者选中喜欢的那张，就能用它和对应的公开提示词「生成同款」。作者可以看到每张图被用来创作了多少次。

新建作品时，编辑器默认带入原提示词，并开启「公开提示词」和「允许生成同款」。作者可以逐张改写发布提示词，也可以关闭公开。修改发布文案不会改动原来的生成记录。

- **多图创作**　最多上传 3 张参考图，一次生成 1 至 4 张。按项目回看历史版本，沿用参数再次创作。
- **按图结算**　提交前查看报价。只生成部分图片时，剩余点数自动退回，缺少的图片可单独补齐。
- **作品社区**　一篇作品最多发布 10 张图，可设为好友可见。支持草稿、收藏、关注和私信分享。
- **限时抢点**　签到、主题投稿和限时秒杀都能获得创作点数。每场限领一次，到账后可查流水。

## 技术难点

### 单图故障恢复

一次生成 4 张图，第 3 张上传超时。模型已经完成生成，存储服务可能也写好了文件，只是响应没能送达。重新生图可能产生第二笔费用，直接重传又可能覆盖已经写好的图片。

造相在上传前记录每张图的对象键、来源和内容摘要。即使工作进程退出，其他实例也能在租约到期后接手，跳过已保存的图片，单独核对第 3 张。

```mermaid
flowchart LR
    A{"核对 OSS 对象"} -->|来源和摘要匹配| B["确认已保存"]
    A -->|对象不存在| C["只重传这张图"]
    A -->|无法确认| D["稍后复查"]
```

**转存重试不会重新提交生图请求。** 恢复期结束时，系统在同一事务里登记成图、扣点并解冻余款。假设每张 30 点，未使用参考图，最终交付 3 张，就从冻结的 120 点中扣除 90 点，退回 30 点。

[任务调度](backend/src/main/java/com/aicreationcredits/mq/ImageTaskSchedule.java) · [单图转存](backend/src/main/java/com/aicreationcredits/service/ImageTransferService.java) · [存储核验](backend/src/main/java/com/aicreationcredits/client/ImageTaskStorage.java) · [点数结算](backend/src/main/java/com/aicreationcredits/service/ImageTaskSettlement.java)

### 并发询价与评分复用

创作者切换模型、画质或张数时，价格会变，提示词的复杂度却没变。造相把**评分和报价分开缓存**。同一用户可以在缓存有效期内复用同一段提示词的评分，每组生图参数仍有独立报价。

难点在第一次询价。缓存还没写入时，100 个请求可能同时调用评分模型。造相在单个实例内让相同请求共享一个 `CompletableFuture`，跨实例用 Redisson 锁协调。拿到锁后再查一次 Redis，已有评分就直接复用。评分服务不可用时，系统按提示词长度估价，降级结果不会写入评分缓存。

[评分合并](backend/src/main/java/com/aicreationcredits/service/PromptScores.java) · [报价计算](backend/src/main/java/com/aicreationcredits/service/ImagePricingService.java) · [模型调用预算](backend/src/main/java/com/aicreationcredits/service/ModelCalls.java)

### 限时秒杀与幂等发放

抢到名额后，页面先显示「发放中」。这时用户再点一次，会拿到同一个领取编号。即使 RabbitMQ 重复投递消息，消费者也只处理仍在等待发放的领取单。

| 阶段 | 一致性保障 |
| --- | --- |
| 预留名额 | [Redis Lua](backend/src/main/resources/claim_credits.lua) 原子检查重复领取、场次时间和库存，同时预扣名额、记录领取编号并写入待投递列表。 |
| 异步到账 | [领取服务](backend/src/main/java/com/aicreationcredits/service/impl/CreditsClaimServiceImpl.java) 锁定账户并核对领取单状态，在一个 MySQL 事务里扣减库存、增加余额、写入流水。 |
| 中途失败 | [定时任务](backend/src/main/java/com/aicreationcredits/mq/CreditClaimTask.java) 补投超时记录。确认发放失败后，[回补脚本](backend/src/main/resources/finish_credit_claim.lua) 只释放对应领取单占用的名额。 |

### 推荐分页与实时权限

[发现页](backend/src/main/java/com/aicreationcredits/service/community/Recommendations.java)按 5∶3∶2 混排兴趣推荐、热门作品和新作。Redis 只保存作品 ID 的顺序，快照有效期为 10 分钟。每次翻页时，系统都会[重新检查可见范围和屏蔽关系](backend/src/main/resources/mapper/FeedMapper.xml)。即使作者在两次翻页之间把作品改为私密，其他人也无法通过旧快照看到它。

作品检索默认使用 MySQL，也可以接入 Elasticsearch。检索索引只收录公开作品的可搜索内容。

## 实测结果

以下为本机隔离环境的测试结果。评分和生图恢复使用两个后端实例，模型和对象存储由测试程序模拟。抢点使用单个后端实例，按领取单逐笔核对 MySQL 流水。

| 测试场景 | 验证结果 |
| --- | --- |
| **故障恢复** · 写入失败、回执超时、消息重投、进程退出各 75 个任务 | **300 个任务交付 1,200 张图**，每个任务只提交一次、扣款一次 |
| **并发询价** · 同一用户、同一提示词，100 个并发请求，缓存为空 | **100 份独立报价，1 次评分调用**。仅用缓存时为 100 次 |
| **限时抢点** · 25 至 200 并发，24 个场次共 24 万次请求，每场 100 份 | **2,400 份奖励全部到账**，无超发、无重复入账 |

<details>
<summary>测试环境、对照方法与统计口径</summary>

测试在一台配备 Apple M5 和 16 GB 内存的 Mac 上完成，使用 JDK 21、MySQL 8.4、Redis 8 和 RabbitMQ 4。每种配置独立运行三轮。测试未测量真实云服务延迟、调用费用或线上吞吐量。

- **生图恢复**　每轮 100 个用户各提交一个四图任务，转存过程中实际终止一个 JVM。三轮共记录 300 次生成提交、1,200 次有效写入、300 笔扣款，最终冻结余额为 0。
- **评分合并**　每次模拟评分固定耗时 300 ms，测试时调高并发和配额上限。仅用两级缓存时，三轮冷启动各调用 100 次。加入请求合并后，每轮调用 1 次，热缓存下均无新增调用。
- **限时抢点**　JMeter 直连后端，对默认限流和提高限额两种配置分别测试。24 万次请求中受理 2,400 次、售罄 190,919 次、限流 46,681 次。按领取单核对异步到账流水，各场次 MySQL 与 Redis 剩余库存均为 0。

</details>

## 技术栈与源码

前端使用原生 HTML、CSS 和 JavaScript 模块。[Nginx](frontend/conf/nginx.conf) 提供静态资源并转发 `/api` 请求。后端基于 Spring Boot 和 MyBatis-Plus，使用 MySQL 保存任务和流水、Redis 缓存评分和报价、RabbitMQ 异步投递任务。

| 模块 | 关键实现 | 相关测试 |
| --- | --- | --- |
| 生图与进度 | [SSE 订阅](frontend/html/ai-creation-credits/scripts/generation.js) · [任务提交](backend/src/main/java/com/aicreationcredits/service/impl/ImageTaskServiceImpl.java) · [任务执行](backend/src/main/java/com/aicreationcredits/mq/ImageTaskWorker.java) | [任务恢复](backend/src/test/java/com/aicreationcredits/service/ImageTransferServiceTest.java) |
| 计价与账务 | [报价与复杂度](backend/src/main/java/com/aicreationcredits/service/ImagePricingService.java) · [自动对账](backend/src/main/java/com/aicreationcredits/service/ImageReconciliationService.java) · [差异查询](backend/src/main/resources/mapper/ImageReconciliationMapper.xml) | [并发评分](backend/src/test/java/com/aicreationcredits/service/PromptScoresTest.java) |
| 活动与点数 | [流量控制](backend/src/main/java/com/aicreationcredits/config/TrafficProtection.java) · [库存与流水](backend/src/main/resources/mapper/CreditClaimMapper.xml) | [消息补投](backend/src/test/java/com/aicreationcredits/mq/CreditClaimTaskTest.java) |
| 作品与社区 | [发布与草稿](frontend/html/ai-creation-credits/scripts/community/composer.js) · [作品检索](backend/src/main/java/com/aicreationcredits/service/community/PostSearchIndex.java) · [私信](backend/src/main/java/com/aicreationcredits/service/community/ChatService.java) | [社区接口](frontend/tests/v21-api.cjs) |

## 本地体验

只需 Docker 和 Compose，无需云服务密钥。[下载项目](https://github.com/Q-egg/ai-creation-credits/archive/refs/heads/main.zip)并解压后，在仓库根目录运行以下命令。

```bash
docker compose -f frontend/compose.yaml up
```

看到「造相演示已就绪」后，打开 **[造相首页](http://127.0.0.1:18180/)**。系统会自动登录体验账号「林间有风」。首次运行需要联网拉取镜像和 Maven 依赖。

演示使用内置样图和模拟支付。任务队列、点数结算、作品发布和私信都由本地后端处理。只有网页端口 `127.0.0.1:18180` 对本机开放。

[图像创作](http://127.0.0.1:18180/#studio) · [我的资产](http://127.0.0.1:18180/#assets) · [示例作品](http://127.0.0.1:18180/#post/22005) · [热门活动](http://127.0.0.1:18180/#events) · [消息](http://127.0.0.1:18180/#messages)

> **演示数据仅临时保存。** 停止容器前请下载要保留的图片。按 `Ctrl+C` 停止演示，再执行 `docker compose -f frontend/compose.yaml down` 移除容器和网络。

<details>
<summary>在演示中验证补图与退款</summary>

选择 Normal、1K、2 张，不加参考图。分别输入 `V2部分校验` 和 `V2失败校验`，就能在「生成记录」和点数流水里对照两种结果。

| 场景 | 生成记录 | 点数结算 |
| --- | --- | --- |
| 部分成功 | 保留 1 张成图，可补 1 张 | 扣除 1 张的点数，退回另 1 张的点数 |
| 全部失败 | 可重试 | 全额解冻 |

示例活动「冬日创作礼」在初始化当天北京时间 20:00 至 22:00 开放，共 200 份，每份 88 点。其他时段也可以签到领点。

</details>

<details>
<summary>数据库初始化与示例数据</summary>

[Compose](frontend/compose.yaml) 创建独立的 MySQL 8.4 临时数据库 `zx_v2`，按顺序执行下列脚本。本机已有的开发库不参与演示。

1. [schema.sql](backend/src/main/resources/schema.sql) 创建或升级 42 张表，后端启动时会再次执行。
2. [本地示例数据.sql](迭代版本/V2.0/本地示例数据.sql) 导入体验账号、创作项目、历史任务、点数流水和活动场次。
3. [本地社区示例.sql](迭代版本/V2.1/本地社区示例.sql) 导入示例作者、作品、关注关系和消息。

两份示例数据脚本只适用于空白演示库。接入自己的数据库时，应用会自动建表，无需导入样例。

</details>

<details>
<summary>在 macOS 上使用本机 JDK 运行演示并查看接口文档</summary>

先停止 Compose 演示以释放 `18180` 端口。准备 JDK 21、Maven 3.9、Node.js 22 或 24、`rsync`，并启动 Docker Desktop。在仓库根目录执行以下命令。

```bash
mvn -f backend/pom.xml clean verify
bash frontend/tests/run-v2.sh --demo
```

脚本复用本机 Maven 依赖，启动隔离的临时服务。打开 [造相首页](http://127.0.0.1:18180/)、[交互式接口文档](http://127.0.0.1:18181/doc.html) 或 [OpenAPI JSON](http://127.0.0.1:18181/v3/api-docs)。按 `Ctrl+C` 后脚本会清理临时容器和数据。

</details>

## 开发与部署

<details>
<summary>接入真实生图服务（阿里云百炼与 OSS）</summary>

准备 JDK 21、Maven 3.9、Docker Desktop，以及独立的 MySQL 8.4 空库 `ai_creation_credits`、Redis 和 RabbitMQ。下例使用本机默认端口、无密码 Redis 和 RabbitMQ 的默认虚拟主机。应用启动时自动建表，无需导入演示数据。

在仓库根目录新建 `application-dev.yaml`。该文件已被 Git 忽略。将下方占位符对应的值设为环境变量，生图地址填写百炼 API 根路径，结尾为 `/api/v1`。请按账号可用的模型核对 [模型配置](backend/src/main/resources/application.yml)。

```yaml
spring:
  profiles:
    active: local
dev:
  sms:
    mode: local
  datasource:
    driver-class-name: com.mysql.jdbc.Driver
    url: "jdbc:mysql://127.0.0.1:3306/ai_creation_credits?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true"
    username: ${DB_USER}
    password: ${DB_PASSWORD}
  rabbitmq:
    username: ${RABBITMQ_USER}
    password: ${RABBITMQ_PASSWORD}
    publisher-confirm-type: correlated
    publisher-returns: true
    template:
      mandatory: true
  prompt-rewrite:
    enabled: false
  image-generation:
    base-url: ${DASHSCOPE_BASE_URL}
    api-key: ${DASHSCOPE_API_KEY}
    oss:
      endpoint: ${OSS_ENDPOINT}
      region: ${OSS_REGION}
      bucket: ${OSS_BUCKET}
      access-key-id: ${OSS_ACCESS_KEY_ID}
      access-key-secret: ${OSS_ACCESS_KEY_SECRET}
```

从仓库根目录启动后端，再开一个终端从同一目录启动前端。

```bash
# 终端 1
mvn -f backend/pom.xml clean package
java -jar backend/target/ai-creation-credits-0.0.1-SNAPSHOT.jar
```

```bash
# 终端 2
docker run --rm -p 127.0.0.1:8080:8080 \
  -v "$PWD/frontend/html:/usr/share/nginx/html:ro" \
  -v "$PWD/frontend/conf/nginx.conf:/etc/nginx/nginx.conf:ro" \
  nginx:stable-alpine
```

访问 [本地站点](http://127.0.0.1:8080/)，选择验证码登录。本例的 `local` 配置会将验证码打印到后端日志，仅用于本机开发。真实生图和存储可能产生云服务费用。

</details>

<details>
<summary>运行后端测试与浏览器集成测试</summary>

从仓库根目录执行。后端测试使用 JDK 21 和 Maven 3.9，编译目标为 Java 11。浏览器测试在 macOS 下运行，需启动 Docker Desktop，并准备 Node.js 22 或 24、`rsync`、Chrome 和 Playwright。两个测试套件共用端口，请依次运行。

```bash
mvn -f backend/pom.xml clean verify
npm install --no-save --no-package-lock playwright
bash frontend/tests/run-v2.sh --v2          # 创作、资产、活动与点数
bash frontend/tests/run-v2.sh --community   # 发布、权限、消息与多尺寸布局
ZX_SEARCH=1 bash frontend/tests/run-v2.sh --community  # 另启隔离 Elasticsearch，使用 19200 端口
```

</details>

<details>
<summary>生图调度参数和异常账务核查</summary>

多实例部署时，任务通过版本号和租约确定当前执行者。MySQL 会记录下次调度时间，Redis 索引丢失后仍能从数据库补投。以下配置均位于 `ai-creation-credits.image-generation` 下。

| 参数 | 默认值 | 用途 |
|---|---:|---|
| `timeout-seconds` | 300 | 从创建到模型返回结果的等待期限 |
| `lease-seconds` | 90 | 单次执行权的有效期，过期后允许接管 |
| `recovery-seconds` | 300 | 从开始接收成品起计算的转存恢复期限 |
| `max-pending-tasks` | 500 | 提交前检查的全库在途任务数阈值 |
| `submit-concurrency`、`query-concurrency`、`transfer-concurrency` | 各 2 | 每个实例各阶段的工作线程数 |
| `stage-queue-capacity` | 50 | 每个阶段的本地队列容量 |
| `reconcile-delay-ms`、`reconcile-interval-ms` | 60000、3600000 | 首次对账等待时间与后续对账间隔 |

提交结果未知时，用本地任务号关联调用时间、原请求编号和模型。若未能找回供应商任务号，需单独核对供应商账单。用户点数仍按本地交付结果处理。

```sql
SELECT id, request_id, provider_model_name, submitted_at, status
FROM tb_image_task
WHERE submitted_at IS NOT NULL AND provider_task_id IS NULL AND status IN (1, 4);

SELECT user_id, task_id, issue, task_status, expected, actual, difference, checked_at
FROM tb_image_reconciliation ORDER BY user_id, task_id, issue;
```

差异表每轮刷新，`task_id=0` 表示账户差异。只有未产出的失败、超时或取消任务，且原冻结、账户余额和归属均可确认时，系统才自动补解冻。其余差异留待人工处理。旧库相同请求或流水发生冲突时保留全部记录，额外的冲突行标记为 `request_guard IS NULL` 或 `image_guard IS NULL`，不自动删改历史金额。

多实例部署共享数据库、Redis、RabbitMQ 和图片存储。SSE 连接保存在接入实例上，Redis Pub/Sub 只广播任务变化，接入实例按用户归属读取快照。连接上限 `streams-per-user` 默认 6、`streams-per-instance` 默认 512。

</details>

<details>
<summary>图片存储、缩略图与过期对象清理</summary>

[参考图上传](backend/src/main/java/com/aicreationcredits/service/ImageFileService.java)上限为 10 MB，校验格式后流式写入 OSS。[转存](backend/src/main/java/com/aicreationcredits/service/ImageTransferService.java)逐张下载到临时文件并同步计算 SHA-256，单张上限 24 MB，每实例默认同时转存 2 张。无论成功、失败还是失去任务租约，处理结束都会清理对应文件。解码时最多处理 2,000 万像素。

[缩略图服务](backend/src/main/java/com/aicreationcredits/service/ImagePreviews.java)在后台为新成品和存量图片生成最长边 560 像素的 JPEG。缩略图按对象键存入独立的 `tb_image_thumbnail` 表。资产和社区接口每次先检查访问权限，再读缓存和预生成图，缺失时按需生成。个人资产详情和下载仍可读取原图。

[清理服务](backend/src/main/java/com/aicreationcredits/service/ImageCleanupService.java)自动登记中断的参考图上传、过期未使用的参考图、转存超时未交付的图片，以及已彻底删除的成品。候选对象等待 24 小时，删除前再次核验 OSS 元数据与数据库引用，保留恢复中的单图、共享对象、投稿和仍在使用的参考图。删除失败后从 1 分钟开始退避，最长间隔 60 分钟。可用以下查询查看待处理对象。

```sql
SELECT bucket, object_key, created_at, due_at, attempts
FROM tb_image_cleanup ORDER BY due_at, id;
```

历史对象扫描默认关闭。仅当当前数据库独占桶内的 `image/` 和 `reference/` 两个前缀时，才将 `dev.image-generation.oss.scan-orphans` 设为 `true`，并为服务授予列举对象权限。开启后每天分页清查符合项目命名规则的对象，未被引用的对象同样经过延迟复核。内置的 `gallery/` 素材不参与 OSS 清理。另行配置的 OSS 生命周期规则由云端执行，不受应用内复核保护。

</details>

<details>
<summary>提示词评分、模型调用额度与作品检索</summary>

[提示词评分](backend/src/main/java/com/aicreationcredits/service/PromptScores.java)按用户、提示词摘要、模型和规则版本复用。Caffeine 保存 5 分钟，Redis 保存 30 分钟。评分规则调整后更新 `ai-creation-credits.prompt-rewrite.score-version`，报价仍只保留 5 分钟。

[模型调用](backend/src/main/java/com/aicreationcredits/service/ModelCalls.java)按评分、改写、生图分别记账。预算以调用次数计，按 UTC 自然日划分。预留、确认、释放及结果未知的记录分别为 `RESERVED`、`CONFIRMED`、`RELEASED`、`UNKNOWN`。在 `tb_model_call` 按任务号追踪，`tb_model_budget` 保存当日占用次数。提交超时后保留未知额度，用户点数仍按实际产出结算。

| 规则 | 默认值与调整方式 |
|---|---|
| 接口与依赖 | [TrafficProtection](backend/src/main/java/com/aicreationcredits/config/TrafficProtection.java) 中各资源支持 `.qps`、`.concurrency`、`.failures` 和 `.cooldown`。默认 10 秒内累计 5 次依赖异常后熔断，冷却 10 秒后探测 |
| 共享速率 | 每分钟 `user.rpm` 为 120，`global.rpm` 为 3000，每阶段每模型 `.rpm` 为 600 |
| 模型并发与预算 | 每阶段每模型 `.parallel` 为 8、`.daily` 为 10000。阶段为 `score`、`rewrite`、`image`，指定模型时用 `image:模型名.daily` 等字段覆盖 |

各实例每 3 秒读取 Redis 哈希 `zx:limits` 的正整数覆盖值。执行 `HSET zx:limits image.daily 200 images.qps 30` 调整每个生图模型的日预算和提交接口每秒限额。用 `HDEL zx:limits image.daily images.qps` 恢复默认配置。状态查询与退款不消耗提交额度。Redis 无法核实额度时拒绝新付费请求，在途任务继续依据数据库处理。

发现页每 30 秒从 MySQL 重算互动权重和热榜。启用全文检索时将 `ai-creation-credits.search.url` 指向 Elasticsearch 8 服务，按需配置 `ai-creation-credits.search.api-key`。应用自动创建 `zx-posts-v1` 索引，每 5 秒同步最多 200 篇变更。重建存量索引时可把 `tb_post.indexed_version` 置为 0，后台会重新同步。

</details>
