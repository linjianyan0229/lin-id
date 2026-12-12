# 林言 ID

首版身份平台：邮箱注册与验证、登录与恢复密码、账户中心、会话管理、应用授权与最小管理后台。前端 Vue 3 + Element Plus + JavaScript，后端 Java 17 + Spring Boot + Spring Authorization Server，PostgreSQL + Flyway。

当前已交付本地可运行实现；目标环境 HTTPS、正式 SMTP、监控与备份存储需部署时配置。实际勾选见 [执行计划](PROJECT_PLAN.md)，实测结果见 [验收记录](docs/ACCEPTANCE.md)。

## 本地启动（Windows PowerShell 7）

需要 Node.js 22.12+、Java 17、Chrome。首次安装与构建：

    npm ci
    ./server/mvnw.ps1 -q -DskipTests package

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

两个命令分别在终端运行。测试可重复执行，会重置独立测试库中的限流计数，测试数据保留以便检查；不要指向生产。测试用 Chrome，报告在 playwright-report，失败截图/trace 在 test-results。备份恢复演练使用 scripts/recovery-drill.js，前置工具与操作见运行手册。

## 文档

- [项目约束](PROJECT_RULES.md)与[实际技术栈](TECH_STACK.md)
- [产品、环境与协议边界](docs/DECISIONS.md)
- [业务 API](docs/API.md)与[OIDC 接入](docs/OIDC.md)
- [运行、部署、备份与密钥轮换](docs/RUNBOOK.md)
- [验收结果与目标环境待办](docs/ACCEPTANCE.md)
