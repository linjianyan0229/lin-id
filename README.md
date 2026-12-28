# 林言 ID

林言 ID 支持邮箱注册与验证、登录与密码恢复、账户与会话管理、OIDC 应用授权和管理后台。前端使用 Vue 3 + Element Plus + JavaScript，后端使用 Java 17 + Spring Boot + Spring Authorization Server，数据存储使用 PostgreSQL + Flyway。

**v0.3.1** 在「游戏管理 → 接入游戏 / 编辑配置 → 基础信息」中，图标和封面可分别上传文件或填写公开的 HTTPS 图片链接。支持预览、替换和移除，单独更换图片无需重新认证或上架。

升级前请备份数据库、签名文件和 `ID_SETTINGS_KEY`，保留现有 `.env`、`server.env` 和证书。将 `.env` 中的 `LIN_ID_VERSION` 改为 `0.3.1`，执行 `docker compose pull` 和 `docker compose up -d`。从 v0.3.0 升级会自动执行 [Flyway V8 迁移](docs/RUNBOOK.md#v8-游戏图片链接)，保留已上传的图片。从 v0.2.2 升级还会先执行 [V7 游戏平台迁移](docs/RUNBOOK.md#游戏平台部署与排查)。

从 v0.1.0 升级还会先执行 [V5 迁移](docs/RUNBOOK.md#v5-头像服务状态和公告)。使用外部网关时请同步调整上传限制。升级时无需重新初始化管理员或密钥。

当前已交付本地可运行实现；目标环境 HTTPS、正式 SMTP、监控与备份存储需部署时配置。实际勾选见 [执行计划](PROJECT_PLAN.md)，实测结果见 [验收记录](docs/ACCEPTANCE.md)。

## 本地启动（Windows PowerShell 7）

需要 Node.js 22.12+、Java 17、Chrome。首次安装与构建：

    npm ci
    ./server/mvnw.ps1 -q -DskipTests clean package

分别打开终端运行：

    npm run dev:services
    npm run server
    npm run dev

待健康检查正常后，在第四个终端执行一次：

    npm run setup:local
    npm run example

另一个终端可运行 npm run example:second。

| 入口 | 地址 |
| --- | --- |
| 平台 | http://127.0.0.1:5173 |
| 示例网站一 / 二 | http://127.0.0.1:3001 / http://127.0.0.1:3002 |
| 开发收件箱 | http://127.0.0.1:8025 |
| 健康检查 | http://127.0.0.1:5173/actuator/health |

开发管理员与示例凭据分别保存在 .local/dev-admin.json、.local/example-clients.json；初始密码随机生成，不能提交或公开。本地邮件通过 SMTP 真实发送到开发收件箱，不需要外部邮箱。平台、账号、客户端、授权和会话均持久化；示例网站本地会话与收件箱使用内存存储。

内嵌 PostgreSQL 脚本面向 Windows x64 本地开发。其他平台可安装 PostgreSQL 17 和 SMTP 接收器，按 .env.example 配置。生产使用外部数据库与真实 SMTP。

## 检查与验收

先启动 npm run dev:services，再执行：

    npm run lint
    npm run build
    ./server/mvnw.ps1 -q verify

浏览器回归使用独立库 linyan_e2e、页面端口 5174 和后端 8082，不访问开发库：

    npm run e2e:services
    npm run test:e2e

两个命令分别在终端运行。游戏回归会启动本地 Demo，运行 `npm run e2e:services` 前在该终端设置 `$env:ID_GAMES_ALLOW_LOCAL='true'`，仅限本地联调。测试可重复执行，会重置独立测试库中的限流计数，测试数据保留以便检查；不要指向生产。测试用 Chrome，报告在 playwright-report，失败截图/trace 在 test-results。备份恢复演练使用 scripts/recovery-drill.js，前置工具与操作见运行手册。

## 文档

- [项目约束](PROJECT_RULES.md)与[实际技术栈](TECH_STACK.md)
- [产品、环境与协议边界](docs/DECISIONS.md)
- [业务 API](docs/API.md)与[OIDC 接入](docs/OIDC.md)
- [运行、部署、备份与密钥轮换](docs/RUNBOOK.md)
- [验收结果与目标环境待办](docs/ACCEPTANCE.md)

## Docker

从 [Releases](https://github.com/linjianyan0229/lin-id/releases) 下载同一版本的部署包、Docker 离线包和 `SHA256SUMS`。离线包包含 Linux AMD64 的 Java 和 Nginx 两个镜像，不包含数据库、证书或密钥。下例在 Linux 上使用 Docker Compose v2：

```sh
sha256sum --check --ignore-missing SHA256SUMS
tar -xzf lin-id-deploy-0.3.1.tar.gz
docker load -i lin-id-docker-0.3.1-linux-amd64.tar.gz
printf 'ID_DOMAIN=id.example.com\nLIN_ID_VERSION=0.3.1\n' > .env
cp infra/server.env.example server.env
chmod 600 server.env
```

- 将 `.env` 中的 `ID_DOMAIN` 改为实际域名（不含协议、端口或路径），将对应的证书链和私钥放在 `tls/fullchain.pem`、`tls/privkey.pem`。
- 在 `server.env` 填写容器可访问的外部 PostgreSQL 17 地址（不要用 `127.0.0.1`）、数据库账号、SMTP 认证信息、发件地址与独立的 `ID_SETTINGS_KEY`（32 字节随机值的 Base64）。Compose 根据域名设置 issuer、origin，并覆盖签名文件路径。
- 新部署用 Node.js 22 执行 `node scripts/signing-keys.js init signing.jwk`；升级时沿用原有签名文件和设置密钥。确保容器 UID 10001 可读签名文件，例如 `sudo chown 10001:10001 signing.jwk && sudo chmod 600 signing.jwk`。密钥应独立备份，切勿提交。
- 首次引导管理员见[运行手册](docs/RUNBOOK.md#正式管理员首次引导)。在受控终端临时设置 `ADMIN_EMAIL`、`ADMIN_PASSWORD` 后执行 `docker compose run --rm -e SPRING_PROFILES_ACTIVE=prod,bootstrap -e ADMIN_EMAIL -e ADMIN_PASSWORD api`，完成后立即清除这两个变量。

```sh
docker compose up -d --pull never
docker compose ps
curl -fsS https://id.example.com/actuator/health  # 改成实际域名
```

两个容器共享网络，只有 Nginx 对外提供 80/443，Java 仅监听回环地址。源码构建时，先按上文生成 `dist/` 和 `server/target/linyan-id-0.3.1.jar`，再运行：

```sh
docker build --target api -t ghcr.io/linjianyan0229/lin-id:0.3.1 .
docker build --target web -t ghcr.io/linjianyan0229/lin-id-web:0.3.1 .
```
