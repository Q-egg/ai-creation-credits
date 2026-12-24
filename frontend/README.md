# 本地运行造相

下载并解压完整仓库，启动 Docker Desktop 或带 Compose 的 Docker Engine。在仓库根目录执行一条命令即可启动前端、后端和数据库。

```bash
docker compose -f frontend/compose.yaml up
```

首次启动需要联网拉取镜像和 Maven 依赖。终端显示「造相演示已就绪」后，打开 [造相首页](http://127.0.0.1:18180/)。系统会自动登录体验账号「林间有风」。可以在 [图像创作](http://127.0.0.1:18180/#studio) 输入提示词生成图片，再到 [我的资产](http://127.0.0.1:18180/#assets) 查看结果。

演示仅监听本机 18180 端口。生图使用内置样图，充值使用模拟支付，无需提供云服务密钥或配置本机数据库。

## 数据与退出

MySQL 8.4 在容器内创建独立的 `zx_v2` 库，按顺序执行 [建表和升级脚本](../backend/src/main/resources/schema.sql)、[创作示例](../迭代版本/V2.0/本地示例数据.sql) 和 [社区示例](../迭代版本/V2.1/本地社区示例.sql)。示例数据只供空白演示库使用。

演示使用临时数据库和内存图片存储。请在退出前下载需要保留的图片。按 `Ctrl+C` 停止演示，再用下方命令移除演示容器。

```bash
docker compose -f frontend/compose.yaml down
```
