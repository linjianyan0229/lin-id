# 林言 ID 游戏平台生态扩展计划书（Game Hub & 静默自动注册接入）

> **执行说明（给实施 Agent）**：本计划书基于林言 ID 当前已完成的代码库（`v0.2.2`：Java 17 + Spring Boot 3.5.16 + Spring Authorization Server + Spring JDBC + Flyway `V1–V6` + PostgreSQL 17；前端 Vue 3 + Vite 7 + Element Plus + 纯 JavaScript + 曜石青瓷设计系统），将平台增量扩展为**可承载第三方浏览器游戏的开放生态平台**，实现以下核心闭环：
> 1. **后台接入、双向互认与接入文档中心（`/admin/games`、`/admin/games/docs`）**：游戏方提供游戏 URL 与接入 Key（`providerKey`），管理员在后台录入并生成平台侧 `platformGameId` 与一次性 `platformSecret`；后台内置可按游戏动态预填参数的**接入文档页面**（支持一键复制端点、多语言验签代码、`frame-ancestors` 配置与导出 Markdown 交付给游戏方）；平台校验游戏方 URL/内嵌头与签名握手，游戏方调用平台认证接口完成双向互认后方可上架。
> 2. **点击即玩、自动注册（`/games`、`/games/:slug`）**：用户在游戏中心点击「开始游戏」，平台自动为 `(user_id, game_id)` 分配隔离的 `playerOpenId`，通过 **服务端签名推送（Mode A，推荐）** 或 **一次性短效票据换取（Mode B）** 自动完成游戏侧账号注册与登录态创建，玩家**无需在游戏界面再次注册或登录**。
> 3. **纯净浏览器游戏窗口（`/play/:slug`）**：全屏 `100vw × 100dvh` 独立布局（零顶栏、零侧栏、零公告条、零页脚），仅在屏幕边缘悬浮**唯一一枚可拖拽气泡按钮**，专供玩家退出游戏返回平台并记录游玩时长。
>
> **强制红线**：
> - 严禁修改已执行的 Flyway `V1–V6` 迁移，新表与索引必须写入 `V7__game_platform.sql`；
> - 严禁破坏既有 `/` → `/account` 重定向、既有 P0/P1/P2/P3 后端测试与 Playwright E2E 回归；
> - 前端必须保持 **纯 JavaScript（`.js` / `.vue` / `.css`）**，严禁 `.ts` / `.tsx`、严禁 `v-html`、严禁原生 `<select>` / `<option>`；
> - 必须遵守 `PROJECT_RULES.md`：`zh-CN` / `en-US` 双语完整对称、浅色 / 深色 / 跟随系统三主题适配、`390×844` / `768×1024` / `1280×900` 零整页横向溢出、尊重 `prefers-reduced-motion: reduce`；
> - **安全底线**：游戏方接入 Key 必须经 `SettingCrypto`（AES-256-GCM）加密存储且只写不回显；平台 Secret 必须 BCrypt 哈希存储且仅创建/轮换时展示一次；所有平台主动发往游戏方的 HTTP 请求必须经过 SSRF 防护校验并禁止重定向；第三方 `iframe` 严禁授予 `allow-top-navigation`；机器间认证接口须禁用浏览器 Session/CSRF 并做限流与恒定时间校验。

---

## 1. 总体架构与双向互认流程图

### 1.1 系统分层架构

```mermaid
flowchart TB
    subgraph FE["Vue 3 前端（纯 JS · 曜石青瓷设计系统）"]
        Lobby["/games → GameHubView.vue（游戏中心 · 精选 / 分类 / 最近游玩）"]
        Detail["/games/:slug → GameDetailView.vue（详情 · 绑定状态 · 隐私说明 · 开始游戏）"]
        Player["/play/:slug → GamePlayerView.vue + GamePlayerLayout.vue（全屏 iframe）"]
        Bubble["games/GameExitBubble.vue（唯一可拖拽退出气泡）"]
        AdminGames["/admin/games → AdminGamesPanel.vue + Dialog + Credentials + Verify"]
        AdminGameDocs["/admin/games/docs → AdminGameDocsView.vue（动态预填接入文档 · 一键复制/导出）"]
    end

    subgraph BE["Spring Boot 游戏平台模块（com.linyan.id.games）"]
        UrlGuard["SafeExternalUrlValidator（HTTPS / 禁内网 / 禁重定向）"]
        GameSvc["GameService（CRUD / 加密 Key / 平台 Secret / 上下架门禁）"]
        MediaSvc["GameMediaService（复用 SafeImageValidator：Icon / Cover）"]
        ProviderClient["GameProviderClient（HMAC-SHA256 / Bearer 握手与预注册）"]
        LaunchSvc["GameLaunchService（playerOpenId / 一次性票据 / 时长日志）"]
        PubCtrl["GameController（/api/v1/games/**）"]
        M2MCtrl["GameProviderController（/games/provider/verify & /games/tickets/exchange）"]
        AdminCtrl["AdminGameController（/api/v1/admin/games/**）"]
    end

    subgraph DB["PostgreSQL 17（Flyway V7）"]
        GameTbl["game（元数据 / 加密 Key / 哈希 Secret / 互认与内嵌状态）"]
        MediaTbl["game_media（ICON / COVER 二进制）"]
        AccountTbl["player_game_account（user_id × game_id → player_open_id）"]
        TicketTbl["game_launch_ticket（SHA-256 哈希 · 60s · 单次原子核销）"]
        LogTbl["game_launch_log（启动 / 结束 / 时长 / 退出原因）"]
    end

    subgraph GP["第三方游戏方服务"]
        GameAPI["游戏方后端（验证签名/Key · 幂等自动注册 · 调平台认证）"]
        GameWeb["游戏方 Web 前端（允许 frame-ancestors · 全屏运行）"]
    end

    Lobby --> PubCtrl
    Detail --> PubCtrl
    Player --> LaunchSvc
    Player --> Bubble
    Player --> GameWeb
    AdminGames --> AdminCtrl --> GameSvc --> UrlGuard
    AdminCtrl --> MediaSvc --> MediaTbl
    GameSvc --> GameTbl
    GameSvc --> ProviderClient --> UrlGuard
    ProviderClient --> GameAPI
    LaunchSvc --> AccountTbl
    LaunchSvc --> TicketTbl
    LaunchSvc --> LogTbl
    LaunchSvc --> ProviderClient
    GameAPI --> M2MCtrl
    M2MCtrl --> GameSvc
    M2MCtrl --> TicketTbl
```

### 1.2 接入、双向互认与「点击即玩自动注册」时序图

```mermaid
sequenceDiagram
    actor Admin as 平台管理员
    actor Player as 玩家
    participant P as 林言 ID 平台
    participant G as 游戏方服务

    Note over Admin,G: 阶段 A：后台接入与双向互认
    G-->>Admin: 提供 launchUrl、authEndpointUrl（可选）、接入 Key (providerKey)
    Admin->>P: /admin/games 新增游戏（AES-GCM 加密存 providerKey）
    P-->>Admin: 一次性签发 platformGameId + platformSecret
    Admin-->>G: 线下/控制台交付 platformGameId + platformSecret
    G->>P: POST /api/v1/games/provider/verify（游戏方认证平台凭证）
    P-->>G: 200 OK（记录 provider_verified_at）
    Admin->>P: 点击「检测接入」POST /api/v1/admin/games/{id}/verify
    P->>G: 探测 launchUrl 响应头(frameStatus) + 签名发送 HANDSHAKE
    G-->>P: 200 { "ok": true }
    P-->>Admin: handshakeStatus = READY，允许上架为 ACTIVE

    Note over Player,G: 阶段 B：一键启动、自动注册、纯净退出
    Player->>P: /games 点击「开始游戏」
    P->>P: 生成/复用 playerOpenId + 写入 60s 一次性票据
    alt Mode A（已配置 authEndpointUrl，推荐）
        P->>G: HMAC 签名 POST PLAYER_LAUNCH（openId / nickname / avatar / isNewPlayer）
        G->>G: 按 openId 幂等自动注册账号并创建短效游戏会话
        G-->>P: { "ok": true, "playerId": "...", "launchUrl": "同源启动地址" }
    else Mode B（未配置 authEndpointUrl，票据拉取模式）
        P-->>Player: 返回 launchUrl?ly_ticket=gt_xxx&ly_game=ly_game_xxx
        Player->>G: 浏览器打开 /play/:slug 内嵌 iframe
        G->>P: POST /api/v1/games/tickets/exchange（platformGameId + Secret + ticket）
        P-->>G: 原子核销票据，返回玩家资料（openId / nickname / avatar / isNewPlayer）
        G->>G: 按 openId 幂等自动注册账号并进入游戏
    end
    Player->>Player: 全屏浏览器窗口游玩（仅显示可拖拽「退出」气泡按钮）
    Player->>P: 点击气泡 → 确认退出 → 结束会话记录时长 → 返回 /games
```

---

## 2. 数据库增量迁移设计（Flyway `V7`）

**文件路径**：新建 `server/src/main/resources/db/migration/V7__game_platform.sql`。

```sql
-- V7: 游戏平台生态（游戏接入、媒体资源、玩家账号绑定、一次性启动票据与游玩日志）
create table game (
  id varchar(36) primary key,
  slug varchar(64) not null unique,
  name_zh varchar(120) not null,
  name_en varchar(120) not null,
  summary_zh varchar(400) not null default '',
  summary_en varchar(400) not null default '',
  category varchar(32) not null default 'OTHER'
    check (category in ('RPG', 'SLG', 'ACTION', 'CASUAL', 'CARD', 'SANDBOX', 'OTHER')),
  status varchar(20) not null default 'DRAFT'
    check (status in ('DRAFT', 'PENDING_VERIFY', 'ACTIVE', 'MAINTENANCE', 'DISABLED')),
  featured boolean not null default false,
  sort_order int not null default 100,
  launch_url varchar(512) not null,
  auth_endpoint_url varchar(512),
  auth_mode varchar(20) not null default 'HMAC_SHA256'
    check (auth_mode in ('HMAC_SHA256', 'BEARER_KEY')),
  provider_key_enc text not null,
  platform_game_id varchar(64) not null unique,
  platform_secret_hash varchar(200) not null,
  oidc_client_id varchar(100),
  share_email boolean not null default false,
  require_verified_email boolean not null default true,
  ticket_param varchar(32) not null default 'ly_ticket',
  confirm_exit boolean not null default true,
  allow_modals boolean not null default false,
  frame_status varchar(20) not null default 'UNKNOWN'
    check (frame_status in ('UNKNOWN', 'ALLOWED', 'BLOCKED')),
  handshake_status varchar(20) not null default 'UNVERIFIED'
    check (handshake_status in ('UNVERIFIED', 'READY', 'FAILED')),
  last_check_error varchar(80),
  verified_at timestamptz,
  provider_verified_at timestamptz,
  created_by varchar(36) references id_user(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index idx_game_catalog
  on game(status, featured desc, sort_order asc, updated_at desc);

-- 二进制媒体独立建表，避免列表查询扫描 bytea
create table game_media (
  game_id varchar(36) not null references game(id) on delete cascade,
  kind varchar(16) not null check (kind in ('ICON', 'COVER')),
  media_bytes bytea not null,
  content_type varchar(40) not null,
  updated_at timestamptz not null default now(),
  primary key (game_id, kind)
);

-- 玩家在每款游戏内的隔离身份映射（防跨游戏画像关联）
create table player_game_account (
  user_id varchar(36) not null references id_user(id) on delete cascade,
  game_id varchar(36) not null references game(id) on delete cascade,
  player_open_id varchar(64) not null unique,
  provider_player_id varchar(128),
  status varchar(20) not null default 'PENDING'
    check (status in ('PENDING', 'BOUND', 'FAILED')),
  launch_count int not null default 0,
  total_play_seconds bigint not null default 0,
  provisioned_at timestamptz,
  last_launched_at timestamptz,
  created_at timestamptz not null default now(),
  primary key (user_id, game_id)
);

create index idx_player_game_recent
  on player_game_account(user_id, last_launched_at desc);

-- 60 秒一次性启动票据（仅存 SHA-256 哈希，原子 UPDATE 核销防重放）
create table game_launch_ticket (
  ticket_hash varchar(64) primary key,
  launch_id varchar(36) not null,
  game_id varchar(36) not null references game(id) on delete cascade,
  user_id varchar(36) not null references id_user(id) on delete cascade,
  player_open_id varchar(64) not null,
  is_new_player boolean not null,
  expires_at timestamptz not null,
  used_at timestamptz,
  created_at timestamptz not null default now()
);

create index idx_game_ticket_expires
  on game_launch_ticket(expires_at);

create table game_launch_log (
  launch_id varchar(36) primary key,
  game_id varchar(36) not null references game(id) on delete cascade,
  user_id varchar(36) not null references id_user(id) on delete cascade,
  started_at timestamptz not null default now(),
  ended_at timestamptz,
  duration_seconds int not null default 0,
  exit_reason varchar(24)
    check (exit_reason is null or exit_reason in ('USER_EXIT', 'IFRAME_ERROR', 'WINDOW_CLOSED', 'ADMIN_DISABLED'))
);

create index idx_game_launch_user_time
  on game_launch_log(user_id, started_at desc);

create index idx_game_launch_game_time
  on game_launch_log(game_id, started_at desc);
```

> **滚动清理**：在 [`ExpiredRecords.java`](../server/src/main/java/com/linyan/id/notification/ExpiredRecords.java) 中追加：
> ```java
> db.update("delete from game_launch_ticket where expires_at < now() - interval '1 day'");
> db.update("delete from game_launch_log where started_at < now() - interval '365 days'");
> ```

---

## 3. REST API 与游戏方接入协议契约（全部位于 `/api/v1`）

### 3.1 玩家与公开游戏接口（浏览器 Session + CSRF）

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/games` | 公开 | Query `category`（可选）、`q`（可选，<= 120 字符）、`page=1&size=24`；仅返回 `status in ('ACTIVE', 'MAINTENANCE')` 的游戏（若已登录，同步附带当前用户的 `binding` 游玩摘要与 `recent` 最近游玩列表） | `200 { items, total, page, size, recent }` |
| `GET` | `/games/{slug}` | 公开 | 返回单个已上架/维护中游戏详情（含 `shareEmail`、`confirmExit`、`frameStatus`、`requireVerifiedEmail` 及已登录玩家的 `binding` 状态）；**绝不返回 `providerKey`、`authEndpointUrl`、`platformSecretHash`** | `200 GameDetail` |
| `GET` | `/games/{slug}/media/{kind}` | 公开 | `kind=icon\|cover`；附 `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'`、`Cache-Control: public, max-age=86400` | `200 image/*` 或 `404` |
| `POST` | `/games/{slug}/launch` | 已登录活跃用户 | 校验游戏为 `ACTIVE`（`MAINTENANCE` 返回 `409 GAME_MAINTENANCE`），按 `requireVerifiedEmail` 校验邮箱已验证，限流 `30次/分钟/用户`；创建/复用 `player_open_id`、写 `game_launch_log`、按 Mode A/B 生成启动地址 | `200 LaunchResponse` |
| `POST` | `/games/{slug}/sessions/{launchId}/end` | 已登录活跃用户 | JSON `{ reason?: 'USER_EXIT' \| 'IFRAME_ERROR' \| 'WINDOW_CLOSED' }`；幂等结算 `ended_at` 与 `duration_seconds`（封顶 24 小时防异常值）并累加 `player_game_account.total_play_seconds` | `204` |

**`LaunchResponse` 响应结构**：
```json
{
  "launchId": "uuid",
  "slug": "star-realm",
  "nameZh": "星界纪元",
  "nameEn": "Star Realm",
  "embedUrl": "https://game.example.com/play?code=...",
  "protocol": "S2S_PUSH",
  "frameStatus": "ALLOWED",
  "confirmExit": true,
  "allowModals": false,
  "isNewPlayer": true,
  "playerOpenId": "pg_9xK2...",
  "expiresInSeconds": 60
}
```
> 若游戏 `frameStatus === 'BLOCKED'`，前端 `/play/:slug` 不盲目挂载空白 iframe，而是呈现明确且美观的提示卡（说明游戏服务器暂不允许内嵌展示）+ 返回游戏中心按钮。

### 3.2 机器间认证接口（供游戏方后端调用 · **免 Session / 免 CSRF**）

> **认证方式**（任选其一，恒定时间比对 `PasswordEncoder.matches`）：
> - `Authorization: Basic base64(platformGameId:platformSecret)`，或
> - 请求头 `X-Linyan-Game-Id: <platformGameId>` + `X-Linyan-Platform-Secret: <platformSecret>`
>
> **限流**：按 `gameId` + 客户端 IP 双维度限流（`provider/verify` 30 次/分钟；`tickets/exchange` 300 次/分钟）。

| 方法 | 路径（省略 `/api/v1`） | 输入 JSON | 行为与成功响应 |
| --- | --- | --- | --- |
| `POST` | `/games/provider/verify` | `{ "version"?: "1.0" }`（可为空对象） | 校验凭证有效且游戏未被 `DISABLED` → 更新 `provider_verified_at = now()` → 返回 `200 { "ok": true, "platformGameId", "slug", "status", "handshakeStatus", "frameStatus", "verifiedAt", "providerVerifiedAt" }` |
| `POST` | `/games/tickets/exchange` | `{ "ticket": "gt_..." }` | 原子核销 60s 内未使用票据（`UPDATE ... WHERE ticket_hash=? AND used_at IS NULL AND expires_at>now() AND game_id=?`）；标记 `player_game_account.status='BOUND'` 与 `provisioned_at` → 返回 `200 PlayerProfile`（`openId`, `nickname`, `avatar`, `locale`, `isNewPlayer`, 可选 `email`, `emailVerified`） |
| `POST` | `/games/players/ack` | `{ "openId": "pg_...", "providerPlayerId": "..." }` | 可选回执：Mode B 下游戏方自动注册完成后回传游戏内 UID，绑定到 `player_game_account.provider_player_id` |

### 3.3 平台 → 游戏方出站请求协议（Mode A 签名规范）

平台后端发往 `authEndpointUrl` 的请求体均为 UTF-8 JSON，附加以下请求头：
- `Content-Type: application/json`
- `X-Linyan-Game-Id: ly_game_...`
- `X-Linyan-Timestamp: <unix_seconds>`（建议游戏方拒绝偏差超过 ±300 秒的请求）
- `X-Linyan-Nonce: <uuid>`（建议游戏方做 5 分钟去重防重放）
- 若 `authMode == 'HMAC_SHA256'`（默认推荐）：
  `X-Linyan-Signature: v1=<hex(HMAC_SHA256(providerKey, timestamp + "." + nonce + "." + rawBody))>`（**不在线路上传输明文 `providerKey`**）
- 若 `authMode == 'BEARER_KEY'`（极简兼容模式）：
  `Authorization: Bearer <providerKey>`

1. **接入握手事件（`HANDSHAKE`）** — 管理员点击「检测接入」时触发：
   ```json
   { "event": "HANDSHAKE", "gameId": "ly_game_...", "slug": "star-realm", "timestamp": 1798160000 }
   ```
   期望响应：`HTTP 200` 且 JSON `{ "ok": true }`。
2. **玩家启动并自动注册事件（`PLAYER_LAUNCH`）** — 玩家点击「开始游戏」时触发：
   ```json
   {
     "event": "PLAYER_LAUNCH",
     "gameId": "ly_game_...",
     "slug": "star-realm",
     "launchId": "uuid",
     "openId": "pg_...",
     "nickname": "林言玩家",
     "avatar": "https://id.example.com/api/v1/avatar/xxx?v=123",
     "locale": "zh-CN",
     "isNewPlayer": true,
     "email": "仅 shareEmail=true 时包含",
     "emailVerified": true,
     "timestamp": 1798160000
   }
   ```
   期望响应：`HTTP 200` 且 JSON：
   ```json
   { "ok": true, "playerId": "game_uid_1001", "launchUrl": "https://game.example.com/play?code=one_time_code" }
   ```
   或仅返回 `{ "ok": true, "playerId": "game_uid_1001", "sessionToken": "<短效一次性入口码>" }`（此时平台自动在 `game.launch_url` 上安全拼接 `#<ticketParam>=<sessionToken>` 避免写入 Access Log 与 Referer！）。
   - **同源校验红线**：若游戏方返回了 `launchUrl`，平台后端**必须严格校验其 `scheme + host + port` 与后台配置的 `game.launch_url` 完全一致**，否则拒绝并返回 `502 GAME_LAUNCH_INVALID_URL`！
   - **幂等要求**：游戏方必须以 `openId` 为唯一键执行「存在即登录、不存在即自动创建账号」，禁止因重试创建重复角色。

### 3.4 管理后台游戏接口（`ROLE_ADMIN` + Session + CSRF）

| 方法 | 路径（省略 `/api/v1`） | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- |
| `GET` | `/admin/games/docs-meta` | 返回接入文档所需的实时平台元数据：`{ issuer, origin, verifyEndpoint, exchangeEndpoint, ackEndpoint, ticketTtlSeconds, games }`（`games` 仅含脱敏参数 `id/slug/nameZh/nameEn/platformGameId/authMode/ticketParam/launchUrl/shareEmail`，**严禁包含 `providerKey` 或 `platformSecret`**） | `200 GameDocsMeta` |
| `GET` | `/admin/games` | Query `page=1&size=20&status=ALL\|DRAFT\|PENDING_VERIFY\|ACTIVE\|MAINTENANCE\|DISABLED&q=` | `200 { items, total, page, size }` |
| `GET` | `/admin/games/{id}` | 获取后台完整配置（`providerKey` 脱敏为 `hasProviderKey` + `providerKeyMask` 末 4 位） | `200 AdminGameDetail` |
| `POST` | `/admin/games` | 创建游戏（需 `confirmed: true`），生成 `platformGameId` 与一次性 `platformSecret`，加密写入 `providerKey`，初始状态为 `PENDING_VERIFY`（或 `DRAFT`） | `201 { game, platformSecret }` |
| `PUT` | `/admin/games/{id}` | 编辑游戏（需 `confirmed: true`）；`providerKey` 留空保持原密钥不变；修改 `launchUrl` / `authEndpointUrl` / `authMode` / `providerKey` 时自动将 `handshake_status` 重置为 `UNVERIFIED`（已上架游戏需降为 `PENDING_VERIFY` 或提示重验） | `200 AdminGameDetail` |
| `POST` | `/admin/games/{id}/secret` | `{ confirmed: true }` 轮换 `platformSecret` 并清空 `provider_verified_at` | `200 { platformSecret }` |
| `POST` | `/admin/games/{id}/verify` | 实时检测：`launchUrl` 可达性与 `X-Frame-Options` / `CSP frame-ancestors` + （如已配置 `authEndpointUrl`）签名发送 `HANDSHAKE`；更新 `frame_status`、`handshake_status`、`verified_at`、`last_check_error` | `200 VerifyResult` |
| `PATCH` | `/admin/games/{id}/status` | `{ status: 'ACTIVE' \| 'MAINTENANCE' \| 'DISABLED' \| 'DRAFT', confirmed: true }`；**上架门禁**：切为 `ACTIVE` 时，Mode A 必须 `handshake_status == 'READY'`，Mode B 必须 `frame_status != 'BLOCKED'` 且 `provider_verified_at != null`（否则返回 `409 GAME_NOT_VERIFIED`） | `200 AdminGameDetail` |
| `POST` | `/admin/games/{id}/media/{kind}` | `multipart/form-data` 字段 `file`；`icon` 限 `256 KB`（`16..1024px`），`cover` 限 `2 MB`（`320..2560px`），均复用 `SafeImageValidator` | `200 AdminGameDetail` |
| `DELETE` | `/admin/games/{id}/media/{kind}?confirmed=true` | 移除游戏图标或封面 | `204` |
| `DELETE` | `/admin/games/{id}?confirmed=true` | 仅允许删除非 `ACTIVE` 游戏（或先下架） | `204` |

### 3.5 新增稳定错误码与审计事件

- **新增错误码**：
  - `GAME_SLUG_IN_USE`（`409`）：游戏标识（slug）已被占用
  - `GAME_URL_INVALID`（`400`）：游戏 URL 不合法（生产环境必须 HTTPS，且禁止包含账号密码、本地/私网地址）
  - `GAME_NOT_VERIFIED`（`409`）：游戏尚未完成接入检测或双向认证，暂不可上架
  - `GAME_MAINTENANCE`（`409`）：游戏正在维护中
  - `GAME_FRAME_BLOCKED`（`409`）：游戏站点禁止在浏览器窗口内嵌展示
  - `GAME_HANDSHAKE_FAILED`（`502`）：与游戏方认证接口握手失败
  - `GAME_LAUNCH_INVALID_URL`（`502`）：游戏方返回了非同源启动地址，已拦截
  - `GAME_PROVIDER_UNAUTHORIZED`（`401`）：游戏方认证凭证无效
  - `GAME_TICKET_INVALID`（`400`）：启动票据无效、已过期或已使用
  - `GAME_COVER_TOO_LARGE`（`400`）：游戏封面大小不能超过 2 MB
  - `GAME_ICON_TOO_LARGE`（`400`）：游戏图标大小不能超过 256 KB
  - `GAME_MEDIA_INVALID`（`400`）：仅支持有效的 PNG、JPEG 或 WebP 图片
- **新增审计事件**：
  - `GAME_CREATED`、`GAME_UPDATED`、`GAME_SECRET_RESET`、`GAME_VERIFIED`、`GAME_STATUS`、`GAME_MEDIA_UPDATED`、`GAME_DELETED`、`GAME_PROVIDER_VERIFIED`、`GAME_LAUNCHED`、`GAME_TICKET_EXCHANGED`

---

## 4. 分阶段详细实施路线图（Agent 执行手册）

### Stage 1：数据库迁移（`V7`）、安全基建与配置项

**目标**：建好 5 张表与索引，完成出站 SSRF 防护、CSP/CSRF 豁免、超大上传错误码分流与清理任务。

#### 精确文件清单与改法
1. **新建 `server/src/main/resources/db/migration/V7__game_platform.sql`**：按第 2 节完整建表与建索引。
2. **新建 `server/src/main/java/com/linyan/id/games/SafeExternalUrlValidator.java`**：
   - `URI validateUrl(String raw, boolean allowFragment)`：校验长度 `<= 512`、禁 userInfo、仅允许 `https`（`id.games.allow-local-targets=true` 时允许 `http://127.0.0.1` / `http://localhost`）；
   - `URI assertSafeOutbound(URI uri)`：通过 `InetAddress.getAllByName(host)` 解析并检查，当 `id.games.allow-local-targets=false`（生产默认）时拒绝 loopback、anyLocal、siteLocal（`10/8`、`172.16/12`、`192.168/16`）、linkLocal（`169.254/16`）、multicast 及 IPv6 ULA（`fc00::/7`）；
   - `boolean sameOrigin(URI a, URI b)`：严格比对 scheme（忽略大小写）、host（忽略大小写）与有效端口（http=80, https=443）。
3. **更新 `server/src/main/resources/application.yml`**：
   - 在 `id:` 下新增：
     ```yaml
     games:
       allow-local-targets: ${ID_GAMES_ALLOW_LOCAL:false}
       ticket-ttl-seconds: ${ID_GAMES_TICKET_TTL:60}
     ```
   - 并在 `server/src/main/resources/application-dev.yml` 或启动提示中说明本地联调/E2E 可设 `ID_GAMES_ALLOW_LOCAL=true`（`ProductionChecks.java` 在 `prod` profile 下强制校验 `allowLocalTargets == false`，严防生产误开！）。
4. **更新 [`server/src/main/java/com/linyan/id/common/ApiErrors.java`](../server/src/main/java/com/linyan/id/common/ApiErrors.java)**：
   - 在 `uploadTooLarge` 中按 URI 分流：`/account/avatar` → `AVATAR_TOO_LARGE`；`/admin/games/` 且含 `/media/cover` → `GAME_COVER_TOO_LARGE`；`/admin/games/` 且含 `/media/icon` → `GAME_ICON_TOO_LARGE`；其余保持 `ICON_TOO_LARGE`。
5. **更新 [`server/src/main/java/com/linyan/id/authentication/SecurityConfig.java`](../server/src/main/java/com/linyan/id/authentication/SecurityConfig.java)**：
   - 在 `platform(...)` 的 `csrf(...)` 中精确追加：
     `.ignoringRequestMatchers("/api/v1/games/provider/**", "/api/v1/games/tickets/exchange", "/api/v1/games/players/ack")`
     （**注意**：严禁扩大到 `/api/v1/games/**`，玩家启动与结束接口仍必须保持 CSRF 保护！）；
   - 在 `authorizeHttpRequests(...)` 中明确要求：
     `/api/v1/games/*/launch` 与 `/api/v1/games/*/sessions/*/end` 必须 `.authenticated()`。
6. **更新 [`server/src/main/java/com/linyan/id/notification/ExpiredRecords.java`](../server/src/main/java/com/linyan/id/notification/ExpiredRecords.java)**：新增过期启动票据（1 天）与游玩日志（365 天）清理语句。
7. **更新 [`infra/nginx.conf`](../infra/nginx.conf)**：新增 `/api/v1/games/.*/media/` 公开缓存反代段（参照 `/api/v1/avatar/`），并补充注释提醒反向代理可按需配置 `Content-Security-Policy: frame-ancestors 'none'` 保护认证平台本身免遭点击劫持。

---

### Stage 2：游戏接入、媒体资源、出站握手与启动票据后端服务

**目标**：落地完整的游戏 CRUD、加密密钥、双向互认探针、自动注册启动与票据原子核销服务。

#### 精确文件清单与改法（均位于 `server/src/main/java/com/linyan/id/games/`）
1. **`GameMediaService.java`**：复用 [`SafeImageValidator.java`](../server/src/main/java/com/linyan/id/common/SafeImageValidator.java)，校验并存取 `ICON`（`<= 256 KB`, `16..1024px`）与 `COVER`（`<= 2 MB`, `320..2560px`），删除与读取方法均返回对应 `contentType` 与 `updatedAt`。
2. **`GameProviderClient.java`**：
   - 使用 JDK 17 内置 `java.net.http.HttpClient`（配置 `Redirect.NEVER`、`connectTimeout = Duration.ofSeconds(3)`，单次请求超时 `5s`，限制读取响应体 `<= 64 KB`）；
   - **内嵌头探测 `probeFramePolicy(URI launchUrl)`**：先经 `SafeExternalUrlValidator.assertSafeOutbound` 校验，发送 `HEAD`（若返回 `405` 降级 `GET`）检查响应头：
     - 若含 `X-Frame-Options: DENY` 或 `SAMEORIGIN`（且不同源）→ `BLOCKED`；
     - 解析 `Content-Security-Policy` 中的 `frame-ancestors` 指令，若为 `'none'` 或不包含本平台 `id.origin`（且非 `*`）→ `BLOCKED`；
     - 响应 2xx/3xx 且未阻止 → `ALLOWED`；网络不可达/超时 → `UNKNOWN`（记录脱敏错误码）。
   - **签名发送 `postSigned(GameRecord game, String rawKey, Map<String, Object> payload)`**：
     - 根据 `authMode` 附加 `HMAC_SHA256` 签名头（`X-Linyan-Game-Id`、`X-Linyan-Timestamp`、`X-Linyan-Nonce`、`X-Linyan-Signature: v1=...`）或 `Authorization: Bearer <rawKey>`；
     - 返回解析后的 JSON Map，严禁记录原始 Key 或响应中的 `sessionToken` 到日志。
3. **`GameService.java`**：
   - 依赖：`JdbcTemplate`、`SettingCrypto`、`PasswordEncoder`、`GameProviderClient`、`SafeExternalUrlValidator`、`AuditService`、`@Value("${id.origin}")`。
   - **创建/编辑/密钥轮换**：
     - 生成 `platformGameId = "ly_game_" + randomBase32(16)`；
     - 生成 `platformSecret = "lg_sec_" + randomBase64Url(32)`（仅返回明文一次，入库存 `passwords.encode(secret)`）；
     - `providerKey` 入库存 `crypto.encrypt(rawKey)`；对外脱敏只返回 `hasProviderKey: true` 与 `providerKeyMask: "••••" + last4`；
     - 编辑敏感接入字段（`launchUrl`、`authEndpointUrl`、`authMode`、`providerKey`）自动重置 `handshake_status = 'UNVERIFIED'`。
   - **双向互认校验 `verifyIntegration(String actor, String id)`**：
     - 依次执行 `probeFramePolicy(launchUrl)` 与（若配置了 `authEndpointUrl`）发送 `HANDSHAKE` 事件；
     - 更新 `frame_status`、`handshake_status`（未配置 `authEndpointUrl` 且 `launchUrl` 可达时置为 `READY`，由 Mode B 的 `provider_verified_at != null` 共同把关上架！）、`verified_at`、`last_check_error`；
     - 写审计 `GAME_VERIFIED`。
   - **上架门禁 `updateStatus(String actor, String id, String status)`**：
     - 切 `ACTIVE` 时：若存在 `authEndpointUrl` → 要求 `handshake_status == 'READY'`；若无 `authEndpointUrl`（Mode B）→ 要求 `provider_verified_at != null`；两者均要求 `frame_status != 'BLOCKED'`；不满足抛 `409 GAME_NOT_VERIFIED` 或 `409 GAME_FRAME_BLOCKED`。
   - **机器间凭证验证 `authenticateProvider(String gameId, String secret)`**：从 `game` 查 `platform_secret_hash`，非 `DISABLED` 且 `passwords.matches(secret, hash)`，失败抛 `401 GAME_PROVIDER_UNAUTHORIZED`（均记录脱敏失败告警，避免用户枚举或泄露差异）。
4. **`GameLaunchService.java`**：
   - `launch(String userId, String slug)`：
     - 校验活跃用户 + `game.requireVerifiedEmail` + `game.status == 'ACTIVE'`；
     - `insert into player_game_account ... on conflict (user_id, game_id) do nothing` 确保并发安全；
     - `isNewPlayer = (account.provisionedAt == null)`；
     - 若配置了 `authEndpointUrl`（**Mode A：S2S 推送自动注册**）：调用 `providerClient.postSigned(..., PLAYER_LAUNCH payload)`，校验返回的 `ok == true`，若返回 `launchUrl` 强制通过 `SafeExternalUrlValidator.sameOrigin(configured, returned)` 校验（失败抛 `502 GAME_LAUNCH_INVALID_URL`）；若仅返回 `sessionToken` 则在 `configured` URL 上安全拼接 `#<ticketParam>=<encodedToken>`；成功后原子更新 `player_game_account`（`status='BOUND'`, `provider_player_id`, `provisioned_at = coalesce(provisioned_at, now())`, `launch_count = launch_count + 1`, `last_launched_at = now()`）；
     - 若未配置 `authEndpointUrl`（**Mode B：一次性票据拉取**）：生成 32 字节 CSPRNG `ticket = "gt_" + base64url`，存 SHA-256 哈希至 `game_launch_ticket`（TTL `ticket-ttl-seconds` 默认 60s），在 `game.launch_url` 上安全拼接 query 参数 `<ticketParam>=<ticket>&ly_game=<platformGameId>&ly_lang=<locale>`；自增 `launch_count` 与 `last_launched_at`；
     - 写入 `game_launch_log` 与审计 `GAME_LAUNCHED`。
   - `exchangeTicket(String gameId, String rawTicket)`：单条 SQL 原子核销票据（防并发重放），查 `accounts.get(userId)` 构造玩家资料（仅 `game.shareEmail == true` 时携带 `email` 与 `emailVerified`），更新 `player_game_account.status = 'BOUND'`、`provisioned_at` 并写审计 `GAME_TICKET_EXCHANGED`。
   - `endSession(String userId, String slug, String launchId, String reason)`：幂等更新 `ended_at` 与 `duration_seconds`（夹取 `0..86400`），仅首次结算时累加 `player_game_account.total_play_seconds`。
5. **Controllers（3 个薄控制器）**：
   - `GameController.java`：公开 `/api/v1/games`、`/api/v1/games/{slug}`、`/api/v1/games/{slug}/media/{kind}`，以及需登录的 `/launch`、`/sessions/{launchId}/end`。
   - `GameProviderController.java`：免 Session/CSRF 的 `/api/v1/games/provider/verify`、`/api/v1/games/tickets/exchange`、`/api/v1/games/players/ack`（全部带 `RateLimits` 限流）。
   - `AdminGameController.java`：`/api/v1/admin/games/**`（含 `GET /api/v1/admin/games/docs-meta`，受 `ROLE_ADMIN` 保护，所有写操作要求 `confirmed: true`）。

---

### Stage 3：前端玩家侧 — 游戏中心（`/games`）、详情页（`/games/:slug`）与纯净全屏游戏窗口（`/play/:slug`）

**目标**：打造高辨识度的「曜石青瓷」游戏中心体验，并严格兑现「**浏览器窗口展示，仅提供气泡按钮供退出游戏操作**」。

#### 精确文件清单与改法
1. **新建纯净布局 `src/layouts/GamePlayerLayout.vue`**：
   - 仅渲染 `<main id="main-content" class="ly-game-player-layout" tabindex="-1"><slot /></main>`；
   - 样式：`position: fixed; inset: 0; width: 100vw; height: 100dvh; overflow: hidden; background: #070a0f;`；
   - 在 [`src/App.vue`](../src/App.vue) 的 `layouts` 中注册 `game: GamePlayerLayout`。
2. **更新路由与入口**：
   - [`src/router/index.js`](../src/router/index.js) 新增 4 条路由（位于 `/:pathMatch(.*)*` 之前）：
     - `{ path: '/games', component: () => import('../views/GameHubView.vue'), meta: { titleKey: 'page.games', layout: 'centered', wide: true, lobby: true } }`
     - `{ path: '/games/:slug', component: () => import('../views/GameDetailView.vue'), meta: { titleKey: 'page.gameDetail', layout: 'centered', wide: true, lobby: true } }`
     - `{ path: '/play/:slug', component: () => import('../views/GamePlayerView.vue'), meta: { auth: true, titleKey: 'page.gamePlay', layout: 'game' } }`
     - `{ path: '/admin/games/docs', component: () => import('../views/AdminGameDocsView.vue'), meta: { auth: true, admin: true, titleKey: 'page.adminGameDocs', layout: 'workspace', workspace: 'admin', navSection: 'games' } }`（必须在 `/admin/:section(...)` 之前或与动态段无冲突注册；[`WorkspaceLayout.vue`](../src/layouts/WorkspaceLayout.vue) 中 `section` 优先读取 `route.meta.navSection`，保证打开接入文档时侧栏「游戏管理」保持高亮且面包屑显示 `管理后台 / 游戏管理 / 接入文档`）
     - 将管理路由扩展为 `/admin/:section(users|applications|games|audit|announcements|settings)`。
   - [`src/layouts/CenteredLayout.vue`](../src/layouts/CenteredLayout.vue) 与 `src/assets/styles/layouts.css`：
     - 当 `route.meta.lobby` 为真时，`.ly-centered-content` 放宽为 `max-width: 1180px`；
     - 顶栏右侧在未登录态显示紧凑「登录」链接（跳 `/login`），在游戏中心页面显示「账户中心」快捷链接（不影响 `/status` 与 `/consent` 原有视觉）。
   - [`src/layouts/WorkspaceLayout.vue`](../src/layouts/WorkspaceLayout.vue)：
     - `accountLinks` 中新增 `{ key: 'games', to: '/games', icon: Compass }`（置于 `apps` 与 `grants` 之间）；
     - `adminLinks` 中新增 `{ key: 'games', to: '/admin/games', icon: Trophy }`（置于 `applications` 与 `audit` 之间）。
   - [`src/layouts/AuthLayout.vue`](../src/layouts/AuthLayout.vue)：底部版权行旁与「服务状态」并排增加轻量「游戏中心」`<router-link to="/games">` 入口。
   - [`src/views/AuthView.vue`](../src/views/AuthView.vue)：登录成功跳转时，若存在安全的同源 `route.query.next`（严格正则 `^\/(games|play)(\/[A-Za-z0-9_-]+)?$`，严防开放重定向），优先跳转回该游戏页面，否则保持既有 `/account` 跳转行为！
3. **新建 `src/components/games/GameCard.vue`**：
   - 16:9 封面区（无封面时使用曜石青瓷渐变几何背景 + 游戏首字母微光徽章，绝不破图！）；
   - 展示图标 `<LAppIcon :size="36" />`、本地化游戏名称、两行简介、分类微标、状态徽章（`维护中` / `已绑定`）、以及「开始游戏」按钮（或进详情链接）。
4. **新建 `src/views/GameHubView.vue`**（`/games`）：
   - **Hero 精选展位**（若存在 `featured` 游戏则高亮展示：封面 + `<h1>` 游戏中心 + 简介 + 主按钮「开始游戏」；否则显示优雅品牌游戏厅 Hero）；
   - **最近游玩横排架**（仅登录且 `recent.length > 0` 时显示，含游玩次数、累计时长与一键「继续游戏」）；
   - **分类筛选胶囊组**（`全部` / `角色扮演` / `策略` / `动作` / `休闲` / `卡牌` / `沙盒` / `其他`，**严禁 `<select>`**）+ 搜索输入框；
   - 响应式 1–3 列游戏网格（`repeat(auto-fill, minmax(min(100%, 300px), 1fr))`）+ 加载骨架 + `LEmptyState`。
5. **新建 `src/views/GameDetailView.vue`**（`/games/:slug`）：
   - 大尺寸 16:9 封面头图、返回 `/games` 面包屑、唯一 `<h1>` 游戏标题、详细介绍；
   - 左侧/主区：个人账号绑定状态卡（未游玩时明确提示「**首次点击开始游戏将自动为您创建并绑定游戏账号，无需在游戏内再次注册**」；已绑定时显示 `playerOpenId` 脱敏预览、游玩次数、累计时长）；
   - 隐私授权告知条（清晰列出共享字段：游戏专属 ID、昵称、头像、界面语言；仅 `shareEmail` 开启时提示含邮箱）；
   - 「开始游戏」主按钮（未登录点击跳转 `/login?next=/games/:slug`；维护中按钮禁用；若已登录且 `frameStatus === 'BLOCKED'` 给出明确提示）。
6. **新建唯一退出气泡 `src/components/games/GameExitBubble.vue`**：
   - **视觉**：固定定位 `48×48px`（手机端 `44×44px`）圆形悬浮气泡按钮，曜石半透明毛玻璃（`rgb(10 16 24 / 72%)` + `backdrop-filter: blur(12px)`）+ `1px solid rgb(45 212 191 / 42%)` 青瓷细环 + 简洁退出图标（`<SwitchButton />` 或 `<Close />`）+ 悬停/聚焦时平滑展开微标签「退出」（平时极简不遮挡游戏画面！）；
   - **拖拽与防误触**：
     - 基于原生 Pointer Events（`pointerdown` / `pointermove` / `pointerup` + `setPointerCapture` + `touch-action: none`）；
     - 位移 `< 6px` 判定为**点击退出**，否则判定为拖拽，松手后自动吸附到屏幕左侧或右侧边缘（预留 `16px` 安全边距 + `env(safe-area-inset-*)`），并将位置持久化至 `localStorage['linyan-game-bubble-pos']`；
     - 支持 `prefers-reduced-motion: reduce`（关闭吸附缓动）。
   - **唯一功能约束**：**绝不添加菜单、截图、聊天、商城或设置等任何多余按钮**，仅提供退出游戏操作！
   - 键盘可访问：`role="button"`、`tabindex="0"`、清晰 `aria-label`、`Enter` / `Space` 触发退出。
7. **新建全屏游戏容器 `src/views/GamePlayerView.vue`**（`/play/:slug`）：
   - 挂载时立即调用 `POST /api/v1/games/{slug}/launch`（显示曜石青瓷全屏准备动画：「正在为您自动注册并进入游戏…」）；
   - 拿到 `embedUrl` 后渲染 `<iframe class="ly-game-frame" :src="embedUrl" :sandbox="sandboxAttr" allow="fullscreen; gamepad; autoplay; clipboard-write" referrerpolicy="no-referrer" :title="gameTitle" @load="frameLoaded = true" />`；
   - `sandboxAttr` 严格白名单：`'allow-scripts allow-same-origin allow-forms allow-pointer-lock allow-popups allow-downloads' + (session.allowModals ? ' allow-modals' : '')`（**绝不包含 `allow-top-navigation`**）；
   - 页面同步渲染唯一 `sr-only` 的 `<h1>`（加载/错误态时改为可见）与唯一的 `<GameExitBubble />`；
   - 点击气泡后：若 `confirmExit` 为真弹出深色质感确认框（`confirmAction`），确认后：
     1. 立即将 `iframeSrc` 置为 `'about:blank'` 停止声音与计时；
     2. 异步调用 `POST /api/v1/games/{slug}/sessions/{launchId}/end`（附 CSRF 头 + `keepalive: true`）；
     3. `router.replace('/games')`。
   - 监听 `pagehide` 事件用 `fetch(..., { method: 'POST', keepalive: true, headers: { [csrfHeader]: csrfToken } })` 补报 `WINDOW_CLOSED`（注意：`navigator.sendBeacon` 无法携带自定义 `X-CSRF-TOKEN` 头，必须用 `fetch` `keepalive`！）。

---

### Stage 4：前端管理后台 — 游戏接入管理（`/admin/games`）与接入文档页面（`/admin/games/docs`）

**目标**：让管理员在一个清晰的控制台完成「游戏录入 → 获取一次性平台凭证 → 查阅/复制动态接入文档 → 互认与内嵌检测 → 媒体上传 → 上架发布」，让平台与游戏双方对接零沟通成本。

#### 精确文件清单与改法
1. **更新 [`src/views/AdminView.vue`](../src/views/AdminView.vue)**：在 `section === 'games'` 时传递 `status` 与 `q` 参数拉取 `/api/v1/admin/games`，并渲染 `<AdminGamesPanel />`。
2. **新建 `src/components/admin/AdminGamesPanel.vue`**：
   - 顶部状态筛选胶囊组（全部 / 已上架 / 待验证 / 草稿 / 维护中 / 已下线，使用按钮组而非 `LSelect`）+ 搜索框 + **「接入文档」**次级按钮（`<router-link to="/admin/games/docs">`）+ **「接入游戏」**主按钮；
   - 紧凑表格（桌面 `1280px` 下零横向滚动，总宽 `<= 820px`）：游戏（图标 + 名称 + slug）、协议模式（`S2S 推送` / `票据拉取`）、验证状态（接入握手 / 互认 / 内嵌兼容微标）、运行状态、操作（编辑、检测、文档、凭证、上架/下架/维护、删除）。
3. **新建 `src/components/admin/AdminGameDialog.vue`**：
   - `class="linyan-dialog"`，弹窗体 `max-height: min(72vh, 680px); overflow-y: auto;`，**所有表单重置必须在 `@closed` 回调执行**（避免关闭动画闪回表单！）；
   - 双 Tab 结构：
     - **基础信息**：中文/英文名称与简介、Slug（新建可自动根据英文名生成）、分类 `<LSelect>`、精选开关、排序权重、图标（`<= 256 KB`）与封面（`<= 2 MB`）上传预览；
     - **接入与安全**：`launchUrl`、`authEndpointUrl`（留空标注为 Mode B 票据拉取）、认证方式 `<LSelect>`（`HMAC_SHA256` / `BEARER_KEY`）、`providerKey` 密码输入框（编辑时留空保持原 Key，显示 `••••abcd` 脱敏提示）、`ticketParam`、可选 `oidcClientId`、开关组（`shareEmail`、`requireVerifiedEmail`、`confirmExit`、`allowModals`）；
   - 创建成功后切换至**一次性平台凭证交付视图**（`platformGameId`、`platformSecret` 复制、认证/核销端点地址复制、明确警告关闭后不再显示 Secret，并附「**打开该游戏接入文档 →**」按钮跳转 `/admin/games/docs?game=<id>`）。
4. **新建 `src/components/admin/AdminGameVerifyDialog.vue`**：
   - 展示 4 项清晰接入检查清单（每项带 `LStatusBadge` 与中文/英文修复建议）：
     1. URL 安全校验
     2. 浏览器 `iframe` 内嵌检测（若 `BLOCKED`，明确给出示例响应头：`Content-Security-Policy: frame-ancestors <平台域名>`）
     3. 平台 → 游戏方签名握手（`handshakeStatus`）
     4. 游戏方 → 平台认证状态（`providerVerifiedAt`）
   - 底部「立即重新检测」按钮，附「轮换平台 Secret」与「查看接入文档」入口。
5. **新建后台接入文档页面 `src/views/AdminGameDocsView.vue`（`/admin/games/docs`）**：
   - 挂载时调用 `GET /api/v1/admin/games/docs-meta`，支持 URL 参数 `?game=<id>` 自动选中目标游戏；
   - **顶部工具栏与参数动态绑定区**（`<LPageHeader>` + `LSectionCard`）：
     - 返回 `/admin/games` 快捷链接；
     - 可选游戏选择器（`<LSelect>`，默认「通用模板」）：选中某款游戏后，全文所有端点请求体与代码示例自动填入该游戏的真实 `platformGameId`、`authMode`、`ticketParam` 与 `launchUrl`（**敏感字段始终保持 `<YOUR_PROVIDER_KEY>` / `<YOUR_PLATFORM_SECRET>` 占位符，绝不泄露密钥**）；
     - **「复制给游戏方（Markdown）」**主按钮 + **「下载 `.md` 接入包」**次级按钮（纯前端拼接生成并触发 Blob 下载，方便管理员直接发给外部游戏方，无需给游戏方开后台账号！）。
   - **6 个清晰文档区块**（全部纯 Vue 模板 + `<pre><code>` 渲染，**严禁 `v-html`**，严禁引入第三方 Markdown/高亮库，每个代码块容器独立 `overflow-x: auto` 保证 `390px` 手机零整页溢出，且右上角配一键复制按钮）：
     1. **平台端点速查卡**：复用 `LCopyField.vue` 展示 `issuer`、双向认证端点 `POST /api/v1/games/provider/verify`、票据核销端点 `POST /api/v1/games/tickets/exchange`、玩家回执端点 `POST /api/v1/games/players/ack`；
     2. **双方协作 4 步流程卡**：游戏方提供信息 → 平台录入交付凭证 → 游戏方认证平台 → 检测内嵌/握手并上架；
     3. **双模式接入协议 Tab（Mode A：S2S 签名推送 · 推荐 / Mode B：一次性票据拉取）**：完整 JSON 请求/响应报文（`HANDSHAKE`、`PLAYER_LAUNCH`、`provider/verify`、`tickets/exchange`、`players/ack`），明确标出 `isNewPlayer`、`openId` 幂等自动注册、`shareEmail` 隐私规则与同源 `launchUrl` 校验；
     4. **多语言代码示例切换 Tab（`Node.js` / `Java` / `Python` / `Go`）**：覆盖 `HMAC-SHA256` 恒定时间验签（`crypto.timingSafeEqual` / `MessageDigest.isEqual`）、时间戳 ±300s 与 Nonce 防重放、自动建号及调平台 `provider/verify`；
     5. **浏览器窗口内嵌（iframe）与跨站兼容性清单**：提供 Nginx / Express / Spring Boot 三份可复制 `Content-Security-Policy: frame-ancestors <issuer>` 响应头片段，强调禁发 `X-Frame-Options: DENY/SAMEORIGIN` 及跨站 Cookie（`SameSite=None; Secure; Partitioned`）vs 内存/`sessionStorage` 令牌最佳实践；
     6. **安全清单与 `GAME_*` 错误码速查表**：完整对照第 3.5 节错误码、HTTP 状态码与双方排查建议。
   - **新增轻量公共代码展示组件 `src/components/games/CodeSnippet.vue`**：统一曜石青瓷风格的标题栏 + 语言徽章 + 一键复制按钮 + 等宽 `<pre><code>` 滚动区（适配浅色/深色主题与 `zh-CN` / `en-US`）。

---

### Stage 5：参考接入游戏 Demo（`examples/game-demo/server.js`）与接入文档

**目标**：提供开箱即用的零新增依赖参考游戏服务端（复用仓库已有的 Express `devDependencies`），既是游戏方开发者的最佳接入模板，也是 E2E 自动化测试的真实被接入游戏。

#### 精确文件清单与改法
1. **新建 `examples/game-demo/server.js`**：
   - 支持配置环境变量：`GAME_PORT`（默认 `4100`）、`PLATFORM_ORIGIN`（默认 `http://127.0.0.1:5173`）、`PROVIDER_KEY`、`PLATFORM_GAME_ID`、`PLATFORM_SECRET`；
   - 设置正确内嵌响应头：`res.setHeader('Content-Security-Policy', "frame-ancestors " + platformOrigin)`（严禁发 `X-Frame-Options`）；
   - 实现 `POST /api/linyan/handshake`：使用 `crypto.createHmac('sha256', providerKey)` + `crypto.timingSafeEqual` 验证签名、时间戳与 Nonce：
     - `HANDSHAKE` 返回 `{ ok: true }`；
     - `PLAYER_LAUNCH` 在内存 `Map` 中**按 `openId` 幂等自动注册玩家**（无需注册表单！），签发一次性 `entryCode` 并返回 `{ ok: true, playerId, launchUrl: 'http://127.0.0.1:4100/game?code=' + entryCode }`；
   - 实现 `POST /api/linyan/verify-platform`：触发向 `PLATFORM_ORIGIN/api/v1/games/provider/verify` 的双向认证演示；
   - 实现 `GET /game`：纯净暗色曜石风格 HTML5 Canvas 迷你互动小游戏页面（**无任何登录/注册界面**，用 `entryCode` 或 `ly_ticket` 交换得到玩家信息，直接显示玩家昵称、头像、「自动注册成功 / 欢迎回来」状态与青瓷光球计分玩法！）。
2. **更新 `package.json`**：在 `scripts` 中增加 `"example:game": "node examples/game-demo/server.js"`。
3. **新建 `docs/GAME_INTEGRATION.md`**：给外部游戏方开发的完整中文/英文接口说明（接入步骤、HMAC-SHA256 验签代码片段、Mode A 与 Mode B 对比、幂等自动注册要求、`frame-ancestors` 与跨站 Cookie/CHIPS 避坑指南）。
4. **同步更新 `docs/API.md` 与 `docs/RUNBOOK.md`**：补充全部游戏接口、`ID_GAMES_ALLOW_LOCAL` 生产禁令、CSP/反代注意事项与数据保留策略。

---

### Stage 6：双语词条、后端集成测试与 Playwright E2E 全量验收

1. **双语词条同步更新**：
   - 在 [`src/locales/zh-CN.js`](../src/locales/zh-CN.js) 与 [`src/locales/en-US.js`](../src/locales/en-US.js) 对称补齐 `page.games`、`page.gameDetail`、`page.gamePlay`、`page.adminGameDocs`、`games.*`、`admin.games*`、`admin.gameDocs.*`、`errors.GAME_*`、`events.GAME_*`（两份文件 Key 100% 对称）。
2. **新增后端集成测试**（`server/src/test/java/com/linyan/id/GamePlatformTest.java`）：
   - **安全与门禁**：未完成验证/未通过互认的游戏禁止切换为 `ACTIVE`（返回 `409`）；生产策略下 `http://`、`127.0.0.1`、`169.254.169.254`、含 userInfo URL 被 `SafeExternalUrlValidator` 拦截；`providerKey` 入库确实为 `enc:v1:` 密文且 API 绝不回显明文；`platformSecret` 入库为哈希且仅创建/轮换返回一次。
   - **双向互认与自动注册（Mode A）**：使用 JDK `HttpServer` 启动本地测试游戏桩，模拟 `provider/verify` 认证 → 管理员 `/verify` 握手（含 `X-Frame-Options` 拦截检测）→ 玩家 `/launch` 触发签名 `PLAYER_LAUNCH` 自动注册 → 验证 `isNewPlayer` 首次为 `true`、二次为 `false`、返回外域 `launchUrl` 被拦截为 `502 GAME_LAUNCH_INVALID_URL`、结束会话累加 `total_play_seconds`。
   - **票据拉取模式（Mode B）**：验证 `POST /api/v1/games/tickets/exchange` 免 CSRF 正常核销，返回隔离 `playerOpenId`（默认不含邮箱）；二次重放同一票据返回 `400 GAME_TICKET_INVALID`；错误 `platformSecret` 返回 `401 GAME_PROVIDER_UNAUTHORIZED`；跨游戏 `playerOpenId` 互不相同。
   - **权限与媒体**：普通用户调 `/api/v1/admin/games` 与 `/api/v1/admin/games/docs-meta` 均返回 `403`；管理员调 `docs-meta` 返回准确 `issuer` 且响应体绝不含 `providerKey` / `platformSecret`；伪装 SVG 上传封面返回 `400 GAME_MEDIA_INVALID`；超 2 MB 封面返回 `400 GAME_COVER_TOO_LARGE`。
3. **新增 Playwright E2E 测试**（`tests/p4-games.spec.js`，**不破坏既有 P0/P1/P2/P3 测试**）：
   - 启动 `examples/game-demo/server.js` 真实游戏服务（使用测试专用环境变量与隔离端口）；
   - 管理员在 `/admin/games` 录入游戏 → 拿到一次性 `platformSecret` → 点击跳转 `/admin/games/docs?game=<id>` 验证动态预填 `platformGameId`、端点复制、语言代码 Tab 切换（Node.js / Java / Python / Go）、双模式 Tab 切换及不含真实 Secret → 触发游戏方认证平台 → 点击「检测接入」验证 `ALLOWED` + `READY` → 上架游戏；
   - 普通用户访问 `/games` → 点击进入 `/games/:slug` → 点击「开始游戏」进入 `/play/:slug`；
   - 验证 `/play/:slug` **无侧栏/无顶栏/无公告条**、iframe 内游戏直接以该用户昵称自动注册进入游玩（无登录/注册框）、页面仅存在唯一 `.ly-game-exit-bubble` 按钮；
   - 测试拖拽气泡改变边缘位置、点击气泡确认退出后返回 `/games` 且卡片显示「已游玩 1 次」；
   - 验证 `/games`、`/games/:slug`、`/play/:slug`、`/admin/games`、`/admin/games/docs` 在 `390×844`、`768×1024`、`1280×900` 视口及中/英 × 浅/深色下零整页横向溢出。

---

## 5. 最终验收检查清单（必跑命令）

```powershell
# 1. 前端静态检查（零错误、零 v-html、零原生 select、零 .ts 文件）与生产构建
npm run lint
npm run build

# 2. 后端全量编译与集成测试（含 V7 迁移与 GamePlatformTest）
./server/mvnw.ps1 -q verify

# 3. 独立测试库全量 Playwright E2E 回归（既有 P0–P3 + 新增 P4 全部通过）
$env:ID_GAMES_ALLOW_LOCAL = 'true'
npm run e2e:services
npm run test:e2e
```
