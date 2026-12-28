# 业务接口

业务路径以 /api/v1 开头，JSON 请求与资源响应。平台采用服务端会话 Cookie，浏览器不能自行保存平台 Access Token。先 GET /auth/csrf 获取 token、headerName；所有写入携带返回的请求头，并保持会话 Cookie。登录与退出后重新获取 CSRF。登录使用 application/x-www-form-urlencoded，头像和应用图标上传使用 multipart/form-data，其他需要请求体的业务写接口使用 JSON。

| 方法 | 路径（省略 /api/v1） | 输入 / 行为 | 成功 |
| --- | --- | --- | --- |
| GET | /auth/csrf | 获取当前会话 CSRF | 200 |
| GET | /auth/config | registrationOpen,allowUserAppCreation,turnstile（结构见下文） | 200 |
| GET | /auth/me | 当前用户，匿名 401 | 200 |
| POST | /auth/register | email,password,nickname,locale；角色由服务端分配 | 201 用户 |
| POST | /auth/verify | token | 204 |
| POST | /auth/login | 表单 email,password；返回受控 next | 200 |
| POST | /auth/logout | 当前平台会话退出 | 204 |
| POST | /auth/forgot-password | email；存在与否统一反馈 | 202 |
| POST | /auth/resend-verification | email；存在与否统一反馈 | 202 |
| POST | /auth/reset-password | token,password；所有平台会话与刷新资格失效 | 204 |
| PATCH | /account/profile | nickname,locale | 200 用户 |
| POST | /account/password | currentPassword,password；保留当前会话 | 204 |
| GET | /account/sessions | 仅当前用户的会话 | 200 数组 |
| DELETE | /account/sessions | 退出其他平台会话 | 204 |
| DELETE | /account/sessions/{id} | 只能删除自己的会话 | 204 |
| GET | /account/grants | 当前用户授权，含 client_id,client_name,authorities,granted_at,homepage_url,icon_updated_at，新增 access_count_30d,last_accessed_at | 200 数组 |
| GET | /account/grants/usage | 当前用户访问频率，range=7d/30d/90d、可选 clientId、tz | 200 GrantUsageOverview |
| DELETE | /account/grants/{clientId} | 撤销自己对此应用的授权及刷新资格 | 204 |
| GET | /account/audit | 最近 50 项安全事件 | 200 数组 |
| GET | /consent | clientId,scope 查询参数；当前授权请求的展示资料 | 200 |
| POST | /account/avatar | 活跃用户，multipart 字段 file；每人 20 次/小时 | 200 最新用户对象 |
| DELETE | /account/avatar | 活跃用户，恢复默认头像 | 200 最新用户对象 |
| GET | /avatar/{uuid} | 公开，按内容类型读取，未设置则回退 SVG | 200 image/*，无效 ID 返回 404 |

用户对象包含 id、nickname、email、verified、status、role、locale、createdAt、avatar、hasCustomAvatar，不返回密码哈希。邮箱去首尾空白且整体小写；点号和加号保留。密码至少 12 字符且最多 72 UTF-8 字节；确认密码由表单核对，服务端独立验证实际密码规则。验证令牌 24 小时、重置令牌 30 分钟，数据库仅存 SHA256 且单次消费。

## 管理接口

以下路径仅 ADMIN 可用。status/secret/create/update 均要求 confirmed:true。前端确认框不替代服务端管理员校验。禁止管理员停用自己或其他 ADMIN，避免失去管理入口。

| 方法 | 路径 | 输入 / 返回 |
| --- | --- | --- |
| GET | /admin/users | q,page,size；分页搜索邮箱/昵称 |
| GET | /admin/analytics/user-heatmap | 聚合用户量热力图，mode、metric、range、tz、refresh，契约见下文 |
| GET | /admin/users/{id} | 用户详情 |
| PATCH | /admin/users/{id}/status | status:ACTIVE或DISABLED,confirmed |
| GET | /admin/applications | page,size；分页应用列表 |
| POST | /admin/applications | id,name,type,redirectUris[],scopes[],confirmed；201 |
| PUT | /admin/applications/{id} | name,type,redirectUris[],scopes[],confirmed；不能改变客户端类型 |
| PATCH | /admin/applications/{id}/status | enabled,confirmed |
| POST | /admin/applications/{id}/secret | confirmed；只返回本次新 secret |
| GET | /admin/audit | page,size；审计分页 |

分页结构为 items,total,page,size，默认 20、最大 100。type 为 PUBLIC/CONFIDENTIAL。公开客户端没有密钥；机密客户端密钥仅创建/重置时显示，数据库保存密码哈希。修改配置和停用应用撤销相关授权；重置密钥撤销令牌。

## 错误与限流

业务错误含稳定 code；控制器错误及响应头提供 requestId / X-Request-ID。安全过滤器可仅返回 code，协议错误遵从 OAuth 结构。

400 参数/凭证无效；401 未登录或登录失败；403 无权限/CSRF/账户限制；409 唯一冲突；429 限流；503 发信失败；500 服务错误。完整词条位于 src/locales。找回/重发对账号存在与否统一 202，但同样受格式校验与限流。

登录每账号 15 次/15分钟、每 IP 60 次/15分钟；注册每 IP 10 次/小时；邮件每邮箱 3 次/5分钟、每 IP 30 次/小时。生产代理必须覆盖客户端提供的转发头，后端仅信任回环代理，见运行手册。数据库保存限流状态，避免重启清零。

时间按 UTC 时间点保存，业务 ISO 8601 返回；界面按浏览器时区/当前语言格式化。API 错误不得携带 SQL、堆栈、密码、完整令牌。

## 应用对接与动态配置（P1）

`GET /auth/config` 返回 `{ registrationOpen, allowUserAppCreation, turnstile: { enabled, siteKey, theme, actions: { register, login, forgotPassword, resendVerification } } }`。不含 Secret Key；未启用时不加载验证脚本。受保护的注册、登录、找回密码与重发验证请求增加 `turnstileToken`（登录仍为表单，其他为 JSON）。验证邮箱链接与密码重置链接不要求人机验证。

以下路径均省略 `/api/v1`。用户应用按当前账号归属隔离，其他用户访问返回 404；读取要求账号活跃，所有修改另外要求邮箱已验证。

| 方法 | 路径 | 输入 / 返回 |
| --- | --- | --- |
| GET | /account/apps | `{ items, count, maxAllowed, allowCreation, oidc }`；oidc 包含 issuer、discoveryUrl、authorizationEndpoint、tokenEndpoint、userinfoEndpoint、jwksUri |
| POST | /account/apps | name,homepageUrl,backendCallbackUrl?,frontendCallbackUrl?,type?,scopes?；201 应用与一次性 secret（机密类型） |
| GET | /account/apps/{id} | 自有应用详情，不返回 secret |
| PUT | /account/apps/{id} | name,homepageUrl,backendCallbackUrl,frontendCallbackUrl,scopes?；200 更新后的应用，撤销既有授权与同意 |
| POST | /account/apps/{id}/icon | multipart `file`；200 `{ iconUrl }` |
| DELETE | /account/apps/{id}/icon | 204，恢复默认徽标 |
| POST | /account/apps/{id}/secret | confirmed:true；200 `{ secret }`，旧令牌失效 |
| PATCH | /account/apps/{id}/status | enabled,confirmed:true；204，停用撤销授权 |
| DELETE | /account/apps/{id}?confirmed=true | 204，删除客户端、元数据、授权与同意 |
| GET | /apps/{id}/icon | 公开图标；200 image/png、image/jpeg 或 image/webp；没有图标返回 404 |

应用详情包括 id、name、type、scopes、redirectUris、enabled、homepageUrl、backendCallbackUrl、frontendCallbackUrl、hasIcon、iconUrl、disabledByAdmin、createdAt、updatedAt；管理员列表另显示 ownerEmail。ID 自动生成 `ly_app_` 加 16 位随机串，默认 CONFIDENTIAL、openid/profile/email；PUBLIC 无密钥。回调默认追加 `/api/auth/linyan/callback` 和 `/auth/callback`，要求 HTTPS 且与主页同源；回环 HTTP 允许同 host 不同端口。管理员停用锁不可由普通用户解除。默认配额 20，创建限流每用户每小时 20 次，上传图标每用户每小时 30 次。

图标上限 256 KB，尺寸 16–1024 像素，仅允许魔数与结构校验通过的 PNG/JPEG/WebP；拒绝 SVG。公开读取带 `nosniff`、`Content-Security-Policy: default-src 'none'`、一天公开缓存；更新返回带版本参数的新 URL。授权确认页和已授权应用列表同步展示图标资料。

以下系统设置接口仅 ADMIN 可用，保存要求 `confirmed:true`；测试发信为独立操作，无需保存确认。

| 方法 | 路径 | 输入 / 返回 |
| --- | --- | --- |
| GET | /admin/settings | registration、mail、turnstile 脱敏快照 |
| PUT | /admin/settings/registration | registrationOpen,allowUserAppCreation,maxAppsPerUser（1–100）,confirmed；200 注册策略 |
| PUT | /admin/settings/mail | enabled,host,port,encryption（NONE/STARTTLS/SSL_TLS）,auth,username,password?,clearPassword?,from,fromName?,verifyFrom?,resetFrom?,confirmed；200 脱敏邮箱配置 |
| POST | /admin/settings/mail/test | to,useSaved?；useSaved:false 时可传上述 SMTP 草稿字段；200 `{ delivered:true }`；每管理员 10 次/10 分钟 |
| PUT | /admin/settings/turnstile | enabled,siteKey,secretKey?,clearSecretKey?,protectRegister,protectLogin,protectForgotPassword,protectResendVerification,theme（auto/light/dark）,confirmed；200 脱敏验证码配置 |

保存后当前实例即时生效，其他实例最多 10 秒更新缓存。SMTP 关闭时使用启动环境配置；测试默认使用已保存配置，界面测试使用当前表单草稿。密码/Secret 留空保留原值，显式 clear 标记清空；API 只返回 hasPassword/hasSecretKey，数据库采用 AES-256-GCM 密文。密钥配置与恢复见 RUNBOOK。

新增错误码：CAPTCHA_REQUIRED（400）、CAPTCHA_FAILED（400）、CAPTCHA_UNAVAILABLE（503）、APP_CREATION_DISABLED（403）、APP_QUOTA_EXCEEDED（400）、APP_ADMIN_DISABLED（403）、CALLBACK_ORIGIN_MISMATCH（400）、ICON_INVALID（400）、ICON_TOO_LARGE（400）、MAIL_TEST_FAILED（503）、TURNSTILE_CONFIG_INVALID（400）。审计新增 CLIENT_DELETED、CLIENT_ICON_UPDATED、SETTINGS_REGISTRATION_UPDATED、SETTINGS_MAIL_UPDATED、SETTINGS_MAIL_TESTED、SETTINGS_TURNSTILE_UPDATED、CAPTCHA_FAILED；不记录凭据明文或完整验证码令牌。

## 头像、运行状态与公告（V5）

路径前缀为 /api/v1。图片支持 PNG、JPEG、WebP，两边各为 16–4096 像素，最大 5 MiB；校验失败返回 400 AVATAR_INVALID 或 AVATAR_TOO_LARGE。自定义头像 URL 带 ?v=更新时间毫秒，恢复后移除版本参数。头像响应使用 public, max-age=86400、nosniff 和 Content-Security-Policy: default-src 'none'。旧 URL 已缓存的副本可能保留至到期。

| 方法 | 路径 | 行为 |
| --- | --- | --- |
| GET | /status?range=24h | 公开，支持 24h（默认，48 桶）和 7d（28 桶），缓存 15 秒 |
| POST | /admin/status/check | ADMIN，10 次/5 分钟；采样、清缓存，返回 24h 快照 |
| GET | /announcements?placement=ALL | 公开，当前投放位及全站公告；默认仅全站。置顶优先，同组按创建时间倒序，最多 20 条 |
| GET | /admin/announcements | ADMIN，filter=ALL/LIVE/SCHEDULED/EXPIRED/DISABLED，page=1，size=20（上限 100）；返回 items、total、page、size |
| POST | /admin/announcements | ADMIN，创建，201 公告对象 |
| PUT | /admin/announcements/{id} | ADMIN，整条更新，200 公告对象 |
| PATCH | /admin/announcements/{id}/status | ADMIN，{active,confirmed:true}，204 |
| DELETE | /admin/announcements/{id}?confirmed=true | ADMIN，204 |

状态快照包含 overallStatus、checkedAt、range、uptimePercent、components、latencySeries（按首末样本之间的跨度等分取点，保留各区间最后一次采样，至多 60 个真实 at/ms 点）、latencySummary（currentMs/p50Ms/p95Ms）。每个组件含 key、status、latencyMs、uptimePercent、bars；每桶含 start、end、status、samples、avgLatencyMs，只有数据库提供延迟。最差状态优先：OUTAGE > DEGRADED > OPERATIONAL。无样本为 NO_DATA，未启用为 NOT_CONFIGURED，两者均不计入可用率分母，无有效样本时为 null。

公告创建和编辑传 titleZh/titleEn（各最多 160 字符）、contentZh/contentEn（各最多 10000 字符，纯文本）、level（INFO/WARNING/MAINTENANCE/CRITICAL）、placement（ALL/AUTH/WORKSPACE/STATUS）、pinned、dismissible、active、可选 startsAt/endsAt（ISO 8601，含时区）及 confirmed:true。至少一种语言同时提供标题和正文，缺失字段镜像另一语言；开始时刻包含，结束时刻不包含，结束不晚于开始返回 400 ANNOUNCEMENT_WINDOW_INVALID。响应另含 id、createdAt、updatedAt、status。修改与上下线都会刷新 updatedAt，使旧版关闭记录失效。

新增审计：AVATAR_UPDATED、AVATAR_RESET、STATUS_CHECKED、ANNOUNCEMENT_CREATED、ANNOUNCEMENT_UPDATED、ANNOUNCEMENT_STATUS、ANNOUNCEMENT_DELETED、MAIL_SENT、CAPTCHA_UNAVAILABLE。

## 应用访问频率与用户量热力图（V6）

以下查询均使用平台会话鉴权。无会话返回 401，普通用户请求管理员热力图返回 403。非法 range、mode、metric 返回 400 VALIDATION_ERROR。tz 接受长度不超过 64 的 Java ZoneId 时区标识，推荐 IANA 名称，例如 Asia/Shanghai。若 PostgreSQL 不支持指定的时区别名，优先使用时区规则完全相同的可用名称分组，响应仍保留请求的时区。无等价名称、空白、过长或非法值均回退 UTC。时间窗按目标时区的自然日计算，截止查询时刻，未来记录不参与统计。

### GET /account/grants/usage

range 默认 30d，支持 7d、30d、90d。clientId 可选，空值统计当前用户的全部应用。响应字段如下。

| 字段 | 内容 |
| --- | --- |
| range, timezone, selectedClientId | 实际时间范围、解析后的时区、选中的应用 ID，未筛选为空字符串 |
| summary | totalAccesses、tokenIssued、userInfoReads、activeDays、topClientId、topClientName、lastAccessedAt |
| apps | clientId、clientName、iconUrl、total、tokenIssued、userInfoReads、lastAccessedAt、granted |
| daily | date（YYYY-MM-DD）、total、tokenIssued、userInfoReads |

daily 按日期升序固定返回 7、30 或 90 个自然日，无事件日的三个计数均为 0。仅记录 ACCESS_TOKEN 签发的 TOKEN_ISSUED 与成功读取资料的 USERINFO，同时签发 ID Token 不重复计数。周期内最近访问返回 UTC ISO 8601 时间点，无记录为 null。无最常访问应用时 topClientId、topClientName 为空字符串。

apps 包含当前时间窗内有记录的应用及目前仍授权但访问为 0 的应用，按 total 降序、clientName 升序、clientId 升序排序。clientId 筛选只影响 summary 和 daily，apps 保留完整列表。撤销后历史访问仍计入，granted 为 false。已删除客户端使用原 clientId 作为名称，iconUrl 为空。数据始终限制到当前会话用户，其他账号的记录不参与任何返回值。

GET /account/grants 的原字段及类型保留，新增 access_count_30d 为过去滚动 30 天的访问次数，缺失为 0。last_accessed_at 为该窗口内最近访问时间，缺失为 null。其余字段仍使用原列表序列化形式。该滚动窗口与 usage 的本地自然日窗口在边界处可能不同。

### GET /admin/analytics/user-heatmap

| 参数 | 取值与默认值 |
| --- | --- |
| mode | calendar（默认）或 weekly |
| metric | active（默认）、new 或 logins |
| range | calendar 支持 12w、26w（默认）、52w，weekly 支持 30d（默认）、90d |
| tz | 默认 UTC |
| refresh | 默认 false，true 跳过本实例缓存重新查询 |

响应包含 mode、metric、range、timezone、generatedAt、summary、thresholds、calendar、weekly。summary 包含 totalUsers、verifiedUsers、todayValue、activeUsers30d、periodTotal、peakValue、peakLabel。totalUsers、verifiedUsers 为全局当前用户量，activeUsers30d 为最近 30 个本地自然日的去重活跃用户数。todayValue 随所选口径变化。

- active 将 LOGIN/SUCCESS 且 actor 非空的审计与 app_access_event 合并，每个桶按用户去重。同一用户的登录、令牌签发、资料读取在同一桶内只计一人。
- new 按 id_user.created_at 统计注册人数。
- logins 将上述成功登录与所有应用访问事件相加。
- periodTotal 是各桶 value 之和。active 的日历模式中同一用户可在不同日期分别计数，weekly 模式在同一星期与小时桶内跨周去重。

calendar 从 today.minusWeeks(weeks - 1) 所在周的周一起补齐至今天，每项含 date、weekday（ISO 1–7）、value、level。weekly 固定返回 168 项，按 weekday 1–7、hour 0–23 排列，每项含 weekday、hour、value、level。另一视图的数组为空。日期缺记录和无活动的时间桶均返回 value=0、level=0。并列峰值取数组中的首项，无活动时 peakValue=0、peakLabel 为空。日历峰值标签为 YYYY-MM-DD，时段峰值标签为“ISO星期 HH:00”，例如“3 14:00”。前端按语言显示星期与日期。

thresholds 为四档正值色阶下限。最大值不超过 4 或全空时返回 [1,2,3,4]。其余情况对非零桶升序排列，第一档下限为 1，其余为 25%、50%、75% 分位点（索引向下取整）。正值取满足下限的最高等级，重复分位点允许跳过中间等级。0 始终为 Level 0。

每实例内存缓存 30 秒，按 mode、metric、range、解析后的时区与当地日期区分，最多 64 项，超额淘汰最早写入项。响应仅包含聚合数值、日期、时区、口径及色阶，不包含用户 ID、邮箱、昵称、密码哈希或其他用户资料。

## 游戏平台 V7

以下路径省略 `/api/v1`。浏览器写操作使用 Session 与 CSRF。仅三条游戏方 POST 使用独立无状态安全链。请求格式、签名、注册和回执示例见[接入指南](GAME_INTEGRATION.md)。

### 游戏目录与玩家

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/games` | 公开 | Query `category`（可选）、`q`（可选，<= 120 字符）、`page=1&size=24`；仅返回 `status in ('ACTIVE', 'MAINTENANCE')` 的游戏（若已登录，同步附带当前用户的 `binding` 游玩摘要与 `recent` 最近游玩列表） | `200 { items, total, page, size, recent }` |
| `GET` | `/games/{slug}` | 公开 | 返回单个已上架/维护中游戏详情（含 `shareEmail`、`confirmExit`、`frameStatus`、`requireVerifiedEmail` 及已登录玩家的 `binding` 状态）；**绝不返回 `providerKey`、`authEndpointUrl`、`platformSecretHash`** | `200 GameDetail` |
| `GET` | `/games/{slug}/media/{kind}` | 公开 | `kind=icon\|cover`；附 `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'`、`Cache-Control: public, max-age=86400` | `200 image/*` 或 `404` |
| `POST` | `/games/{slug}/launch` | 已登录活跃用户 | 校验游戏为 `ACTIVE`（`MAINTENANCE` 返回 `409 GAME_MAINTENANCE`），按 `requireVerifiedEmail` 校验邮箱已验证，限流 `30次/分钟/用户`；创建/复用 `player_open_id`、写 `game_launch_log`、按 Mode A/B 生成启动地址 | `200 LaunchResponse` |
| `POST` | `/games/{slug}/sessions/{launchId}/end` | 已登录活跃用户 | JSON `{ reason?: 'USER_EXIT' \| 'IFRAME_ERROR' \| 'WINDOW_CLOSED' }`；幂等结算 `ended_at` 与 `duration_seconds`（封顶 24 小时防异常值）并累加 `player_game_account.total_play_seconds` | `204` |

游戏列表、最近游玩、详情和管理接口中的 `iconUrl`、`coverUrl` 可直接用作图片地址。上传文件返回带版本号的站内路径，外链返回原始 HTTPS 地址，未设置时省略字段。站内 `/media/{kind}` 只提供上传的图片，外链模式下返回 404。

### 游戏方服务端

| 方法 | 路径（省略 `/api/v1`） | 输入 JSON | 行为与成功响应 |
| --- | --- | --- | --- |
| `POST` | `/games/provider/verify` | `{ "version"?: "1.0" }`（可为空对象） | 校验凭证有效且游戏未被 `DISABLED` → 更新 `provider_verified_at = now()` → 返回 `200 { "ok": true, "platformGameId", "slug", "status", "handshakeStatus", "frameStatus", "verifiedAt", "providerVerifiedAt" }` |
| `POST` | `/games/tickets/exchange` | `{ "ticket": "gt_..." }` | 原子核销 60s 内未使用票据（`UPDATE ... WHERE ticket_hash=? AND used_at IS NULL AND expires_at>now() AND game_id=?`）；标记 `player_game_account.status='BOUND'` 与 `provisioned_at` → 返回 `200 PlayerProfile`（`openId`, `nickname`, `avatar`, `locale`, `isNewPlayer`, 可选 `email`, `emailVerified`） |
| `POST` | `/games/players/ack` | `{ "openId": "pg_...", "providerPlayerId": "..." }` | 可选回执：Mode B 下游戏方自动注册完成后回传游戏内 UID，绑定到 `player_game_account.provider_player_id` |

### 管理后台

| 方法 | 路径（省略 `/api/v1`） | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- |
| `GET` | `/admin/games/docs-meta` | 返回接入文档所需的实时平台元数据：`{ issuer, origin, verifyEndpoint, exchangeEndpoint, ackEndpoint, ticketTtlSeconds, games }`（`games` 仅含脱敏参数 `id/slug/nameZh/nameEn/platformGameId/authMode/ticketParam/launchUrl/shareEmail`，**严禁包含 `providerKey` 或 `platformSecret`**） | `200 GameDocsMeta` |
| `GET` | `/admin/games` | Query `page=1&size=20&status=ALL\|DRAFT\|PENDING_VERIFY\|ACTIVE\|MAINTENANCE\|DISABLED&q=` | `200 { items, total, page, size }` |
| `GET` | `/admin/games/{id}` | 获取后台完整配置（`providerKey` 脱敏为 `hasProviderKey` + `providerKeyMask` 末 4 位） | `200 AdminGameDetail` |
| `POST` | `/admin/games` | 创建游戏（需 `confirmed: true`），生成 `platformGameId` 与一次性 `platformSecret`，加密写入 `providerKey`，初始状态为 `PENDING_VERIFY`（或 `DRAFT`） | `201 { game, platformSecret }` |
| `PUT` | `/admin/games/{id}` | 编辑游戏（需 `confirmed: true`）；`providerKey` 留空保持原密钥不变；修改 `launchUrl` / `authEndpointUrl` / `authMode` / `providerKey` 时自动将 `handshake_status` 重置为 `UNVERIFIED`（已上架游戏需降为 `PENDING_VERIFY` 或提示重验） | `200 AdminGameDetail` |
| `POST` | `/admin/games/{id}/secret` | `{ confirmed: true }` 轮换 `platformSecret` 并清空 `provider_verified_at` | `200 { platformSecret }` |
| `POST` | `/admin/games/{id}/verify` | 实时检测：`launchUrl` 可达性与 `X-Frame-Options` / `CSP frame-ancestors` + （如已配置 `authEndpointUrl`）签名发送 `HANDSHAKE`；更新 `frame_status`、`handshake_status`、`verified_at`、`last_check_error` | `200 VerifyResult` |
| `PATCH` | `/admin/games/{id}/status` | `{ status: 'ACTIVE' \| 'MAINTENANCE' \| 'DISABLED' \| 'DRAFT', confirmed: true }`；两种模式均须内嵌 ALLOWED、握手 READY 且游戏方已认证。Mode B 以入口可达代替签名握手，未通过返回 409。 | `200 AdminGameDetail` |
| `POST` | `/admin/games/{id}/media/{kind}` | `multipart/form-data` 字段 `file`；`icon` 限 `256 KB`（`16..1024px`），`cover` 限 `2 MB`（`320..2560px`），均复用 `SafeImageValidator` | `200 AdminGameDetail` |
| `DELETE` | `/admin/games/{id}/media/{kind}?confirmed=true` | 移除游戏图标或封面 | `204` |
| `DELETE` | `/admin/games/{id}?confirmed=true` | 仅允许删除非 `ACTIVE` 游戏（或先下架） | `204` |

游戏专属头像地址为 GET /avatar/{playerOpenId}。两种模式默认都不共享邮箱。游戏方请求使用 Basic，或 X-Linyan-Game-Id 与 X-Linyan-Platform-Secret。每个游戏、每个 IP 独立限流，认证每分钟 30 次，核销、回执各 300 次。回执成功返回 200 和 ok=true。缓存只适用于公开媒体，管理员预览使用 no-store。

管理写入必须传 confirmed=true，检测使用 JSON，媒体上传使用表单或查询参数，删除使用查询参数。创建、编辑字段包括 slug、nameZh、nameEn、summaryZh、summaryEn、category、sortOrder、featured、iconUrl、coverUrl、launchUrl、authEndpointUrl、authMode、providerKey、ticketParam、oidcClientId、shareEmail、requireVerifiedEmail、confirmExit、allowModals。轮换或接入变更后重新认证。错误码与修复建议见后台接入文档。

创建和编辑时可在 JSON 中分别传入 `iconUrl`、`coverUrl`，例如 `{"iconUrl":"https://cdn.example.com/games/orbit.png","coverUrl":""}`。每项独立处理，省略或 `null` 保留原图，空字符串移除，传入链接替换原图。上传文件会覆盖对应链接。仅改图不影响上架或认证状态。

链接须使用公网 HTTPS 地址，最长 2048 字符，可带查询参数，不接受账号、密码或片段。无效链接返回 `400 GAME_MEDIA_URL_INVALID`，本次游戏配置不会保存。平台校验地址，图片由浏览器直接加载，文件大小和尺寸限制仅适用于上传。
