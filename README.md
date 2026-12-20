# 造相

造相是一个 AI 图像创作社区。在**热门活动**里签到、投稿或参加**限时秒杀**，赢取创作点数。用文字和参考图生成图片，或从喜欢的作品开始「生成同款」。成图自动进入资产库，你可以按项目整理、下载原图或发布到社区。

[热门活动与高并发秒杀](#热门活动与高并发秒杀) · [本地体验](#本地体验) · [点数结算](#点数如何结算) · [代码导览](#代码导览) · [接入真实生图](#接入真实生图) · [运行测试](#运行测试)

[![输入「雨后的江南，一把红伞」，生成一幅水乡插画，再将成图存入资产库。点击观看造相演示](docs/images/creation-flow.webp)](docs/zaoxiang-demo.mp4)

**[▶ 观看演示 · 27.6 秒](docs/zaoxiang-demo.mp4)**　输入一段雨夜街景的描述，从两张成图中选一张发布。录屏使用内置样图。

## 热门活动与高并发秒杀

热门活动里，日常签到可以领点，主题活动可以投稿赢奖励。**限时秒杀**按场次开放，名额有限，每人每场限领一次。开场后点击「立即抢点」，无需签到或投稿。看到「发放中」就表示名额已预留，到账后余额自动更新。

**最后一份奖励，会发给几个人？** 在本地隔离环境中，我们对两个独立场次发起并发请求，并核对了库存、领取单、账户余额和点数流水。

- **64 人抢 1 份**，1 人到账 88 点，63 人收到售罄提示，剩余库存为 0。
- **同一账号同时领取 40 次**，全部返回同一个领取编号，只记 1 条到账流水，库存从 8 份减到 7 份。

| 高并发下的难点 | 造相如何处理 |
| --- | --- |
| 开场瞬间请求集中 | [入口限流](backend/src/main/java/com/aicreationcredits/config/TrafficProtection.java) 为报名和领取分别设置令牌桶和并发上限，查询结果不占用写入额度。 |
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

## 本地体验

**无需云服务密钥。** 演示版用内置图片模拟模型输出，在内存中保存新图。任务排队、点数结算、作品发布和私信都由本地后端处理。充值采用模拟支付。

以下命令适用于 macOS。准备好 JDK 21、Maven 3.9、Node.js 22 或 24、`rsync`，并启动 Docker Desktop。

```bash
git clone https://github.com/Q-egg/ai-creation-credits.git
cd ai-creation-credits
mvn -f backend/pom.xml clean verify
bash frontend/tests/run-v2.sh --demo
```

首次运行 Maven 会下载依赖，演示脚本随后使用离线构建。脚本会启动独立的 MySQL、Redis、RabbitMQ 和 Nginx，自动导入示例数据。看到演示地址后，打开 [造相首页](http://127.0.0.1:18180/)。

1. 打开 [热门活动](http://127.0.0.1:18180/#events)，查看倒计时和剩余名额。示例场次「冬日创作礼」在北京时间 20:00 至 22:00 开放，共 200 份，每份 88 点。错过场次也可以签到领 5 点。
2. 进入 [图像创作](http://127.0.0.1:18180/#studio)，输入「霓虹映亮雨夜，撑着黑伞的人走过街口」，选择 2 张，点击 **生成图片**。
3. 在 [我的资产](http://127.0.0.1:18180/#assets) 查看生成记录，选图发布。你可以决定谁能看、是否展示提示词、是否允许生成同款。
4. 打开 [示例作品](http://127.0.0.1:18180/#post/22005)，从作品进入作者主页，或在 [消息](http://127.0.0.1:18180/#messages) 中分享作品。

首次访问会自动登录体验账号「林间有风」。在终端按 `Ctrl+C` 结束演示，脚本会清理临时容器和数据。想保留的图片请提前下载。

## 点数如何结算

提交前先报价，提交时冻结点数，任务结束后按实际出图数扣款。比如不带参考图、每张 30 点，申请生成 2 张时先冻结 60 点。

| 任务结果 | 实际扣除 | 退回可用余额 |
| --- | ---: | ---: |
| 生成 2 张 | 60 点 | 0 点 |
| 只生成 1 张 | 30 点 | 30 点 |
| 未出图或排队时取消 | 0 点 | 60 点 |

使用参考图时，至少生成一张才收取本次参考图费用。部分成功的任务可以在「生成记录」中补图。

> **试试看**　在演示版中选择 Normal、1K、2 张，不加参考图。输入 `V2部分校验` 可模拟只生成 1 张，输入 `V2失败校验` 可模拟全部失败。对照点数流水，就能看到冻结、扣除与退回。

## 代码导览

前端使用原生 HTML、CSS 和 JavaScript 模块，无需打包。[Nginx](frontend/conf/nginx.conf) 提供静态页面，并将请求去掉 `/api` 前缀后转发到 Spring Boot。后端通过 MyBatis-Plus 访问 MySQL。

| 想了解什么 | 从这里读起 |
| --- | --- |
| 页面如何提交任务、跟踪进度 | [generation.js](frontend/html/ai-creation-credits/scripts/generation.js) 订阅 SSE 事件，连接中断时改为查询任务状态 |
| 一次报价能用多久 | [ImagePricingService](backend/src/main/java/com/aicreationcredits/service/ImagePricingService.java) 按模型、复杂度、画质和张数计价，报价在 Redis 中保留 5 分钟 |
| 怎样防止重复扣点 | [ImageTaskServiceImpl](backend/src/main/java/com/aicreationcredits/service/impl/ImageTaskServiceImpl.java) 识别重复请求，在同一事务中创建任务、冻结点数并写入流水 |
| 谁负责生成和结算 | [ImageTaskWorker](backend/src/main/java/com/aicreationcredits/mq/ImageTaskWorker.java) 通过 RabbitMQ 异步处理任务，[ImageTaskSettlement](backend/src/main/java/com/aicreationcredits/service/ImageTaskSettlement.java) 登记成图并结算 |
| 作品如何发布和分享 | [社区页面](frontend/html/ai-creation-credits/scripts/community/) 和 [社区服务](backend/src/main/java/com/aicreationcredits/service/community/) 处理发布、可见范围、关注与私信 |

演示运行期间可查看 [交互式接口文档](http://127.0.0.1:18181/doc.html) 和 [OpenAPI JSON](http://127.0.0.1:18181/v3/api-docs)。表结构见 [schema.sql](backend/src/main/resources/schema.sql)。

## 接入真实生图

<details>
<summary>使用自己的 MySQL、Redis、RabbitMQ、阿里云百炼和 OSS 在本机运行</summary>

准备独立的 MySQL 8.4 空库 `ai_creation_credits`、Redis 和 RabbitMQ。下例使用本机默认端口、无密码 Redis 和 RabbitMQ 的默认虚拟主机。应用启动时自动建表，无需导入演示数据。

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

从仓库根目录执行。后端测试使用 JDK 21，编译目标为 Java 11。浏览器测试还需要本机 Chrome 和 Playwright，两个测试套件共用端口，请依次运行。

```bash
mvn -f backend/pom.xml clean verify
npm install --no-save --no-package-lock playwright
bash frontend/tests/run-v2.sh --v2          # 创作、资产、活动与点数
bash frontend/tests/run-v2.sh --community   # 发布、权限、消息与多尺寸布局
```
