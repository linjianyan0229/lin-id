# 应用对接与系统配置：实施摘要

2026-12-11 · Stage 1–7 已完成

完整方案：[仓库计划书](docs/APP_INTEGRATION_AND_SETTINGS_PLAN.md)。本次在既有 Java 17 / Spring Authorization Server / PostgreSQL / Vue 3 架构上增量实现，保留原有认证、授权与账户管理行为。

## 交付功能

| 入口 | 功能 |
| --- | --- |
| `/account/apps` | 已验证用户自助创建应用、上传图标、管理主页与前后端回调；生成 Client ID 与一次性 Secret，复制凭据/.env；编辑、停用、重置密钥和确认删除；OIDC 端点参考 |
| `/admin/settings` | 即时调整公开注册、自助创建与每人配额；动态 SMTP、分场景发件地址和草稿测试邮件；Cloudflare Turnstile 按场景启停及主题选择 |
| 认证与授权 | 验证码按需加载，随语言/主题重绘，过期清空与失败重置；账户页重发邮件同样受保护；同意页、授权列表及后台展示应用图标 |
| 全站 | 几何双线 L favicon、中英双语、明暗主题与手机/平板/桌面适配 |

## 数据与安全

- 新增 Flyway V4：`client_metadata`、`system_setting`，扩展回调字段容量；V1–V3 未修改。
- 应用归属隔离、邮箱验证、每用户配额与限流；管理员停用锁无法由用户解除，配额和状态变更考虑并发。
- 回调与主页同源，正式 HTTPS，本地仅允许回环 HTTP；两条精确回调均已执行真实授权码 + PKCE 交换。
- Secret 只在创建/重置时返回，数据库保存 BCrypt；SMTP 密码与 Turnstile Secret 使用 AES-256-GCM，后台不回显。
- 图标限 256 KB、16–1024 像素，仅 PNG/JPEG/WebP；拒绝 SVG，公开读取带 nosniff、CSP 与版本缓存。
- 动态 SMTP 关闭时使用服务端环境配置；验证码默认关闭，开启时验证失败或不可用均拒绝受保护请求。

## 校验：前端

`npm run lint`、`npm run build` 通过。中英文 363 个 key 对齐，无新增 TS/TSX、v-html 或原生下拉。既有 Element Plus bundle 大于 500 KB 提示仍存在，不阻断构建。

## 校验：后端

`./server/mvnw.ps1 -q verify` 通过，20/20：既有 11 项 + 新增 9 项，零失败、零跳过。

覆盖归属与越权、未验证邮箱、配额、管理员锁、图标格式/尺寸/安全头、配置加密与保留/清除、动态注册，以及受控 siteverify 的缺 token、失败、错误 action、503 和成功场景。

## 校验：端到端

独立 `linyan_e2e` 数据库、`http://127.0.0.1:5176`：`npm run test:e2e` 29/29 通过，既有 23 项 + 新增 6 项。

验证真实双回调、图标、一次性凭据复制与密钥重置、SMTP 本地真实收信、敏感配置不回显；浏览器模拟验证码脚本验证按需加载、主题/语言更新、过期、失败重试与卸载。新页面覆盖 zh-CN/en-US × light/dark × 390/768/1280px，检查标题、lang、主题、横向溢出和键盘选择器。

截图在 `.local/p1-screenshots/`，包含新页面矩阵、新建与凭据手机弹窗、应用图标授权页。

## 本地运行

- 应用对接：`http://127.0.0.1:5174/account/apps`。
- 系统配置：`http://127.0.0.1:5174/admin/settings`（管理员）。
- 邮件收件箱：`http://127.0.0.1:8025`。
- 管理员开发凭据继续使用 `.local/dev-admin.json`，摘要不复制密码。

开发后端已更新到 8080，健康探针和新接口实际检查通过；V4 已迁移，原有 8 个用户、2 个客户端保留。默认验证码关闭、SMTP 回退本地通道。

## 运维边界与文档

生产须配置并单独备份 `ID_SETTINGS_KEY`，不能直接替换已有加密数据的密钥。多实例动态配置缓存最长 10 秒；配置保存对当前实例提交后即时生效。纯浏览器 SPA 使用 PUBLIC + PKCE，机密 Secret 仅存服务端。

本次外部验证码使用受控模拟、本地 SMTP 真实收信；正式 Cloudflare 站点和生产 SMTP 仍需环境凭据验收。没有新增 Maven/NPM 依赖。

- [接口文档](docs/API.md)
- [OIDC 接入说明](docs/OIDC.md)
- [运行与恢复手册](docs/RUNBOOK.md)
