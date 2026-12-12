# 林言 ID（Linyan ID）应用对接工作台与管理后台动态配置重构计划书

> **执行说明（给实施 Agent）**：本计划书在既有 P0 架构（Java 17 + Spring Boot 3.5.16 + Spring Authorization Server + Spring JDBC + Flyway + PostgreSQL 17；前端 Vue 3 + Vite + Element Plus + 纯 JavaScript + 曜石青瓷设计系统）之上，增量设计并落地两大 P1 核心能力：
> 1. **用户工作台「应用对接」**：已验证邮箱的用户可在工作台配置应用图标（可选）、名称、URL，自动生成并管理 **Client ID、Client Secret、后端回调地址、前端回调地址**，并与真实 OIDC 授权流、授权确认页、已授权应用列表无缝打通。
> 2. **管理后台「系统配置」**：管理员可在后台动态配置**账号注册策略**、**注册与找回密码发信邮箱（SMTP，含在线测试发信）**、以及 **Cloudflare Turnstile 人机验证**，无需重启服务即时生效。
> 3. **网站品牌 Icon（Favicon）**：为林言 ID 平台补齐与「曜石青瓷 · 建筑秩序」及 `LBrandMark` 完全一致的矢量网站图标（`public/favicon.svg`）并在 `index.html` 中声明，消除浏览器标签页默认空白地球图标。
>
> **严守红线**：禁止破坏既有 P0 全部 10 项后端集成测试、13 组 Playwright E2E 测试及 [`PROJECT_RULES.md`](../PROJECT_RULES.md)（纯 JS 无 `.ts`/`.tsx`、无 `v-html`、无原生 `<select>`、全双语、明/暗/系统主题、390px/768px/1280px 零横向溢出、禁止修改已执行的 Flyway `V1–V3` 迁移）。

---

## 1. 总体架构与核心设计决策

```mermaid
flowchart TB
    subgraph FE["Vue 3 前端（纯 JS · 曜石青瓷体系）"]
        AuthV["views/AuthView.vue + LTurnstile.vue"]
        AcctApps["/account/apps → AccountApps.vue + AccountAppDialog.vue"]
        ConsentV["/consent → ConsentView.vue（展示应用图标与主页）"]
        AdminSet["/admin/settings → AdminSettingsPanel.vue（注册/SMTP/Turnstile）"]
    end

    subgraph BE["Spring Boot 模块化单体"]
        DevCtrl["applications/DeveloperAppController.java (/api/v1/account/apps/**)"]
        IconSvc["applications/AppIconService.java (/api/v1/apps/{clientId}/icon)"]
        ClientsSvc["applications/Clients.java（扩展用户自建与双回调生成）"]
        SetCtrl["admin/AdminSettingsController.java (/api/v1/admin/settings/**)"]
        SetSvc["settings/SystemSettingsService.java + SettingCrypto.java (AES-256-GCM)"]
        MailSvc["notification/MailService.java（动态 SMTP + 默认回退 + 测试发信）"]
        TurnSvc["authentication/TurnstileService.java + TurnstileLoginFilter.java"]
    end

    subgraph DB["PostgreSQL 17 (Flyway V4)"]
        MetaTbl["client_metadata（归属/URL/双回调/图标二进制/管理员停用锁）"]
        SetTbl["system_setting（动态配置键值对 + 密文标记）"]
        OAuthTbl["oauth2_registered_client + client_status（既有表，100% 兼容）"]
    end

    AcctApps --> DevCtrl --> ClientsSvc
    DevCtrl --> IconSvc
    ClientsSvc --> MetaTbl
    ClientsSvc --> OAuthTbl
    ConsentV --> IconSvc
    AdminSet --> SetCtrl --> SetSvc --> SetTbl
    AuthV --> TurnSvc --> SetSvc
    MailSvc --> SetSvc
```

### 1.1 关键架构与安全决策

| 领域 | 核心决策 | 安全与兼容性依据 |
| --- | --- | --- |
| **自动生成应用凭据与双回调** | 用户输入「名称 + 主页 URL（+ 可选图标）」后，后端自动生成全局唯一 `Client ID`（`ly_app_<16位随机URL安全串>`）、256-bit `Client Secret`（`CONFIDENTIAL` 默认）、默认**后端回调地址** `{baseUrl}/api/auth/linyan/callback` 与默认**前端回调地址** `{baseUrl}/auth/callback`（前端输入 URL 时实时预览并允许同源微调），两者自动写入 `oauth2_registered_client.redirect_uris` | 满足 RFC 9700 回调地址精确匹配，开箱同时支持 BFF 服务端回调与 SPA 前端回调；`Client Secret` 数据库仅存 BCrypt 哈希、仅创建/重置时展示一次 |
| **用户应用权限边界** | 仅 `ACTIVE` 且**邮箱已验证**用户可创建/管理；单用户默认配额 `20` 个应用；所有接口按 `owner_user_id = currentUser.id` 强隔离；回调地址强制与主页 URL **同 Origin**（本地回环允许同 host 不同端口）；若应用被**管理员停用**（`disabled_by_admin = true`），普通用户无法自行重新启用 | 防止开放重定向滥用、防资源耗尽、防普通用户绕过管理员封禁、防越权读写他人应用 |
| **应用图标安全存储** | 可选上传至 `POST /api/v1/account/apps/{clientId}/icon`（`multipart/form-data`），存库 `client_metadata.icon_bytes`；严格服务端魔数嗅探仅允许 **PNG / JPEG / WebP**，上限 `256 KB` 且经 `ImageIO` 校验尺寸 `<= 1024×1024`；通过 `GET /api/v1/apps/{clientId}/icon` 提供带 `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'` 与强缓存响应 | **严禁上传 SVG** 彻底杜绝 Stored XSS；无外部对象存储依赖，备份演练随 PostgreSQL dump 一并恢复 |
| **动态配置静态加密** | 新增 `SettingCrypto`（`AES/GCM/NoPadding`，256-bit 密钥 + 12 字节随机 IV），加密 `mail.password` 与 `turnstile.secretKey` 后落库；API 永不回传明文，仅返回 `hasPassword`/`hasSecretKey`；编辑留空即保持原值；`prod` profile 由 `ProductionChecks` 强制校验环境变量 `ID_SETTINGS_KEY` 已配置，本地开发自动在密钥目录持久化 `.local/settings.key` | 满足敏感凭据静态加密、无明文泄露、本地零配置启动与生产强管控 |
| **动态 SMTP 通道与回退** | 数据库未启用自定义 SMTP 时，无缝回退 Spring Boot 启动配置（本地 `127.0.0.1:1025` 收件箱）；启用后按配置动态构建带 5s 超时的 `JavaMailSenderImpl`（支持 `NONE`/`STARTTLS`/`SSL_TLS`、发件人显示名、以及可选的注册验证/找回密码独立发件人覆盖），并提供管理员**测试发信**接口 | 100% 兼容既有本地开发与全部自动化测试；避免配错 SMTP 导致全站发信中断 |
| **Cloudflare Turnstile 防护** | 后台动态启停，默认关闭；支持按场景勾选保护（注册 / 登录 / 找回密码 / 重发验证邮件）；前端仅在启用且当前模式受保护时按需加载官方脚本并跟随明暗主题与中英语言；后端使用 Java 17 内置 `HttpClient` 调 `siteverify`（支持配置 `id.turnstile.verify-url` 便于测试），采用 **Fail-Closed** 策略并在登录过滤链前置 `TurnstileLoginFilter` | 零新增 Maven/NPM 依赖；关闭时零外网请求；不破坏任何既有无验证码测试脚本 |

---

## 2. 数据库增量迁移设计（Flyway `V4`）

**文件路径**：新建 `server/src/main/resources/db/migration/V4__developer_apps_and_settings.sql`（严禁修改已执行的 `V1`、`V2`、`V3`）。

```sql
-- V4: 用户工作台应用元数据（图标、主页与双回调）+ 管理后台动态系统配置
create table client_metadata (
  client_id varchar(100) primary key references client_status(client_id) on delete cascade,
  owner_user_id varchar(36) references id_user(id) on delete set null,
  homepage_url varchar(512),
  backend_callback_url varchar(512),
  frontend_callback_url varchar(512),
  icon_bytes bytea,
  icon_content_type varchar(40),
  icon_updated_at timestamptz,
  disabled_by_admin boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index idx_client_metadata_owner
  on client_metadata(owner_user_id, created_at desc);

create table system_setting (
  setting_key varchar(100) primary key,
  setting_value text not null,
  encrypted boolean not null default false,
  updated_by varchar(36),
  updated_at timestamptz not null default now()
);
```

### `system_setting` 键值约定

| `setting_key` | 类型 / 示例 | `encrypted` | 默认回退值 | 说明 |
| --- | --- | --- | --- | --- |
| `registration.open` | `"true"` / `"false"` | `false` | `${id.registration-open}` | 是否开放新用户公开注册 |
| `registration.allow_user_app_creation` | `"true"` / `"false"` | `false` | `"true"` | 是否允许已验证用户在工作台自助创建应用 |
| `registration.max_apps_per_user` | `"20"`（范围 `1–100`） | `false` | `"20"` | 单用户最多可创建的应用数 |
| `mail.enabled` | `"true"` / `"false"` | `false` | `"false"` | 是否使用后台动态 SMTP 覆盖环境变量发信 |
| `mail.host` | `"smtp.example.com"` | `false` | `${spring.mail.host}` | SMTP 服务器主机名 |
| `mail.port` | `"587"` / `"465"` | `false` | `${spring.mail.port}` | SMTP 端口（`1–65535`） |
| `mail.encryption` | `"NONE"` / `"STARTTLS"` / `"SSL_TLS"` | `false` | 按 `SMTP_TLS` 推导 | 传输加密方式 |
| `mail.auth` | `"true"` / `"false"` | `false` | `${spring.mail.properties.mail.smtp.auth}` | 是否启用 SMTP 用户名/密码认证 |
| `mail.username` | `"noreply@example.com"` | `false` | `${spring.mail.username}` | SMTP 登录账号 |
| `mail.password` | `enc:v1:...` | **`true`** | `${spring.mail.password}` | SMTP 密码/授权码（AES-256-GCM 加密） |
| `mail.from` | `"noreply@example.com"` | `false` | `${id.mail-from}` | 默认发件人邮箱 |
| `mail.from_name` | `"林言 ID"` | `false` | `""` | 发件人显示名称（可选） |
| `mail.verify_from` | `""` 或 `"verify@example.com"` | `false` | 回退 `mail.from` | 账号注册验证邮件专用发件邮箱（可选） |
| `mail.reset_from` | `""` 或 `"security@example.com"` | `false` | 回退 `mail.from` | 找回密码邮件专用发件邮箱（可选） |
| `turnstile.enabled` | `"true"` / `"false"` | `false` | `"false"` | 是否全局启用 Cloudflare Turnstile |
| `turnstile.site_key` | `"0x4AAA..."` | `false` | `""` | Cloudflare Turnstile 公开 Site Key |
| `turnstile.secret_key` | `enc:v1:...` | **`true`** | `""` | Cloudflare Turnstile Secret Key（AES-256-GCM 加密） |
| `turnstile.protect_register` | `"true"` / `"false"` | `false` | `"true"` | 注册是否校验 Turnstile |
| `turnstile.protect_login` | `"true"` / `"false"` | `false` | `"false"` | 登录是否校验 Turnstile |
| `turnstile.protect_forgot_password` | `"true"` / `"false"` | `false` | `"true"` | 找回密码是否校验 Turnstile |
| `turnstile.protect_resend_verification` | `"true"` / `"false"` | `false` | `"true"` | 重发验证邮件是否校验 Turnstile |
| `turnstile.theme` | `"auto"` / `"light"` / `"dark"` | `false` | `"auto"` | 小组件主题（`auto` 跟随用户当前明暗模式） |

---

## 3. REST API 契约规范（全部位于 `/api/v1`）

### 3.1 公开配置与图标读取接口

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | 输入 / 响应 |
| --- | --- | --- | --- |
| `GET` | `/auth/config` | 公开 | 扩展为 `{ registrationOpen, allowUserAppCreation, turnstile: { enabled, siteKey, theme, actions: { register, login, forgotPassword, resendVerification } } }`（100% 兼容原有 `registrationOpen` 字段） |
| `GET` | `/apps/{clientId}/icon` | 公开 | 返回已上传的应用图标二进制流（`image/png` / `image/jpeg` / `image/webp`），未上传返回 `404 NOT_FOUND`；附安全响应头 `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'`、`Cache-Control: public, max-age=86400` |

### 3.2 用户工作台应用对接接口（需登录；创建/修改/上传需已验证邮箱）

| 方法 | 路径（省略 `/api/v1`） | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- |
| `GET` | `/account/apps` | 获取当前用户拥有的应用列表及配额信息 | `200 { items: AppView[], count, maxAllowed, allowCreation, oidc: { issuer, discoveryUrl, authorizationEndpoint, tokenEndpoint, userinfoEndpoint, jwksUri } }` |
| `POST` | `/account/apps` | JSON: `{ name, homepageUrl, backendCallbackUrl?, frontendCallbackUrl?, type?, scopes? }`；未传回调时后端基于 `homepageUrl` 自动生成默认前/后端回调；自动生成 `ly_app_*` `Client ID` 与（机密模式）`Client Secret` | `201 AppView`（额外含一次性明文 `secret`） |
| `GET` | `/account/apps/{clientId}` | 查询单个自有应用详情（非本人返回 `404`） | `200 AppView` |
| `PUT` | `/account/apps/{clientId}` | JSON: `{ name, homepageUrl, backendCallbackUrl, frontendCallbackUrl, scopes? }`；修改回调或范围撤销该应用既有授权/同意 | `200 AppView` |
| `POST` | `/account/apps/{clientId}/icon` | `multipart/form-data` 字段 `file`（PNG/JPEG/WebP，`<= 256 KB`，`<= 1024×1024`） | `200 { iconUrl }` |
| `DELETE` | `/account/apps/{clientId}/icon` | 清除应用自定义图标，恢复默认首字母徽标 | `204` |
| `POST` | `/account/apps/{clientId}/secret` | JSON: `{ confirmed: true }`；仅机密客户端可重置，撤销旧令牌 | `200 { secret }`（仅本次显示） |
| `PATCH` | `/account/apps/{clientId}/status` | JSON: `{ enabled: boolean, confirmed: true }`；若 `disabledByAdmin == true` 且试图启用则拒绝返回 `403 APP_ADMIN_DISABLED` | `204` |
| `DELETE` | `/account/apps/{clientId}` | JSON 或 Query 确认 `confirmed=true`（建议 `POST` 或 `DELETE` 带 body/header，优先 `DELETE /account/apps/{clientId}?confirmed=true` 避免部分代理丢弃 DELETE Body！）；级联删除授权、同意、元数据、状态及客户端记录 | `204` |

**`AppView` 标准结构**：
```json
{
  "id": "ly_app_k8m2p9x4q1v7n3w5",
  "name": "Acme Workspace",
  "type": "CONFIDENTIAL",
  "homepageUrl": "https://app.acme.example",
  "backendCallbackUrl": "https://app.acme.example/api/auth/linyan/callback",
  "frontendCallbackUrl": "https://app.acme.example/auth/callback",
  "redirectUris": [
    "https://app.acme.example/api/auth/linyan/callback",
    "https://app.acme.example/auth/callback"
  ],
  "scopes": ["openid", "profile", "email"],
  "enabled": true,
  "disabledByAdmin": false,
  "hasIcon": true,
  "iconUrl": "/api/v1/apps/ly_app_k8m2p9x4q1v7n3w5/icon?v=1796999000000",
  "createdAt": "2026-12-11T07:20:00Z",
  "updatedAt": "2026-12-11T07:20:00Z"
}
```

### 3.3 管理后台动态配置接口（仅 `ROLE_ADMIN`，所有写入要求 `confirmed: true`）

| 方法 | 路径（省略 `/api/v1/admin`） | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- |
| `GET` | `/settings` | 获取三组系统配置的完整脱敏快照（含 `hasPassword`、`hasSecretKey`、当前是否正在使用数据库 SMTP 或环境变量回退） | `200 SettingsView` |
| `PUT` | `/settings/registration` | JSON: `{ registrationOpen, allowUserAppCreation, maxAppsPerUser, confirmed: true }` | `200 RegistrationSettingsView` |
| `PUT` | `/settings/mail` | JSON: `{ enabled, host, port, encryption, auth, username, password?, clearPassword?, from, fromName?, verifyFrom?, resetFrom?, confirmed: true }`；`password` 留空且 `clearPassword != true` 时保留原密文 | `200 MailSettingsView` |
| `POST` | `/settings/mail/test` | JSON: `{ to, useSaved?, host?, port?, encryption?, auth?, username?, password?, from?, fromName? }`；管理员限流 `10次/10分钟`；支持直接用当前表单草稿（密码留空时自动复用已保存密码）发一封测试邮件 | `200 { delivered: true }` 或 `503 MAIL_TEST_FAILED` |
| `PUT` | `/settings/turnstile` | JSON: `{ enabled, siteKey, secretKey?, clearSecretKey?, protectRegister, protectLogin, protectForgotPassword, protectResendVerification, theme, confirmed: true }`；若 `enabled=true` 且缺少 `siteKey` 或无有效 `secretKey` 返回 `400 TURNSTILE_CONFIG_INVALID` | `200 TurnstileSettingsView` |

### 3.4 新增稳定错误码与审计事件

- **新增错误码**（同步写入 `src/locales/zh-CN.js` 与 `src/locales/en-US.js` 的 `errors`）：
  - `CAPTCHA_REQUIRED`（`400`）：请先完成人机验证
  - `CAPTCHA_FAILED`（`400`）：人机验证未通过，请重试
  - `CAPTCHA_UNAVAILABLE`（`503`）：人机验证服务暂不可用，请稍后重试
  - `APP_CREATION_DISABLED`（`403`）：管理员暂未开放自助创建应用
  - `APP_QUOTA_EXCEEDED`（`400`）：已达到单用户可创建的应用数量上限
  - `APP_ADMIN_DISABLED`（`403`）：该应用已被管理员停用，无法自行启用
  - `CALLBACK_ORIGIN_MISMATCH`（`400`）：回调地址必须与应用主页 URL 同源
  - `ICON_INVALID`（`400`）：仅支持有效的 PNG、JPEG 或 WebP 图片文件
  - `ICON_TOO_LARGE`（`400`）：图标文件大小不能超过 256 KB
  - `MAIL_TEST_FAILED`（`503`）：测试邮件发送失败，请检查 SMTP 主机、端口、加密方式与凭据
  - `TURNSTILE_CONFIG_INVALID`（`400`）：启用 Turnstile 前必须填写 Site Key 和 Secret Key
- **新增审计事件**（同步写入 `events`）：
  - `CLIENT_DELETED`、`CLIENT_ICON_UPDATED`、`SETTINGS_REGISTRATION_UPDATED`、`SETTINGS_MAIL_UPDATED`、`SETTINGS_MAIL_TESTED`、`SETTINGS_TURNSTILE_UPDATED`、`CAPTCHA_FAILED`

---

## 4. 分阶段详细实施路线图（Agent 执行手册）

### Stage 1：数据库迁移（`V4`）与动态配置/静态加密服务

**目标**：建立数据库表结构、AES-256-GCM 敏感配置加解密组件与 `SystemSettingsService` 配置中心。

#### 精确文件清单与改法
1. **新建 `server/src/main/resources/db/migration/V4__developer_apps_and_settings.sql`**：按第 2 节完整建表与建索引。
2. **新增配置项**：
   - 编辑 `server/src/main/resources/application.yml`：在 `id:` 下增加：
     ```yaml
     id:
       settings-key: ${ID_SETTINGS_KEY:}
       turnstile:
         verify-url: ${ID_TURNSTILE_VERIFY_URL:https://challenges.cloudflare.com/turnstile/v0/siteverify}
     ```
   - 编辑 `server/src/main/resources/application-prod.yml`：在 `id:` 下增加 `settings-key: ${ID_SETTINGS_KEY}`。
   - 编辑 `.env.example` 与 `infra/server.env.example`：补充 `ID_SETTINGS_KEY=`（附生成 32 字节 Base64 密钥命令注释）。
3. **新建 `server/src/main/java/com/linyan/id/settings/SettingCrypto.java`**：
   - 使用 `AES/GCM/NoPadding`（256-bit key, 12-byte random IV, 128-bit tag），密文前缀 `enc:v1:`。
   - 密钥加载策略：
     - 若 `${id.settings-key}` 非空：Base64 解码验证为 32 字节；
     - 若为空（仅非 `prod` profile 允许）：在 `Path.of(keyPath).getParent().resolve("settings.key")` 读取或首次自动生成 32 字节 Base64 密钥（支持多进程安全写入并设只读权限），确保本地重启后密文仍可解密。
   - 提供 `encrypt(String plain)` 与 `decrypt(String stored)` 方法，严禁把明文或密钥写入异常消息或日志。
4. **编辑 `server/src/main/java/com/linyan/id/common/ProductionChecks.java`**：
   - 注入 `@Value("${id.settings-key:}") String settingsKey`，在 `prod` 启动校验中要求 `settingsKey` 非空且为合法 32 字节 Base64，否则拒绝启动。
5. **新建 `server/src/main/java/com/linyan/id/settings/SystemSettingsService.java`**：
   - 封装对 `system_setting` 表的读取、原子批量更新（`@Transactional`）、内存快照缓存（写入时刷新，可选 10s 短 TTL 防多实例过期）。
   - 提供强类型快照 record：`RegistrationSettings`、`MailSettings`（含解密后的运行态凭据，供 `MailService` 内部调用）、`TurnstileSettings`（含解密后的运行态 `secretKey`，供 `TurnstileService` 内部调用），以及面向 API 的**严格脱敏视图**（绝不输出 `password` / `secretKey` 明文）。
   - 提供 `publicAuthConfig()` 返回给 `GET /api/v1/auth/config` 使用。

**Stage 1 自检**：`./server/mvnw.ps1 -q test-compile` 通过，Flyway 校验无误。

---

### Stage 2：动态注册策略、动态 SMTP 邮箱、Cloudflare Turnstile 与管理配置接口

**目标**：让三类配置全部具备真实的后端运行态生效能力与管理员 API。

#### 精确文件清单与改法
1. **编辑 `server/src/main/java/com/linyan/id/account/Accounts.java`**：
   - 注入 `SystemSettingsService settings` 替代原有的静态 `final boolean open`。
   - `registrationOpen()` 与 `register(...)` 改为实时调用 `settings.registration().registrationOpen()`。
2. **重构 `server/src/main/java/com/linyan/id/notification/MailService.java`**：
   - 注入 `SystemSettingsService settings`，保留默认 `JavaMailSender defaultSender` 与 `@Value("${id.mail-from}") String defaultFrom`。
   - 封装 `buildSender(MailSettings cfg)`：当 `cfg.enabled()` 且 `cfg.host()` 非空时，动态创建 `JavaMailSenderImpl` 并设置 `host`、`port`、`username`、`password`、`UTF-8` 编码及超时属性（`mail.smtp.connectiontimeout=5000`, `mail.smtp.timeout=5000`, `mail.smtp.writetimeout=5000`），按 `encryption` 设置 `STARTTLS`（`starttls.enable=true`, `starttls.required=true`）或 `SSL_TLS`（`ssl.enable=true`）或 `NONE`；否则回退 `defaultSender`。
   - 使用 `MimeMessageHelper` 支持可选的 `fromName`（发件人显示名）以及按用途选择发件人（`VERIFY` 优先 `verifyFrom` → `from`；`RESET` 优先 `resetFrom` → `from`），发信失败依旧记录脱敏日志并抛 `503 MAIL_UNAVAILABLE`。
   - 新增 `sendTest(MailSettings draftOrSaved, String to, String locale)`：发送一封包含时间戳的中/英文测试邮件，失败抛 `503 MAIL_TEST_FAILED`（脱敏不暴露底层凭据）。
3. **新建 `server/src/main/java/com/linyan/id/authentication/TurnstileService.java`**：
   - 注入 `SystemSettingsService settings`、`AuditService audit`、`ObjectMapper json` 与 `@Value("${id.turnstile.verify-url}") String verifyUrl`。
   - 使用 `java.net.http.HttpClient`（connectTimeout 3s, request timeout 5s）。
   - 核心方法 `verify(String action, String token, String remoteIp)`：
     - `action` 枚举支持 `"register"`、`"login"`、`"forgot_password"`、`"resend_verification"`。
     - 若 `!cfg.enabled()` 或该 `action` 未开启保护 → 立即返回。
     - 若 `token == null || token.isBlank() || token.length() > 2048` → 抛 `400 CAPTCHA_REQUIRED`。
     - 发送表单 POST 到 `verifyUrl`（`secret`, `response`, `remoteip`），解析 JSON：要求 `success == true` 且若响应含非空 `action` 字段则须等于期望 `action`。不通过则写审计 `audit.record(null, action, "CAPTCHA_FAILED", "FAILURE")` 并抛 `400 CAPTCHA_FAILED`；网络/5xx 异常抛 `503 CAPTCHA_UNAVAILABLE`（Fail-Closed）。
4. **新建 `server/src/main/java/com/linyan/id/authentication/TurnstileLoginFilter.java` 并更新 `SecurityConfig.java`**：
   - `TurnstileLoginFilter extends OncePerRequestFilter`：仅拦截 `POST /api/v1/auth/login`；调用 `turnstile.verify("login", firstNonBlank(req.getParameter("turnstileToken"), req.getParameter("cf-turnstile-response")), req.getRemoteAddr())`；捕获 `ApiException` 后写回标准 JSON `{ "code": e.code }` 与对应 HTTP 状态码。
   - 在 `SecurityConfig.java` 的 `platform` FilterChain 中将其注册在 `LoginRateFilter` 之后、`UsernamePasswordAuthenticationFilter` 之前。
5. **编辑 `server/src/main/java/com/linyan/id/account/AccountController.java`**：
   - `GET /api/v1/auth/config` 改为返回 `settings.publicAuthConfig()`。
   - `Registration` record 补充可选字段 `String turnstileToken`；`Mail` record 补充可选字段 `String turnstileToken`（不加 `@NotBlank`，保持 100% 向后兼容）。
   - 在 `register`、`forgot`、`resend` 方法中（限流检查之后）调用 `turnstile.verify(...)`。
6. **新建 `server/src/main/java/com/linyan/id/admin/AdminSettingsController.java`**：
   - 路由前缀 `@RequestMapping("/api/v1/admin/settings")`，自动受 `SecurityConfig` 的 `/api/v1/admin/** → hasRole("ADMIN")` 保护。
   - 实现第 3.3 节全部 5 个接口，校验 `confirmed == true`、邮箱格式、端口范围、Turnstile 启用完整性，限制测试发信频率（`limits.hit("mail-test:" + p.getName(), 10, 600)`），并写入对应审计事件。

**Stage 2 自检**：`./server/mvnw.ps1 -q verify`（确保既有 10 项后端集成测试继续全部通过）。

---

### Stage 3：用户工作台「应用对接」后端服务、图标安全处理与协议联动

**目标**：实现用户自助创建/管理应用、自动生成凭据与前后端回调地址、安全图标上传读取，并与授权确认页、已授权应用、管理后台联动。

#### 精确文件清单与改法
1. **新建 `server/src/main/java/com/linyan/id/applications/AppIconService.java`**：
   - 常量：`MAX_BYTES = 256 * 1024`（256 KB），`MAX_DIMENSION = 1024`。
   - `ValidatedIcon validate(MultipartFile file)`：
     - 非空检查、大小超 `256 KB` 抛 `400 ICON_TOO_LARGE`；
     - 读取字节数组并严格校验文件魔数（PNG `89 50 4E 47 0D 0A 1A 0A`；JPEG `FF D8 FF`；WebP `RIFF....WEBP`），**拒绝 SVG、GIF、HTML 及一切未知格式**，失败抛 `400 ICON_INVALID`；
     - 对 PNG/JPEG 使用 `ImageIO.read(new ByteArrayInputStream(bytes))` 验证可正常解码且宽/高均在 `16..1024` 之间（WebP 若无原生 ImageIO 插件则解析 VP8/VP8L/VP8X 帧头宽高或在校验魔数 + 最小长度后放行，绝不信任客户端声明的 `Content-Type`）。
   - 提供 `loadIcon(String clientId)` 返回 `IconData(byte[] bytes, String contentType, Instant updatedAt)` 供公开读取接口使用。
2. **扩展 `server/src/main/java/com/linyan/id/applications/Clients.java`**：
   - 保持现有管理员 `upsert`、`status`、`reset`、`list` 方法签名与行为完全兼容！
   - 新增辅助规范化与回调生成方法：
     - `normalizeHomepageUrl(String raw)`：校验合法 `https://`（本地允许 loopback `http://127.0.0.1[:port]` / `localhost[:port]` / `[::1][:port]`），禁止 `*`、userinfo、fragment，长度 `<= 512`，去除末尾多余 `/`。
     - `defaultBackendCallback(String baseUrl)` → `baseUrl + "/api/auth/linyan/callback"`。
     - `defaultFrontendCallback(String baseUrl)` → `baseUrl + "/auth/callback"`。
     - `validateSameOriginCallback(String homepageUrl, String callbackUrl)`：先做完整回调 URI 合法性校验，再校验回调与 `homepageUrl` 同 Origin（scheme + host + port 一致；若是本地 loopback `127.0.0.1`/`localhost`/`[::1]` 允许同 host 不同端口以便本地前后端分端口调试），否则抛 `400 CALLBACK_ORIGIN_MISMATCH`。
     - `generateClientId()`：生成 `"ly_app_" + 16位随机小写字母数字`（碰撞时重试），满足 `[a-zA-Z0-9_-]{3,80}`。
   - 新增用户工作台业务方法（全部 `@Transactional`）：
     - `listByOwner(String userId)`：查询 `client_metadata.owner_user_id = ?` 关联的完整 `AppView` 列表。
     - `getOwned(String userId, String clientId)`：校验 `owner_user_id.equals(userId)`，不匹配抛 `404 NOT_FOUND`（不泄露他人应用是否存在）。
     - `createForUser(String userId, UserAppInput input)`：
       - 检查 `settings.registration().allowUserAppCreation()`（关闭抛 `403 APP_CREATION_DISABLED`）；
       - 检查用户当前名下应用数 `< settings.registration().maxAppsPerUser()`（超限抛 `400 APP_QUOTA_EXCEEDED`）；
       - 默认 `type = CONFIDENTIAL`（若显式传入 `PUBLIC` 也允许），默认 `scopes = ["openid", "profile", "email"]`；
       - 未传 `backendCallbackUrl` / `frontendCallbackUrl` 时自动按 `homepageUrl` 生成默认值；校验双回调同源并去重写入 `redirectUris`；
       - 写入 `oauth2_registered_client`、`client_status`、`client_metadata`；写审计 `CLIENT_CREATED`；返回含一次性明文 `secret` 的 `AppView`。
     - `updateForUser(String userId, String clientId, UserAppInput input)`：校验归属 → 校验名称/主页/双回调/scopes → 更新 `oauth2_registered_client` 与 `client_metadata` → 撤销该客户端既有 authorization 与 consent → 写审计 `CLIENT_UPDATED`。
     - `updateIconForUser(String userId, String clientId, byte[] bytes, String contentType)` & `deleteIconForUser(String userId, String clientId)`：校验归属并更新 `client_metadata.icon_*`，写审计 `CLIENT_ICON_UPDATED`。
     - `resetForUser(String userId, String clientId)`：校验归属 → 复用 `reset(userId, clientId)`。
     - `statusForUser(String userId, String clientId, boolean enabled)`：校验归属；若 `enabled == true` 且 `disabled_by_admin == true` → 抛 `403 APP_ADMIN_DISABLED`；否则更新 `client_status.enabled` 并在停用时清理令牌与同意。
     - `deleteForUser(String userId, String clientId)`：校验归属 → 事务内按外键顺序删除 `oauth2_authorization`、`oauth2_authorization_consent`、`client_metadata`、`client_status`、`oauth2_registered_client` → 写审计 `CLIENT_DELETED`。
   - 同步更新管理员 `status(actor, id, enabled)`：在更新 `client_status` 的同时，若 `client_metadata` 存在记录则更新 `disabled_by_admin = !enabled`（停用时锁死，启用时解锁）。
   - 同步更新 `view(RegisteredClient c)`：`LEFT JOIN client_metadata`（及 `identity_email` 获取 `ownerEmail`），在保持原有 `id`/`name`/`type`/`redirectUris`/`scopes`/`enabled` 字段完全不变的前提下，附加 `homepageUrl`、`backendCallbackUrl`、`frontendCallbackUrl`、`hasIcon`、`iconUrl`、`ownerEmail`、`disabledByAdmin`、`createdAt`、`updatedAt`。
3. **新建 `server/src/main/java/com/linyan/id/applications/DeveloperAppController.java`**：
   - 实现第 3.1（`GET /api/v1/apps/{clientId}/icon`）与第 3.2 节（`/api/v1/account/apps/**`）全部接口。
   - 所有创建/编辑/图标/重置/启停接口先调用 `accounts.requireActive(p.getName(), true)`（强制账号活跃且邮箱已验证）；读取列表 `GET /api/v1/account/apps` 仅需 `requireActive(p.getName(), false)` 以便未验证用户进入页面能看到友好提示。
   - 对 `POST /api/v1/account/apps` 与图标上传施加每用户限流（`app-create:<userId>` 20次/小时，`app-icon:<userId>` 30次/小时）。
   - 同时返回 OIDC 对接端点汇总（基于 `${id.issuer}` 组装 `discoveryUrl`、`authorizationEndpoint`、`tokenEndpoint`、`userinfoEndpoint`、`jwksUri`）。
4. **联动更新 `server/src/main/java/com/linyan/id/grants/GrantController.java`**：
   - `GET /api/v1/consent`：在响应 Map 中补充 `homepageUrl` 与 `iconUrl`（若该应用有图标则为 `/api/v1/apps/{clientId}/icon?v=...`，否则为空字符串）。
   - `GET /api/v1/account/grants`：SQL `LEFT JOIN client_metadata m on m.client_id = c.client_id`，补充 `homepage_url`、`icon_updated_at`（前端有 `icon_updated_at` 即拼接 `iconUrl`）。
5. **配置上传大小限制**：
   - 在 `server/src/main/resources/application.yml` 补充 `spring.servlet.multipart.max-file-size: 512KB` 与 `max-request-size: 1MB`，防止超大请求打满内存。

**Stage 3 自检**：`./server/mvnw.ps1 -q verify` 通过。

---

### Stage 4：前端网站 Favicon、Cloudflare Turnstile 公共组件与认证页集成

**目标**：补齐林言 ID 网站品牌 Favicon，新增主题/语言自适应的 `<LTurnstile />` 组件并优雅集成到 `AuthView.vue`。

#### 精确文件清单与改法
1. **新增 `public/favicon.svg` 并编辑 `index.html`（网站 Favicon）**：
   - 新建 `public/favicon.svg`，复用新版曜石青瓷渐变底与 `LBrandMark.vue` 同款等距双线几何 `L`（适配 16×16 / 32×32 / 64×64 浏览器标签页与书签栏，在浅色与深色浏览器顶栏中均高对比清晰）：
     ```xml
     <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" fill="none">
       <defs>
         <linearGradient id="g" x1="0%" y1="0%" x2="100%" y2="100%">
           <stop offset="0%" stop-color="#0A1319" />
           <stop offset="54%" stop-color="#0E2429" />
           <stop offset="100%" stop-color="#0F9D7A" />
         </linearGradient>
       </defs>
       <rect width="64" height="64" rx="16" fill="url(#g)" />
       <rect x="1.5" y="1.5" width="61" height="61" rx="14.5" stroke="#2DD4BF" stroke-opacity="0.32" stroke-width="1.5" />
       <g transform="translate(11 12)" stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2">
         <path d="M7 12 15 4v24h20l-8 8H7V12Z" stroke="#F3F6FA" />
         <path d="M11 8v24h20" stroke="#2DD4BF" stroke-opacity="0.92" />
       </g>
     </svg>
     ```
   - 在 `index.html` 的 `<head>` 中加入：
     ```html
     <link rel="icon" type="image/svg+xml" href="/favicon.svg" />
     ```
   - 核查 `vite.config.js` 默认 `publicDir: 'public'`，确保 `npm run build` 后 `dist/favicon.svg` 自动输出，且 `infra/nginx.conf` 中静态文件能正常直接命中 `/favicon.svg`（不被 SPA `try_files` 误回落到 `index.html`）。
2. **新建 `src/components/common/LTurnstile.vue`**（纯 JS `<script setup>`，无 `v-html`）：
   - Props：`siteKey`（必填）、`action`（`'register' | 'login' | 'forgot_password' | 'resend_verification'`）、`themeMode`（`'auto' | 'light' | 'dark'`，默认 `'auto'`）、`disabled`（Boolean）。
   - Emits：`update:modelValue`（token 字符串）、`error`（加载或验证出错）。
   - 核心实现：
     - 模块级单例 Promise `loadTurnstileScript()` 动态插入 `<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit" async defer>`，超时/失败允许点击重试；**组件未挂载或 `siteKey` 为空时绝不加载外部脚本**。
     - 计算 `effectiveTheme = computed(() => props.themeMode === 'auto' ? resolvedTheme.value : props.themeMode)` 与 `effectiveLang = computed(() => locale.value === 'zh-CN' ? 'zh-cn' : 'en')`。
     - 渲染 `window.turnstile.render(containerRef.value, { sitekey, action, theme, language, size: 'flexible', callback, 'expired-callback', 'error-callback' })`。
     - `watch([() => props.siteKey, effectiveTheme, effectiveLang])` 自动清理旧 widget 并重绘，保证切换主题或语言时小组件立即同步风格。
     - 暴露 `defineExpose({ reset })` 供父表单在提交失败后刷新一次性 token；`onBeforeUnmount` 调用 `window.turnstile?.remove(widgetId)` 防止泄漏。
     - 样式：外包 1px 柔和容器 `.ly-turnstile-shell`（加载中显示精巧骨架占位，加载失败显示带重试按钮的温和错误条，手机 390px 下 `max-width: 100%; overflow: hidden;` 杜绝溢出）。
3. **编辑 `src/stores/auth.js`**：
   - `login(email, password, turnstileToken = '')`：仅当 `turnstileToken` 非空时向 `URLSearchParams` 追加 `turnstileToken`，100% 兼容旧调用。
4. **编辑 `src/views/AuthView.vue`**：
   - 扩展 `loadConfig()` 在 `login`、`register`、`forgot-password`、`verify-email` 模式下读取 `GET /api/v1/auth/config`（存储 `authConfig` 含 `registrationOpen` 和 `turnstile`；注意：在 `login` / `forgot-password` / `verify-email` 下若 `/auth/config` 临时网络失败，不阻塞普通登录展示，仅在 `register` 保持原有 `configError` 重试交互）。
   - 计算属性 `requiresTurnstile`：根据 `authConfig.turnstile.enabled` 与当前 `mode` 对应的 `actions[...]` 判断是否需要展示 `<LTurnstile />`。
   - 当 `requiresTurnstile` 为真时，在提交按钮上方渲染 `<LTurnstile ref="turnstileRef" v-model="turnstileToken" ... />`；提交时若未取得 token 直接提示 `CAPTCHA_REQUIRED`；提交失败后自动调用 `turnstileRef.value?.reset()` 并清空 `turnstileToken`。
   - `register`、`forgot-password`、`verify-email` 提交 JSON 时在有值时附带 `turnstileToken`。

---

### Stage 5：前端用户工作台「应用对接」模块与全站图标联动

**目标**：让用户在工作台优雅地创建、预览、复制和管理自己的 OIDC 应用，并在授权页/授权列表/管理后台实时展示自定义图标。

#### 精确文件清单与改法
1. **路由与导航更新**：
   - 编辑 `src/layouts/WorkspaceLayout.vue`：在 `accountLinks` 中增加 `{ key: 'apps', to: '/account/apps', icon: Connection }`（可将原有 `grants` 图标调整为 `Key` 或 `Finished` 以视觉区分「我的应用」与「已授权应用」）。
   - 编辑 `src/views/AccountView.vue`：
     - `sections` 数组增加 `'apps'`；
     - `section === 'apps'` 时拉取 `GET /api/v1/account/apps`（拿到 `items`、`count`、`maxAllowed`、`allowCreation`、`oidc`）；
     - 渲染 `<AccountApps ... />`。
   - 编辑 `src/components/account/AccountOverview.vue`：在「快捷操作」卡片中增加一条直达 `/account/apps` 的「应用对接」入口（仅在有权限或常规登录态展示）。
2. **新建 `src/components/account/AccountApps.vue`**：
   - 严格沿用曜石青瓷设计系统（`LPageHeader` + `LSectionCard` + `LStatusBadge` + `LEmptyState` + `confirmAction`）：
     - 页头右侧 `#actions`：展示配额胶囊（如 `2 / 20`）+「创建应用」主按钮（当用户未验证邮箱或管理员关闭了自助创建时禁用并显示清晰提示横幅）。
     - **应用卡片网格**（桌面 2 列、手机 1 列，`gap: 16px`）：
       - 卡片顶部：应用图标（有 `iconUrl` 显示 `<img>` 圆角 44px 图标且 `onerror` 自动回退首字母徽标）+ 应用名 + 状态 `LStatusBadge`（`正常` / `已停用` / `管理员已停用`）+ 客户端类型微标签。
       - 中部结构化对接信息区（全部使用 `.ly-mono` 等宽字体 + 一键复制小按钮）：
         - `Client ID`
         - `主页 URL`
         - `后端回调地址`（`backendCallbackUrl`）
         - `前端回调地址`（`frontendCallbackUrl`）
       - 底部操作栏：
         - 「对接详情 / 编辑配置」（打开弹窗）
         - 「重置密钥」（仅 `CONFIDENTIAL`，二次确认后弹出一次性密钥盒）
         - 「停用 / 启用」（若 `disabledByAdmin` 则禁用并提示原因）
         - 「删除应用」（危险二次确认）
     - **可折叠「OIDC 端点速查卡」**：展示当前平台的 Discovery URL、Authorization、Token、UserInfo、JWKS 端点及一键复制按钮，方便开发者直接填入客户端 SDK！
3. **新建 `src/components/account/AccountAppDialog.vue`**：
   - 两种流畅状态（同弹窗自然过渡，无需切页）：
     - **状态 A（创建 / 编辑表单）**：
       1. **应用图标（可选）**：精致的圆角预览区（64×64）+ 选择本地图片按钮（`accept="image/png,image/jpeg,image/webp"`，客户端预检 `<= 256 KB` 并实时 `URL.createObjectURL` 预览，支持移除已选/已上传图标；创建时先调 `POST /api/v1/account/apps`，若有选图标随即调 `POST /api/v1/account/apps/{id}/icon`，上传失败保留已创建应用并提示可稍后重试上传图标）。
       2. **应用名称**（必填，1–100 字符）。
       3. **应用 URL（主页地址）**（必填，如 `https://app.example.com` 或 `http://127.0.0.1:3001`）。
       4. **自动生成的回调地址预览与微调区**（用户输入 `homepageUrl` 时实时派生预览，若用户未手动改动则跟随 URL 联动更新；支持直接编辑自定义路径）：
          - **后端回调地址**：默认 `{normalizedUrl}/api/auth/linyan/callback`
          - **前端回调地址**：默认 `{normalizedUrl}/auth/callback`
       5. **高级选项（默认收起，保持极简首屏）**：客户端类型 `LSelect`（默认 `CONFIDENTIAL` 机密客户端，可切换 `PUBLIC`）与资料范围多选复选框（`openid` 锁定必选，`profile`/`email` 默认勾选）。
     - **状态 B（创建成功 / 重置密钥后的「应用凭据交付面板」）**：
       - 醒目展示完整可复制的 4 项核心对接凭据：
         1. `Client ID`（等宽 + 一键复制）
         2. `Client Secret`（曜石深色 `.ly-secret-box` + 琥珀色「仅本次显示，请妥善保存」警示 + 一键复制）
         3. `后端回调地址`（等宽 + 一键复制）
         4. `前端回调地址`（等宽 + 一键复制）
       - 附带一键复制 `.env` 格式环境变量片段（`LINYAN_ISSUER=...`、`LINYAN_CLIENT_ID=...`、`LINYAN_CLIENT_SECRET=...`、`LINYAN_BACKEND_CALLBACK=...`、`LINYAN_FRONTEND_CALLBACK=...`），极大提升开发者接入体验！
4. **全站图标与信息联动**：
   - 编辑 `src/views/ConsentView.vue`：当 `request.iconUrl` 非空时，在连接桥右侧胶囊中渲染真实应用图标 `<img>`（带加载失败回退首字母徽章）；在标题下方可轻巧展示 `request.homepageUrl` 域名增强防钓鱼信任感。
   - 编辑 `src/components/account/AccountGrants.vue`：当 `item.icon_updated_at` 存在时展示应用真实图标。
   - 编辑 `src/components/admin/AdminApplicationsPanel.vue`：有 `row.iconUrl` 时渲染应用图标；在应用名称下方或副标签处优雅展示归属者邮箱（若 `row.ownerEmail` 存在）及「管理员停用」标记（**严格不改变 `Register app` 按钮无障碍名，且不在本页背景新增 `combobox`**）。

---

### Stage 6：前端管理后台「系统配置」页面（`/admin/settings`）

**目标**：为管理员提供清晰、安全、所见即所得的注册策略、发信邮箱与 Cloudflare Turnstile 配置中心。

#### 精确文件清单与改法
1. **路由与导航更新**：
   - 编辑 `src/router/index.js`：将管理后台路由更新为 `/admin/:section(users|applications|audit|settings)`。
   - 编辑 `src/layouts/WorkspaceLayout.vue`：在 `adminLinks` 增加 `{ key: 'settings', to: '/admin/settings', icon: Setting }`。
   - 编辑 `src/views/AdminView.vue`：当 `section === 'settings'` 时跳过通用分页列表加载，改为渲染 `<AdminSettingsPanel />`（无分页条，页头展示 `t('admin.settings')` 与 `t('admin.settingsLead')`）。
2. **新建 `src/components/admin/AdminSettingsPanel.vue` 及三个清晰子卡片**：
   - 容器负责统一拉取 `GET /api/v1/admin/settings`（含首次骨架屏、加载失败重试按钮），分别传入以下三张 `LSectionCard`：
   - **`AdminRegistrationSettings.vue`（账号注册与工作台策略）**：
     - 开关 1：开放公开账号注册（`registrationOpen`）+ 实时状态说明。
     - 开关 2：允许已验证用户在工作台自助创建应用（`allowUserAppCreation`）。
     - 数字输入：每用户最大应用数量（`maxAppsPerUser`，范围 `1–100`）。
     - 琥珀确认条（`.ly-confirm-strip`）+ 保存按钮 + `<TaskNotice>`。
   - **`AdminMailSettings.vue`（注册与找回密码发信邮箱 SMTP）**：
     - 顶部模式指示：展示当前生效来源（`LStatusBadge`：`后台配置生效中` / `使用服务端环境变量`）。
     - 启用后台 SMTP 开关（`enabled`）。
     - 两列响应式表单网格（手机自动单列）：
       - SMTP 服务器主机（`host`）、端口（`port`）
       - 加密方式（使用 `<LSelect>`：`STARTTLS` / `SSL/TLS` / `不加密`）、启用 SMTP 认证开关（`auth`）
       - SMTP 用户名（`username`）、SMTP 密码/授权码（`password`，`type="password" show-password`，若 `hasPassword` 显示「已加密保存，留空保持不变」徽章与可选「清除已保存密码」复选框）
       - 默认发件人邮箱（`from`）、发件人显示名（`fromName`）
       - 可折叠「分场景发件人地址（可选）」：账号注册验证发件邮箱（`verifyFrom`）、找回密码发件邮箱（`resetFrom`），留空默认使用 `from`。
     - 琥珀确认条 + 保存按钮。
     - 卡片底部 `#footer`：**「发送测试邮件」内联测试栏**（输入目标测试邮箱 + 点击发送按钮，调用 `POST /api/v1/admin/settings/mail/test`，实时反馈成功/失败，方便保存前后即刻验证邮箱可用性）。
   - **`AdminTurnstileSettings.vue`（Cloudflare Turnstile 人机验证）**：
     - 启用 Cloudflare Turnstile 开关（`enabled`）+ 当前状态 `LStatusBadge`。
     - `Site Key` 输入框（等宽）与 `Secret Key` 密码框（若 `hasSecretKey` 显示「已加密保存，留空保持不变」提示，不回显明文）。
     - 保护场景复选框组（`protectRegister` 账号注册、`protectLogin` 账号登录、`protectForgotPassword` 找回密码、`protectResendVerification` 重发验证邮件）。
     - 小组件主题选择（`<LSelect>`：`跟随当前主题` / `浅色` / `深色`）。
     - 琥珀确认条 + 保存按钮 + `<TaskNotice>`。

---

### Stage 7：双语词条补齐、文档同步与全量自动化测试验收

1. **双语词条同步更新**：
   - 完整同步更新 `src/locales/zh-CN.js` 与 `src/locales/en-US.js`，确保所有新增词条、按钮、占位符、校验提示、第 3.4 节全部错误码与审计事件名 100% 中英文对称；**严禁改动任何既有 E2E 依赖的旧文案**。
2. **运行与接口文档同步更新**：
   - 更新 `docs/API.md`（补充 `/account/apps/**`、`/apps/{clientId}/icon`、`/admin/settings/**` 及 `/auth/config` 扩展字段）。
   - 更新 `docs/OIDC.md`（补充用户工作台自助对接流程与前后端回调地址说明）。
   - 更新 `docs/RUNBOOK.md`（补充 `ID_SETTINGS_KEY` 生产生成、备份与安全注意，以及后台动态 SMTP/Turnstile 配置运维说明）。
3. **新增后端自动化集成测试**（在 `server/src/test/java/com/linyan/id/` 新增测试类 `DeveloperAppsAndSettingsTest.java`）：
   - **用户应用对接**：
     - 未验证邮箱创建应用返回 `403 EMAIL_UNVERIFIED`；
     - 已验证用户创建应用成功自动生成 `ly_app_*`、`secret`、默认前/后端回调地址，且回调地址真实生效于 OIDC 授权码流程；
     - 跨源回调地址返回 `400 CALLBACK_ORIGIN_MISMATCH`；超出配额返回 `400 APP_QUOTA_EXCEEDED`；
     - 用户 B 无法读取/修改/重置/删除用户 A 的应用（越权防护返回 `404`）；
     - 管理员停用用户应用后，用户自行尝试启用返回 `403 APP_ADMIN_DISABLED`；
     - 图标上传：合法 PNG 成功落库且 `GET /api/v1/apps/{id}/icon` 返回 `image/png` + `nosniff` + `CSP`；上传伪装成 `.png` 的 SVG/文本返回 `400 ICON_INVALID`；超 `256 KB` 返回 `400 ICON_TOO_LARGE`。
   - **管理后台动态配置**：
     - 普通用户访问 `/api/v1/admin/settings/**` 全部返回 `403`；
     - 动态关闭 `registrationOpen` 后，注册立即返回 `403 REGISTRATION_CLOSED` 且 `/auth/config` 返回 `false`；重新开启立即恢复；
     - 保存 SMTP 密码与 Turnstile Secret Key 后，校验数据库 `system_setting.setting_value` 以 `enc:v1:` 开头（非明文），且 `GET /api/v1/admin/settings` 绝不包含明文密码/密钥；
     - 使用本地临时 `HttpServer` 覆写 `id.turnstile.verify-url`，实测开启 Turnstile 后：缺 token → `400 CAPTCHA_REQUIRED`；Mock 返回失败 → `400 CAPTCHA_FAILED`；Mock 返回成功 → 注册/登录/找回密码正常通过；Mock 不可达 → `503 CAPTCHA_UNAVAILABLE`。
4. **新增 Playwright E2E 测试**（新增 `tests/p1-apps-settings.spec.js` 或增量扩展，**不破坏既有 `tests/p0.spec.js`**）：
   - 覆盖 `/account/apps` 创建应用（含上传真实最小 PNG 图标）、自动生成并复制凭据与双回调、真实使用该应用触发 `/consent` 页面验证自定义图标显示、以及应用重置密钥/删除；
   - 覆盖 `/admin/settings` 切换注册开关、保存 SMTP 配置并触发测试邮件到本机开发收件箱 `127.0.0.1:8025` 验证真实收信、保存 Turnstile 配置验证刷新后密文不回显；
   - 覆盖新增路由 `/account/apps` 与 `/admin/settings` 在 `zh-CN`/`en-US` × `light`/`dark` × 手机 `390×844` / 平板 `768×1024` / 桌面 `1280×900` 下的 `h1`、`lang`、`dark`、零横向溢出与 `LSelect` 键盘可用性。

---

## 5. 最终验收检查清单（必跑命令）

实施 Agent 完成全部 7 个 Stage 后，必须依次通过以下全部检查：

```powershell
# 1. 前端静态检查（零错误、零 v-html、零 .ts 文件）与生产构建
npm run lint
npm run build

# 2. 后端全量编译与集成测试（需先运行 npm run dev:services）
./server/mvnw.ps1 -q verify

# 3. 独立测试库全量 Playwright E2E 回归（既有 P0 13 组 + 新增 P1 用例全部通过）
npm run e2e:services
npm run test:e2e
```

并逐项人工核查实机截图：
- `/account/apps`（浅色 & 深色、桌面 & 手机 390px、新建弹窗与凭据交付面板）；
- `/consent`（带自定义上传应用图标的授权确认卡片）；
- `/admin/settings`（浅色 & 深色、桌面 & 手机 390px、SMTP 测试发信与 `LSelect` 浮层主题）；
- 浏览器标签页与 `GET /favicon.svg`（返回 `200 image/svg+xml` 且清晰呈现曜石青瓷几何 `L` 网站图标）。

## 6. 执行结果（2026-12-11）

Stage 1–7 已实施完成。摘要见 [app-integration-and-settings-plan.md](../app-integration-and-settings-plan.md)，接口、OIDC 接入与运维说明已同步至 API.md、OIDC.md、RUNBOOK.md。

| 阶段 | 已交付 |
| --- | --- |
| 1 | V4 元数据/动态配置表；双回调字段容量扩展；AES-256-GCM 配置加密；本地持久密钥与生产启动校验 |
| 2 | 动态注册/自助创建/配额策略；SMTP 草稿测试、留空保留与清除语义；分场景 Turnstile 验证与后台设置 API |
| 3 | 用户应用 CRUD、归属隔离、管理员停用锁、并发配额保护、图标安全接口；授权页/已授权应用联动 |
| 4 | 几何 L favicon；按需单例验证码脚本及公共组件；认证页和账户重发入口接入 |
| 5 | 应用对接卡片、新建/编辑、双回调预览、一次性凭据、复制 .env、重置/停用/删除、OIDC 端点摘要 |
| 6 | 后台注册策略、SMTP、Turnstile 三张配置卡片、确认保存、测试发信和脱敏刷新 |
| 7 | 363 个中英文词条 key 对齐；文档更新；后端 20 项与 E2E 29 项回归通过 |

### 校验：前端

`npm run lint`、`npm run build` 均通过；无 TS/TSX、v-html、原生 select/option。构建保留既有 Element Plus chunk 超过 500 KB 提示。

### 校验：后端

`./server/mvnw.ps1 -q verify` 通过：既有 IdentityIntegrationTest 11 项 + DeveloperAppsAndSettingsTest 9 项，零失败、零跳过。覆盖归属/邮箱/配额/管理员锁、PNG/WebP 与非法图标、密文/脱敏/保留/清除、动态注册，以及模拟 siteverify 的失败/成功/错误 action/服务不可用。

### 校验：浏览器

在独立 `linyan_e2e` 数据库和 `http://127.0.0.1:5176` 执行 `npm run test:e2e`：既有 P0 23 项 + 新增 P1 6 项，29/29 通过。新增测试包括两条真实 OIDC 回调、上传图标、复制和重置凭据、SMTP 真实本地收信、敏感配置不回显、验证码组件生命周期，以及两语言 × 两主题 × 三屏宽的新页面矩阵。

截图保存在被忽略的 `.local/p1-screenshots/`；已核查桌面与手机、应用卡片、新建/凭据弹窗、带图标同意页、后台配置。WebP 使用魔数、RIFF 分块与尺寸校验；PNG/JPEG 在解码前校验尺寸，再通过 ImageIO 解码。未引入新依赖。

### 校验：本地服务

开发前端继续运行于 `http://127.0.0.1:5174`，后端 8080 已更新并完成 V4 迁移。原有 8 个用户、2 个客户端保留；管理员登录、健康探针、应用列表、系统配置、OIDC discovery 与 favicon 均通过实际请求核查。开发环境 Turnstile 默认关闭，SMTP 使用本地环境通道。

正式 Cloudflare 站点与外部 SMTP 凭据尚未提供；本次验证码外部调用使用受控模拟服务，SMTP 使用本地真实收件箱。生产配置密钥的备份与轮换操作说明见 RUNBOOK。
