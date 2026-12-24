# 造相

造相是一个 **AI 图像创作社区**。创作者用文字和参考图生成图片，在项目里比较不同版本，再挑出喜欢的几张发布。遇到开放「生成同款」的作品，读者也能用原图和作者分享的提示词，创作自己的版本。

[![从「雨后的江南，一把红伞」到水乡插画，再到个人资产库](docs/images/creation-flow.webp)](docs/zaoxiang-demo.mp4)

[▶ 观看创作演示 · 27.6 秒](docs/zaoxiang-demo.mp4) · [技术实现](#技术实现) · [本地体验](#本地体验) · [接入真实生图](#接入真实生图) · [运行测试](#运行测试)

## 从一张图到一组作品

「雨后的江南，一把红伞。」假如第一张图里的水巷和石桥正合心意，唯独红伞太远，创作者可以把这张图当作参考，再补一句「让撑伞的人走到桥头，靠近镜头」。

每次尝试都有生成记录，成图自动存进「我的资产」。远处的水巷和桥头的近景可以放进同一篇作品。作者能为每张图单独写下愿意公开的提示词，也能把整篇作品设为仅好友可见。读者可以收藏作品，或通过私信分享给朋友。

创作者通过签到、主题投稿和限时抢点获得**创作点数**。生成前可以看到这组图的报价，生成后只为实际收到的图片付费。比如申请了两张，最终只收到一张，另一张的点数就会退回账户。

## 技术实现

前端使用原生 HTML、CSS 和 JavaScript 模块。[Nginx](frontend/conf/nginx.conf) 提供静态页面，去掉请求路径中的 `/api` 前缀后将请求转发给 Spring Boot。后端通过 MyBatis-Plus 将任务、作品和点数流水写入 MySQL，使用 Redis 协调并发请求，通过 RabbitMQ 异步处理生图和奖励发放。

### 生图任务与点数结算

模型生成图片后，服务还要把每张图保存到对象存储。如果一组图中只有一张转存失败，后台会保留已存好的图片，继续转存缺少的那张。恢复期间不会再次向模型提交付费请求。超过恢复期限后，系统按已经保存的图片结算。

以一笔不带参考图、每张 30 点的双图任务为例，提交时先冻结 60 点。

| 任务结果 | 实际扣除 | 退回可用余额 |
| --- | ---: | ---: |
| 生成 2 张 | 60 点 | 0 点 |
| 只生成 1 张 | 30 点 | 30 点 |
| 未出图或排队时取消 | 0 点 | 60 点 |

部分成功的任务可以单独补图。带参考图的任务只有在首次交付图片时才收取参考图费用，后续补图不会重复收取。

### 热门活动与高并发秒杀

限时抢点按场次开放，每人每场限领一次。页面显示「发放中」时，系统已预留名额，点数随后异步到账。这两个步骤之间，既要防止多人抢到最后一份，也要防止同一个人重复到账。

两组独立的本地并发测试分别核对了库存、领取单、账户余额和点数流水。

- **64 人抢 1 份**，1 人到账 88 点，63 人收到售罄提示，剩余库存为 0。
- **同一账号同时领取 40 次**，全部返回同一个领取编号，只记 1 条到账流水，库存从 8 份减到 7 份。

| 高并发下的难点 | 造相如何处理 |
| --- | --- |
| 开场瞬间请求集中 | [入口限流](backend/src/main/java/com/aicreationcredits/config/TrafficProtection.java) 通过 Sentinel 为报名和领取分别设置请求速率和并发上限，查询结果不占用写入额度。 |
| 多人争抢最后一份 | [Redis Lua](backend/src/main/resources/claim_credits.lua) 在一次原子操作中检查重复领取、场次时间和库存，预扣名额并写入待投递记录。缓存完整时，售罄请求直接返回。 |
| 连点按钮或消息重复送达 | [领取服务](backend/src/main/java/com/aicreationcredits/service/impl/CreditsClaimServiceImpl.java) 复用已有领取单。消费 RabbitMQ 消息时，后端锁定账户，只处理待发放的领取单，在同一事务中[扣减库存](backend/src/main/resources/mapper/CreditClaimMapper.xml)、增加余额并写入流水。 |
| 消息中断或发放失败 | [定时任务](backend/src/main/java/com/aicreationcredits/mq/CreditClaimTask.java) 补投超时记录，Redis 记录缺失时从 MySQL 恢复。确认发放失败后，[回补脚本](backend/src/main/resources/finish_credit_claim.lua) 只释放该笔领取占用的名额。 |

<details>
<summary>V1.6 单机压测 · 100 并发，10,000 次领取请求，P95 响应时间 19.5 ms</summary>

每场限量 100 份，每份 50 点。用户提前报名，测试只计领取接口的响应时间，异步到账结果单独查库核对。

| 并发数 | 请求总数 | 响应吞吐（QPS） | P95 响应时间 | 受理 | 限流 |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 25 | 1,000 | 2,927.3 | 32.1 ms | 100 | 0 |
| 50 | 2,000 | 6,127.5 | 22.9 ms | 100 | 0 |
| 100 | 10,000 | 9,249.1 | 19.5 ms | 100 | 1,931 |

每轮均有 **100 位用户到账，共 5,000 点，剩余库存为 0**。100 并发时，10,000 次请求中有 100 次受理、7,969 次售罄、1,931 次限流。三类响应都计入 QPS，实际发放量以到账流水为准。

测试记录来自 2026-12-19，环境为 macOS arm64、JDK 21、MySQL 8.4、Redis 8 和 RabbitMQ 4。预热 300 次后直连单实例后端，包含登录校验，未经过 Nginx，未覆盖公网、多实例或持续负载。

</details>

### 作品发现与隐私

[发现页](backend/src/main/java/com/aicreationcredits/service/community/Recommendations.java)把兴趣推荐、热门作品和新作穿插展示。为了让连续翻页时的顺序保持稳定，系统会保存 10 分钟的推荐快照。快照只记录作品顺序，每次取下一页时都会重新检查可见范围和屏蔽关系。作者刚设为私密的作品，即使还在快照里，也不会再出现在其他人的下一页。

作品检索默认使用 MySQL，也支持 Elasticsearch。搜索索引只收录公开作品的内容，作者创作时使用的私人提示词和参考图不会进入索引。

### 代码导览

| 想了解什么 | 从这里读起 |
| --- | --- |
| 页面如何提交任务、跟踪进度 | [generation.js](frontend/html/ai-creation-credits/scripts/generation.js) 订阅 SSE 事件，连接中断或进度超时后只读查询并重连 |
| 一次报价能用多久 | [ImagePricingService](backend/src/main/java/com/aicreationcredits/service/ImagePricingService.java) 按模型、复杂度、画质和张数计价，报价在 Redis 中保留 5 分钟 |
| 怎样防止重复扣点 | [ImageTaskServiceImpl](backend/src/main/java/com/aicreationcredits/service/impl/ImageTaskServiceImpl.java) 识别重复请求，在同一事务中创建任务、冻结点数并写入流水 |
| 谁负责生成和结算 | [ImageTaskWorker](backend/src/main/java/com/aicreationcredits/mq/ImageTaskWorker.java) 通过 RabbitMQ 异步处理任务，[ImageTaskSettlement](backend/src/main/java/com/aicreationcredits/service/ImageTaskSettlement.java) 登记成图并结算 |
| 任务中断后如何继续 | [ImageTaskSchedule](backend/src/main/java/com/aicreationcredits/mq/ImageTaskSchedule.java) 按时间分发，MySQL 补投到期任务。[ImageTransferService](backend/src/main/java/com/aicreationcredits/service/ImageTransferService.java) 逐张保存进度，接管时核对上传结果 |
| 如何找到错扣和漏退 | [ImageReconciliationService](backend/src/main/java/com/aicreationcredits/service/ImageReconciliationService.java) 定时核账，[对账 SQL](backend/src/main/resources/mapper/ImageReconciliationMapper.xml) 按结算时的成品记录重算应扣点数 |
| 作品如何发布和分享 | [社区页面](frontend/html/ai-creation-credits/scripts/community/) 和 [社区服务](backend/src/main/java/com/aicreationcredits/service/community/) 处理发布、可见范围、关注与私信 |

## 本地体验

本地演示使用内置样图和模拟支付。任务排队、点数结算、作品发布与私信由本地后端处理。只需 Docker 和 Compose，无需云服务密钥。

下载并解压[完整项目](https://github.com/Q-egg/ai-creation-credits/archive/refs/heads/main.zip)，启动 Docker，在包含 `backend/` 和 `frontend/` 的仓库根目录运行以下命令。

```bash
docker compose -f frontend/compose.yaml up
```

首次启动会联网下载镜像和 Maven 依赖。终端显示「造相演示已就绪」后，打开 **[造相首页](http://127.0.0.1:18180/)**，系统会自动登录体验账号「林间有风」。演示仅监听本机 `18180` 端口。

[图像创作](http://127.0.0.1:18180/#studio) · [我的资产](http://127.0.0.1:18180/#assets) · [示例作品](http://127.0.0.1:18180/#post/22005) · [热门活动](http://127.0.0.1:18180/#events) · [消息](http://127.0.0.1:18180/#messages)

<details>
<summary>体验部分出图、失败退款和限时抢点</summary>

选择 Normal、1K、2 张，不加参考图。输入 `V2部分校验` 可模拟只生成 1 张，输入 `V2失败校验` 可模拟全部失败。点数流水会记录冻结、扣除与退回。

示例活动「冬日创作礼」在初始化当天北京时间 20:00 至 22:00 开放，共 200 份，每份 88 点。其他时段也可以签到领点。

</details>

**退出前请下载要保留的图片。** 演示数据库和新生成的图片使用临时存储，停止容器后数据会丢失。按 `Ctrl+C` 停止演示，再运行以下命令移除容器和网络。

```bash
docker compose -f frontend/compose.yaml down
```

### 数据库初始化

[Compose 配置](frontend/compose.yaml) 在容器中创建独立的 MySQL 8.4 数据库 `zx_v2`，自动执行以下脚本。演示无需导入本地数据库备份，也不会连接已有的开发库。

| 执行顺序 | 脚本 | 用途 |
| --- | --- | --- |
| 1 | [schema.sql](backend/src/main/resources/schema.sql) | 创建或升级 42 张表，包含单图转存、点数对账、模型调用与预算、缩略图和清理记录 |
| 2 | [本地示例数据.sql](迭代版本/V2.0/本地示例数据.sql) | 添加体验账号、创作项目、历史任务、点数流水和活动场次 |
| 3 | [本地社区示例.sql](迭代版本/V2.1/本地社区示例.sql) | 添加示例作者、作品、关注关系和消息 |

后端启动时会再次执行 `schema.sql`。两份示例脚本只在初始化空白演示库时导入一次。使用自己的数据库时请参阅[接入真实生图](#接入真实生图)。

<details>
<summary>在 macOS 上使用本机 JDK 运行演示并查看接口文档</summary>

先停止 Compose 演示以释放 `18180` 端口。准备 JDK 21、Maven 3.9、Node.js 22 或 24、`rsync`，并启动 Docker Desktop。在仓库根目录执行以下命令。

```bash
mvn -f backend/pom.xml clean verify
bash frontend/tests/run-v2.sh --demo
```

脚本复用本机 Maven 依赖，单独启动临时服务。打开 [造相首页](http://127.0.0.1:18180/)、[交互式接口文档](http://127.0.0.1:18181/doc.html) 或 [OpenAPI JSON](http://127.0.0.1:18181/v3/api-docs)。按 `Ctrl+C` 后脚本会清理临时容器和数据。

</details>

## 接入真实生图

<details>
<summary>使用自己的 MySQL、Redis、RabbitMQ、阿里云百炼和 OSS 在本机运行</summary>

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

## 运行测试

从仓库根目录执行。后端测试使用 JDK 21 和 Maven 3.9，编译目标为 Java 11。浏览器测试在 macOS 下运行，需启动 Docker Desktop，并准备 Node.js 22 或 24、`rsync`、Chrome 和 Playwright。两个测试套件共用端口，请依次运行。

```bash
mvn -f backend/pom.xml clean verify
npm install --no-save --no-package-lock playwright
bash frontend/tests/run-v2.sh --v2          # 创作、资产、活动与点数
bash frontend/tests/run-v2.sh --community   # 发布、权限、消息与多尺寸布局
ZX_SEARCH=1 bash frontend/tests/run-v2.sh --community  # 另启隔离 Elasticsearch，使用 19200 端口
```

## 配置与排查

<details>
<summary>生图调度参数和异常账务核查</summary>

以下配置均位于 `ai-creation-credits.image-generation` 下。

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

[参考图上传](backend/src/main/java/com/aicreationcredits/service/ImageFileService.java)限制为 10 MB，校验格式后流式写入 OSS。[转存](backend/src/main/java/com/aicreationcredits/service/ImageTransferService.java)逐张下载到临时文件并同步计算 SHA-256，单张上限 24 MB，每实例默认同时转存 2 张。无论成功、失败还是失去任务租约，处理结束都会清理对应文件。图片解码保留 2000 万像素上限。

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

[提示词评分](backend/src/main/java/com/aicreationcredits/service/PromptScores.java)按用户、提示词摘要、模型和规则版本复用。Caffeine 保存 5 分钟，Redis 保存 30 分钟。同实例并发请求共享一个计算结果，跨实例使用 Redisson 锁。评分规则调整后更新 `ai-creation-credits.prompt-rewrite.score-version`，报价仍只保留 5 分钟。

[模型调用](backend/src/main/java/com/aicreationcredits/service/ModelCalls.java)按评分、改写、生图分别记账。预算以调用次数计，按 UTC 自然日划分。预留、确认、释放及结果未知的记录分别为 `RESERVED`、`CONFIRMED`、`RELEASED`、`UNKNOWN`。在 `tb_model_call` 按任务号追踪，`tb_model_budget` 保存当日占用次数。提交超时后保留未知额度，用户点数仍按实际产出结算。

| 规则 | 默认值与调整方式 |
|---|---|
| 接口与依赖 | [TrafficProtection](backend/src/main/java/com/aicreationcredits/config/TrafficProtection.java) 中各资源支持 `.qps`、`.concurrency`、`.failures` 和 `.cooldown`。默认 10 秒内累计 5 次依赖异常后熔断，冷却 10 秒后探测 |
| 共享速率 | 每分钟 `user.rpm` 为 120，`global.rpm` 为 3000，每阶段每模型 `.rpm` 为 600 |
| 模型并发与预算 | 每阶段每模型 `.parallel` 为 8、`.daily` 为 10000。阶段为 `score`、`rewrite`、`image`，指定模型时用 `image:模型名.daily` 等字段覆盖 |

各实例每 3 秒读取 Redis 哈希 `zx:limits` 的正整数覆盖值。例如 `HSET zx:limits image.daily 200 images.qps 30` 调整每个生图模型的日预算和提交接口每秒限额。用 `HDEL zx:limits image.daily images.qps` 恢复默认配置。状态查询与退款不消耗提交额度。Redis 无法核实额度时拒绝新付费请求，在途任务继续依据数据库处理。

发现页每 30 秒从 MySQL 重算互动权重和热榜。启用全文检索时将 `ai-creation-credits.search.url` 指向 Elasticsearch 8 服务，按需配置 `ai-creation-credits.search.api-key`。应用自动创建 `zx-posts-v1` 索引，每 5 秒同步最多 200 篇变更。重建存量索引时可把 `tb_post.indexed_version` 置为 0，后台会重新同步。

</details>
