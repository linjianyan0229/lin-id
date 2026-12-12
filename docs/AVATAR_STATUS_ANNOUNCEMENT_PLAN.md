# 林言 ID（Linyan ID）体验优化计划书：自定义头像、服务状态可视化与系统公告

> **执行说明（给实施 Agent）**：本计划书基于林言 ID 当前已完成的代码库（Java 17 + Spring Boot 3.5.16 + Spring Authorization Server + Spring JDBC + Flyway `V1–V4` + PostgreSQL 17；前端 Vue 3 + Vite + Element Plus + 纯 JavaScript + 曜石青瓷设计系统），增量实现三项平台级体验与运营能力：
> 1. **用户修改个人资料头像**：支持上传/裁切 PNG、JPEG、WebP 自定义头像并一键恢复默认曜石青瓷 SVG 头像，自动同步全站与 OIDC `picture` 声明。
> 2. **服务状态可视化页面（`/status`）**：提供公开可访问的服务运行看板，基于真实后端定时探针与 PostgreSQL 历史采样，展示五大子系统健康度、分段可用率状态条与响应延迟可视化曲线（零假数据、不泄露内部运维细节）。
> 3. **双语系统公告功能（`/admin/announcements` + 全站公告条）**：支持管理员在后台创建、定时上下线、置顶、分级与定向投放中/英文公告，并在登录页、工作台与服务状态页按策略自动展示。
>
> **强制红线**：严禁修改已执行的 Flyway `V1–V4` 迁移；前端严禁 `.ts`/`.tsx`、严禁 `v-html`（公告正文一律纯文本分段渲染）、严禁原生 `<select>`；严禁破坏既有 P0/P1 后端测试与 Playwright E2E 回归（特别是 `/admin/applications` 页面主体不得增加第二个 `combobox`，且无生效公告时公告条不占位渲染）。

---

## 1. 总体架构与模块联动

```mermaid
flowchart TB
    subgraph FE["Vue 3 前端（纯 JS · 曜石青瓷设计系统）"]
        Profile["/account/profile → AccountProfile.vue（头像上传/正方形裁切/恢复默认）"]
        StatusPage["/status → StatusView.vue（可用率竖条 + 纯 SVG 延迟趋势图）"]
        AnnBar["common/LAnnouncementBar.vue（挂载于 Auth / Workspace / Status）"]
        AdminAnn["/admin/announcements → AdminAnnouncementsPanel.vue + Dialog"]
    end

    subgraph BE["Spring Boot 模块化单体"]
        ImgVal["common/SafeImageValidator.java（复用魔数 + 尺寸校验）"]
        AvatarSvc["account/AvatarService.java + AccountController（/account/avatar & /avatar/{id}）"]
        StatusSvc["status/ServiceStatusService.java（60s 定时探针）+ StatusController"]
        AnnSvc["announcement/AnnouncementService.java + AnnouncementController + AdminAnnouncementController"]
    end

    subgraph DB["PostgreSQL 17 (Flyway V5)"]
        AvatarTbl["user_avatar（二进制头像 + 内容类型 + 更新时间）"]
        StatusTbl["service_status_sample（历史探针采样，保留 30 天）"]
        AnnTbl["announcement（中英双语、分级、投放位、定时时间窗）"]
    end

    Profile --> AvatarSvc --> ImgVal
    AvatarSvc --> AvatarTbl
    StatusPage --> StatusSvc --> StatusTbl
    StatusSvc --> AnnSvc
    AnnBar --> AnnSvc --> AnnTbl
    AdminAnn --> AnnSvc
```

---

## 2. 数据库增量迁移设计（Flyway `V5`）

**文件路径**：新建 `server/src/main/resources/db/migration/V5__avatar_status_announcements.sql`。

```sql
-- V5: 用户自定义头像、服务状态历史采样、双语系统公告
create table user_avatar (
  user_id varchar(36) primary key references id_user(id) on delete cascade,
  avatar_bytes bytea not null,
  content_type varchar(40) not null,
  updated_at timestamptz not null default now()
);

create table service_status_sample (
  id bigserial primary key,
  sampled_at timestamptz not null default now(),
  overall_status varchar(20) not null check (overall_status in ('OPERATIONAL', 'DEGRADED', 'OUTAGE')),
  db_status varchar(20) not null,
  db_latency_ms int not null,
  auth_status varchar(20) not null,
  oidc_status varchar(20) not null,
  mail_status varchar(20) not null,
  turnstile_status varchar(20) not null
);

create index idx_status_sample_time
  on service_status_sample(sampled_at desc);

create table announcement (
  id varchar(36) primary key,
  title_zh varchar(160) not null,
  title_en varchar(160) not null,
  content_zh text not null,
  content_en text not null,
  level varchar(20) not null default 'INFO'
    check (level in ('INFO', 'WARNING', 'MAINTENANCE', 'CRITICAL')),
  placement varchar(20) not null default 'ALL'
    check (placement in ('ALL', 'AUTH', 'WORKSPACE', 'STATUS')),
  pinned boolean not null default false,
  dismissible boolean not null default true,
  active boolean not null default true,
  starts_at timestamptz,
  ends_at timestamptz,
  created_by varchar(36) references id_user(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index idx_announcement_active_window
  on announcement(active, pinned desc, updated_at desc);
```

> **设计说明**：
> - 将用户头像二进制独立建表 `user_avatar`，避免频繁查询 `id_user` 时扫描大字段；`Accounts.get(id)` 仅 `LEFT JOIN` 取 `updated_at` 生成版本号 URL。
> - `service_status_sample` 仅存枚举状态与整数延迟，每分钟 1 条，30 天约 43,200 行（< 5 MB），由 `ExpiredRecords.java` 按 30 天滚动清理。

---

## 3. REST API 契约规范（全部位于 `/api/v1`）

### 3.1 用户自定义头像接口

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- | --- |
| `POST` | `/account/avatar` | 已登录活跃用户 | `multipart/form-data`，字段 `file`（PNG/JPEG/WebP，`<= 5 MB`，`16..4096px`）；每用户限流 `20次/小时` | `200` 最新用户对象（含带 `?v=` 的 `avatar` 与 `hasCustomAvatar: true`） |
| `DELETE` | `/account/avatar` | 已登录活跃用户 | 删除自定义头像，恢复默认曜石青瓷 SVG 头像 | `200` 最新用户对象（`hasCustomAvatar: false`） |
| `GET` | `/avatar/{id}` | 公开 | 存在自定义头像返回其二进制流，否则回退默认曜石青瓷 SVG；均附 `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'`、`Cache-Control: public, max-age=86400` | `200 image/*` 或 `404` |

### 3.2 服务状态可视化接口

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/status` | 公开 | Query `range=24h\|7d`（默认 `24h`）；内存缓存 15 秒防刷；严禁暴露内网地址、配置凭据或异常堆栈 | `200 StatusOverview`（见下方结构） |
| `POST` | `/admin/status/check` | `ROLE_ADMIN` | 立即执行一次实时探针并落库（限流 `10次/5分钟`），刷新缓存 | `200 StatusOverview` |

**`StatusOverview` 响应结构**：
```json
{
  "overallStatus": "OPERATIONAL",
  "checkedAt": "2026-12-12T06:00:00Z",
  "range": "24h",
  "uptimePercent": 100.0,
  "components": [
    {
      "key": "database",
      "status": "OPERATIONAL",
      "latencyMs": 3,
      "uptimePercent": 100.0,
      "bars": [
        { "start": "2026-12-11T06:00:00Z", "end": "2026-12-11T06:30:00Z", "status": "OPERATIONAL", "avgLatencyMs": 4, "samples": 30 }
      ]
    },
    { "key": "authentication", "status": "OPERATIONAL", "uptimePercent": 100.0, "bars": [] },
    { "key": "oidc", "status": "OPERATIONAL", "uptimePercent": 100.0, "bars": [] },
    { "key": "mail", "status": "OPERATIONAL", "uptimePercent": 100.0, "bars": [] },
    { "key": "turnstile", "status": "NOT_CONFIGURED", "uptimePercent": null, "bars": [] }
  ],
  "latencySeries": [
    { "at": "2026-12-12T05:30:00Z", "ms": 3 }
  ],
  "latencySummary": { "currentMs": 3, "p50Ms": 4, "p95Ms": 9 }
}
```
> **诚实采样原则**：无采样数据的历史分桶 `status` 必须返回 `"NO_DATA"`（前端渲染为中性浅灰格子），严禁把未开机时段伪造为 `OPERATIONAL`！`turnstile` 未启用时返回 `"NOT_CONFIGURED"`，不计入故障降级。

### 3.3 公告接口

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | 输入 / 行为 | 成功响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/announcements` | 公开 | Query `placement=ALL\|AUTH\|WORKSPACE\|STATUS`（默认 `ALL`）；返回当前已启用且处于生效时间窗的公告（最多 20 条，按 `pinned desc, created_at desc` 排序） | `200 AnnouncementView[]` |
| `GET` | `/admin/announcements` | `ROLE_ADMIN` | Query `page=1&size=20&filter=ALL\|LIVE\|SCHEDULED\|EXPIRED\|DISABLED` | `200 { items, total, page, size }` |
| `POST` | `/admin/announcements` | `ROLE_ADMIN` | JSON `{ titleZh, titleEn, contentZh, contentEn, level, placement, pinned, dismissible, active, startsAt?, endsAt?, confirmed: true }`（允许只填中文或英文，后端自动镜像兜底另一语言） | `201 AnnouncementView` |
| `PUT` | `/admin/announcements/{id}` | `ROLE_ADMIN` | 同上（需 `confirmed: true`），更新 `updated_at`（使已关闭该公告的用户可重新看到重要更新） | `200 AnnouncementView` |
| `PATCH` | `/admin/announcements/{id}/status` | `ROLE_ADMIN` | JSON `{ active: boolean, confirmed: true }` | `204` |
| `DELETE` | `/admin/announcements/{id}?confirmed=true` | `ROLE_ADMIN` | 删除公告（Query `confirmed=true`） | `204` |

### 3.4 新增稳定错误码与审计事件

- **新增错误码**：
  - `AVATAR_INVALID`（`400`）：仅支持有效的 PNG、JPEG 或 WebP 图片（16×16 至 4096×4096）
  - `AVATAR_TOO_LARGE`（`400`）：头像文件大小不能超过 5 MB
  - `ANNOUNCEMENT_WINDOW_INVALID`（`400`）：公告结束时间必须晚于开始时间
- **新增审计事件**：
  - `AVATAR_UPDATED`、`AVATAR_RESET`、`STATUS_CHECKED`、`ANNOUNCEMENT_CREATED`、`ANNOUNCEMENT_UPDATED`、`ANNOUNCEMENT_STATUS`、`ANNOUNCEMENT_DELETED`

---

## 4. 分阶段详细实施路线图（Agent 执行手册）

### Stage 1：数据库迁移（`V5`）与公共安全图片校验抽取

**目标**：建立 `V5` 迁移，抽取公共图片校验工具供应用图标与用户头像复用，避免重复维护二进制魔数逻辑。

#### 精确文件清单与改法
1. **新建 `server/src/main/resources/db/migration/V5__avatar_status_announcements.sql`**：按第 2 节完整建表与建索引。
2. **新建 `server/src/main/java/com/linyan/id/common/SafeImageValidator.java`**：
   - 将 [`AppIconService.java`](../server/src/main/java/com/linyan/id/applications/AppIconService.java) 中的 PNG / JPEG / WebP 魔数嗅探、WebP 容器完整性校验与 `ImageIO` 解码尺寸校验抽离为可配置参数方法：
     `ValidatedImage validate(MultipartFile file, int maxBytes, int minDim, int maxDim, String invalidCode, String tooLargeCode)`。
   - 重构 `AppIconService.java` 直接委托调用 `SafeImageValidator`（保持既有 `256 KB` 与 `ICON_INVALID` / `ICON_TOO_LARGE` 错误码 100% 不变）。
3. **更新 `server/src/main/resources/application.yml` 与 `server/src/main/java/com/linyan/id/common/ApiErrors.java`**：
   - 将 `spring.servlet.multipart.max-file-size` 调整为 `6MB`、`max-request-size` 调整为 `8MB`（为 `5 MB` 头像上传与 multipart 边界预留余量，确保 5~6 MB 文件能进入 `AvatarService` 返回精确的 `AVATAR_TOO_LARGE`，同时 `AppIconService` 仍通过 `SafeImageValidator` 严格保持 `256 KB` 上限）。
   - 更新 `ApiErrors.uploadTooLarge(MaxUploadSizeExceededException, HttpServletRequest)`：当 `req.getRequestURI()` 包含 `/account/avatar` 时返回 `400 AVATAR_TOO_LARGE`，其余路径（如应用图标）仍返回 `400 ICON_TOO_LARGE`，避免超大文件（>6 MB）上传头像时误报 `ICON_TOO_LARGE`。

---

### Stage 2：用户自定义头像后端能力 + 全站/OIDC 实时联动

**目标**：实现头像上传、删除、安全响应头读取，并打通 `Accounts` 与 OIDC `picture` 实时版本更新。

#### 精确文件清单与改法
1. **新建 `server/src/main/java/com/linyan/id/account/AvatarService.java`**：
   - 常量：`MAX_BYTES = 5 * 1024 * 1024`（5 MB），`MIN_DIMENSION = 16`，`MAX_DIMENSION = 4096`。
   - `upload(String userId, MultipartFile file)`：调用 `SafeImageValidator.validate(file, MAX_BYTES, 16, 4096, "AVATAR_INVALID", "AVATAR_TOO_LARGE")` → `insert into user_avatar(...) on conflict (user_id) do update set ...` → 写审计 `AVATAR_UPDATED`。
   - `reset(String userId)`：`delete from user_avatar where user_id=?` → 写审计 `AVATAR_RESET`。
   - `load(String userId)`：返回 `Optional<AvatarData(byte[] bytes, String contentType, Instant updatedAt)>`。
2. **编辑 `server/src/main/java/com/linyan/id/account/Accounts.java`**：
   - `get(String id)` 查询改为 `LEFT JOIN user_avatar a on a.user_id = u.id`（仅取 `a.updated_at`，**绝不查询 `a.avatar_bytes`**）：
     - 若 `a.updated_at != null`：`avatar = "/api/v1/avatar/" + id + "?v=" + ts.getTime()`，`hasCustomAvatar = true`；
     - 否则：`avatar = "/api/v1/avatar/" + id`，`hasCustomAvatar = false`。
3. **编辑 `server/src/main/java/com/linyan/id/account/AccountController.java`**：
   - 新增 `POST /api/v1/account/avatar`：检查 `accounts.requireActive(p.getName(), false)` + 限流 `limits.hit("avatar:" + p.getName(), 20, 3600)` → `avatars.upload(p.getName(), file)` → 返回 `accounts.get(p.getName())`。
   - 新增 `DELETE /api/v1/account/avatar`：检查 `accounts.requireActive(p.getName(), false)` → `avatars.reset(p.getName())` → 返回 `accounts.get(p.getName())`。
   - 升级 `GET /api/v1/avatar/{id}`：先查 `avatars.load(id)`，命中则返回真实图片字节流 + 对应 `MediaType`，未命中则回退现有曜石青瓷 SVG；**两种分支均统一附加** `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'` 与 `CacheControl.maxAge(Duration.ofDays(1)).cachePublic()`。
4. **编辑 `server/src/main/java/com/linyan/id/authentication/SecurityConfig.java`**：
   - 在 `oidc().userInfoEndpoint().userInfoMapper(...)` 中，将 `picture` 改为动态拼接 `AuthorizationServerContextHolder.getContext().getIssuer() + user.get("avatar")`（若不可用则回退 token claim），确保用户换头像后 OIDC `/userinfo` 立即反映最新头像 URL。

---

### Stage 3：服务状态真实探针引擎与公告后端服务

**目标**：落地定时状态采样、延迟聚合、管理员实时探针与完整公告 CRUD。

#### 精确文件清单与改法
1. **新建 `server/src/main/java/com/linyan/id/status/ServiceStatusService.java`**：
   - 依赖：`JdbcTemplate db`、`SigningKeys.Ring ring`、`SystemSettingsService settings`、`JavaMailSender defaultSender`（或从 `MailService` 读取当前生效的 SMTP 主机/端口配置）。
   - **探针逻辑 `probeAndRecord()`**：
     - **database**：计时执行 `SELECT 1`，异常 → `OUTAGE`，`>= 500ms` → `DEGRADED`，否则 `OPERATIONAL`。
     - **authentication**：验证 `select count(*) from spring_session where expiry_time > 0 limit 1`（轻量存在检查），异常 → `OUTAGE`。
     - **oidc**：验证 `ring.active() != null && !ring.published().getKeys().isEmpty()` 且客户端表可读，异常 → `OUTAGE`。
     - **mail**：提取当前生效 SMTP 的 `host` 与 `port`（数据库开启用数据库值，否则用环境变量值）；使用 `new Socket()` `connect(new InetSocketAddress(host, port), 2000)` 做轻量 TCP 探活（不发信！），连不通 → `DEGRADED`；连通且近 15 分钟无连续 `MAIL_FAILED` → `OPERATIONAL`。
     - **turnstile**：若 `!settings.turnstile().enabled()` → `NOT_CONFIGURED`；否则看近 15 分钟内是否存在 `CAPTCHA_UNAVAILABLE` 异常或返回 `OPERATIONAL`。
     - **overallStatus**：`database` / `authentication` / `oidc` 任一 `OUTAGE` → `OUTAGE`；否则任一子系统 `DEGRADED` → `DEGRADED`；其余 → `OPERATIONAL`。
     - 写入 `service_status_sample` 并刷新 15 秒内存快照缓存。
   - **触发时机**：
     - `@EventListener(ApplicationReadyEvent.class)` 启动就绪立即采样一次（`try/catch` 不阻断启动）；
     - `@Scheduled(fixedDelayString = "${id.status.probe-interval-ms:60000}")` 定时采样（可在测试 profile 关闭定时干扰，或设长间隔）。
   - **聚合查询 `overview(String range)`**：
     - `24h` 按 48 个 30 分钟桶聚合；`7d` 按 28 个 6 小时桶聚合；
     - 每个桶内最差状态作为该桶状态（`OUTAGE > DEGRADED > OPERATIONAL`），无样本记为 `NO_DATA`；
     - 计算非 `NO_DATA` 样本中的 `OPERATIONAL` 占比作为 `uptimePercent`（保留 2 位小数）；
     - 采样至多 60 个均匀时间点构建 `latencySeries` 与 `p50Ms` / `p95Ms` / `currentMs`。
2. **更新 `server/src/main/java/com/linyan/id/notification/ExpiredRecords.java`**：
   - 在现有每小时清理任务中新增：`delete from service_status_sample where sampled_at < now() - interval '30 days'`。
3. **新建 `server/src/main/java/com/linyan/id/status/StatusController.java`**：
   - `GET /api/v1/status`（公开）
   - `POST /api/v1/admin/status/check`（`ROLE_ADMIN`，自动受 `/api/v1/admin/**` 保护，限流 10 次 / 5 分钟，写审计 `STATUS_CHECKED`）。
4. **新建公告模块 `server/src/main/java/com/linyan/id/announcement/`**：
   - `AnnouncementService.java`：
     - `listActive(String placement)`：查询 `active=true` 且在时间窗内且 `(placement='ALL' or placement=?)`，限制 20 条。
     - `listAdmin(String filter, int page, int size)`：支持 `ALL` / `LIVE` / `SCHEDULED` / `EXPIRED` / `DISABLED` 分页筛选。
     - `create` / `update` / `setStatus` / `delete`：校验至少填一种语言的标题与正文（空白语言自动镜像另一语言）、`level` 与 `placement` 枚举白名单、时间窗合法性（`startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)` 抛 `400 ANNOUNCEMENT_WINDOW_INVALID`），逐项记录审计日志。
   - `AnnouncementController.java`：提供公开 `GET /api/v1/announcements` 与管理端 `/api/v1/admin/announcements/**`（要求 `confirmed == true`）。

---

### Stage 4：前端个人资料头像编辑升级

**目标**：让用户在 `/account/profile` 流畅地上传、正方形居中裁切预览、保存及恢复默认头像，并确保全站头像比例规范。

#### 精确文件清单与改法
1. **重构 [`src/components/account/AccountProfile.vue`](../src/components/account/AccountProfile.vue)**：
   - 将顶部 `.ly-profile-preview` 升级为**交互式头像管理区**：
     - 展示 72×72 圆角头像（`object-fit: cover`），右侧呈现当前昵称、邮箱、支持格式与大小提示（`PNG / JPEG / WebP，≤ 5 MB`）。
     - 操作按钮组：
       - 「上传头像」按钮（触发隐藏 `<input type="file" accept="image/png,image/jpeg,image/webp">`）；
       - 仅当 `user.hasCustomAvatar` 为真时显示「恢复默认头像」次级按钮（经 `confirmAction` 确认后调 `DELETE /api/v1/account/avatar`）。
     - **轻量无依赖客户端居中正方形裁切**：选择文件后前端先校验原始文件大小（`<= 5 MB`，超限直接给出友好提示），随后在浏览器通过原生 `<canvas>` 居中裁切为正方形（最大边缩放到 `512×512` 保证高分屏清晰度并控制体积；若用户选的是已合规正方形小图或 `<canvas>` 导出失败则自动降级传原文件，后端同样放行至 `5 MB` 与 `4096px`），先展示即时预览与「确认上传 / 取消」操作，上传成功后直接用接口返回的最新用户对象覆盖 `auth.user`——侧栏与概览页头像立刻同步刷新！
2. **全站头像 `object-fit: cover` 补齐**：
   - 检查 `WorkspaceLayout.vue`（`.ly-sidebar-user img`）、`AccountOverview.vue`、`ConsentView.vue`、`AdminUsersPanel.vue` 中的用户头像 `<img>`，统一确保带有 `object-fit: cover; background: var(--ly-bg-subtle);`，避免任何头像变形。

---

### Stage 5：前端服务状态可视化页面（`/status`）

**目标**：打造符合「曜石青瓷 · 建筑秩序」美学的公开服务状态可视化页面，完全无第三方重型图表库。

#### 精确文件清单与改法
1. **路由与入口更新**：
   - 编辑 [`src/router/index.js`](../src/router/index.js)：新增公开路由 `{ path: '/status', component: () => import('../views/StatusView.vue'), meta: { titleKey: 'page.status', layout: 'centered', wide: true } }`（注意必须放在 `/:pathMatch(.*)*` 之前！）。
   - 编辑 [`src/layouts/CenteredLayout.vue`](../src/layouts/CenteredLayout.vue) 与 `src/assets/styles/layouts.css`：当 `route.meta.wide` 为真时，`.ly-centered-content` 放宽为 `max-width: 960px`（保持 `/consent` 与 `/missing` 仍为 `500px` 精致居中卡片）。
   - 在 `AuthLayout.vue` 底部版权行旁与 `WorkspaceLayout.vue` 侧栏底部导航区域增加轻量「服务状态」`<router-link to="/status">` 入口（图标 `<DataLine />` 或 `<Monitor />`，不影响既有导航 E2E）。
2. **新建 `src/components/status/StatusUptimeBars.vue`**：
   - 接收 `bars` 数组，使用 CSS Grid（`grid-template-columns: repeat(var(--bar-count), minmax(0, 1fr))`）绘制等宽圆角竖条：
     - `OPERATIONAL` → `var(--ly-success)`
     - `DEGRADED` → `var(--ly-warning)`
     - `OUTAGE` → `var(--ly-danger)`
     - `NO_DATA` → `var(--ly-border-subtle)`
   - 使用 Element Plus `<el-tooltip>`（`popper-class="linyan-popper"`）或原生聚焦提示卡片，悬停/键盘聚焦任意竖条显示起止时间、状态、样本数与平均延迟（`tabular-nums`）；手机 `390px` 下自动紧凑间距确保零横向溢出。
3. **新建 `src/components/status/StatusLatencyChart.vue`**：
   - 纯 Vue `<svg viewBox="0 0 640 180">` 绘制平滑/折线响应延迟曲线 + 青瓷线性渐变面积填充 + 水平虚线网格参考线 + 交互式数据点悬停读数；
   - 顶部展示 3 个真实指标胶囊（当前延迟 / P50 / P95，`ms` 等宽字体）；无数据时展示 `LEmptyState`。
4. **新建 `src/views/StatusView.vue`**：
   - 顶部 **Hero 状态总览卡**：大号脉冲呼吸灯状态徽章（`全部核心服务运行正常` / `部分服务降级` / `服务异常`）+ 唯一 `<h1>` + 全局可用率百分比 + 最近采样时间 + `24 小时` / `7 天` 切换胶囊 + 手动刷新按钮（管理员额外显示「立即执行探针」按钮调用 `POST /api/v1/admin/status/check`）。
   - 自动嵌入 `<LAnnouncementBar placement="STATUS" expanded />` 展示当前维护/异常通告。
   - **子系统状态列表卡**（`LSectionCard`）：逐项渲染 `database`、`authentication`、`oidc`、`mail`、`turnstile` 五大组件的当前 `LStatusBadge`、可用率及 `<StatusUptimeBars />`。
   - **数据库探针延迟趋势卡**：渲染 `<StatusLatencyChart />`。

---

### Stage 6：前端公告展示组件、管理后台「公告管理」与上轮微调收尾

**目标**：全站接入双语公告条、新增 `/admin/announcements` 管理页面，并顺带收尾上一轮实机巡检发现的 4 个小细节。

#### 精确文件清单与改法
1. **新建 `src/components/common/LAnnouncementBar.vue`**：
   - Props：`placement`（`'AUTH' | 'WORKSPACE' | 'STATUS'`）、`expanded`（Boolean，状态页默认展开完整正文）。
   - 挂载时调用 `GET /api/v1/announcements?placement=...`（带轻量化会话内存缓存，切页不反复闪烁），过滤掉已在 `localStorage['linyan-dismissed-announcements']` 记录的 `id + ':' + updatedAt`（仅针对 `dismissible: true` 的公告）。
   - **无有效公告时不渲染任何 DOM 节点**（`v-if="visibleItems.length"`）。
   - 视觉样式：按 `level`（`INFO`/`WARNING`/`MAINTENANCE`/`CRITICAL`）呈现 1px 语义描边柔和条 + 语义图标 + 置顶微标 + 按当前 `locale` 取 `titleZh`/`titleEn`；点击「查看详情」弹出精致 `linyan-dialog` 展示完整纯文本分段内容（`white-space: pre-line`，**绝不使用 `v-html`**）；支持关闭可忽略公告。
   - 将 `<LAnnouncementBar placement="AUTH" />` 轻巧嵌入 `AuthLayout.vue`（表单上方）；将 `<LAnnouncementBar placement="WORKSPACE" />` 嵌入 `WorkspaceLayout.vue`（主内容顶部）。
2. **新增管理后台「公告管理」（`/admin/announcements`）**：
   - 编辑 [`src/router/index.js`](../src/router/index.js)：管理路由扩展为 `/admin/:section(users|applications|audit|announcements|settings)`。
   - 编辑 [`src/layouts/WorkspaceLayout.vue`](../src/layouts/WorkspaceLayout.vue)：`adminLinks` 增加 `{ key: 'announcements', to: '/admin/announcements', icon: Bell }`。
   - 编辑 `src/views/AdminView.vue`：支持 `section === 'announcements'`，接入分页与筛选加载 `/api/v1/admin/announcements`，渲染 `<AdminAnnouncementsPanel />`。
   - 新建 `src/components/admin/AdminAnnouncementsPanel.vue`：
     - 页头右侧「发布公告」主按钮 + 状态筛选胶囊（全部 / 生效中 / 待发布 / 已过期 / 已下线，**使用按钮组而非 `LSelect`** 保持表格清爽）；
     - 表格（总宽严格 `<= 820px`，确保 `1280px` 桌面零横向滚动条）：标题（含置顶标记与级别 `LStatusBadge`）、投放位置、生效时间窗、运行状态、操作（编辑、上线/下线、删除）。
   - 新建 `src/components/admin/AdminAnnouncementDialog.vue`：
     - `class="linyan-dialog"`，弹窗体设 `max-height: min(72vh, 680px); overflow-y: auto;`；
     - 中文 / 英文双语表单 Tab（标题 + 多行正文，允许只填一种语言）；
     - 公告级别 `<LSelect>` + 投放位置 `<LSelect>`；
     - 置顶 / 允许关闭 / 立即启用开关；
     - 可选开始与结束时间（`<el-date-picker type="datetime" value-format="YYYY-MM-DDTHH:mm:ss[Z]" />`，确保随 `elementLocale` 与 `dayjs` 双语同步）；
     - 实时预览条 + 琥珀确认条 + 保存按钮。
3. **顺带收尾上轮实机巡检的 4 个微小体验项**：
   - `src/components/account/AccountAppDialog.vue`：将 `delivered.value = null` 移到 `<el-dialog @closed>` 回调中，消除点「完成」关闭凭据弹窗时闪回表单的 1 帧闪烁；弹窗内容区增加 `max-height: min(72vh, 680px); overflow-y: auto;`。
   - `src/components/admin/AdminApplicationsPanel.vue` & `src/components/admin/admin.css`：将应用表总宽度收窄约 `30px`（`<= 820px`），消除 `1280px` 桌面端底部的 29px 轻微滚动条。
   - `src/locales/zh-CN.js`：统一去掉概览页「应用对接」快捷操作副标题末尾多余句号 `。`。

---

### Stage 7：双语词条、文档同步与全量自动化测试验收

1. **双语词条同步更新**：
   - 同步补齐 `src/locales/zh-CN.js` 与 `src/locales/en-US.js` 中 `page.status`、`avatar.*`、`status.*`、`announcements.*`、`admin.announcements*`、以及第 3.4 节全部新增 `errors.*` 与 `events.*` 词条，保证两份文件 Key 100% 对称且不改动任何既有 E2E 关键文案。
2. **文档更新**：
   - 同步更新 `docs/API.md`（补充头像、服务状态与公告接口）与 `docs/RUNBOOK.md`（说明状态采样保留策略、脱敏原则，以及反向代理如 Nginx 需配置 `client_max_body_size 10m;` 以支持 5 MB 头像上传）。
3. **新增后端集成测试**（`server/src/test/java/com/linyan/id/AvatarStatusAnnouncementTest.java`）：
   - **自定义头像**：上传合法 PNG 成功且 `GET /api/v1/avatar/{id}` 返回 `image/png` + `nosniff` + `CSP`，`GET /api/v1/auth/me` 返回带 `?v=` 的 `avatar` 和 `hasCustomAvatar: true`；伪装 SVG/文本返回 `400 AVATAR_INVALID`；超 `5 MB`（如 `5 * 1024 * 1024 + 1` 字节）返回 `400 AVATAR_TOO_LARGE`；`DELETE /api/v1/account/avatar` 后恢复默认 SVG 头像。
   - **服务状态**：启动采样落库后 `GET /api/v1/status?range=24h` 返回 `200`、包含 5 个组件与合法 `uptimePercent`，且响应体绝不含数据库密码、SMTP 凭据或异常堆栈；普通用户调用 `POST /api/v1/admin/status/check` 返回 `403`，管理员调用返回 `200` 并新增一条采样。
   - **公告系统**：普通用户调用管理端公告接口返回 `403`；管理员创建含生效时间窗的公告、未到开始时间或已过期/下线时公开 `GET /api/v1/announcements` 不可见、生效期间按 `placement` 精准返回且置顶优先；结束时间早于开始时间返回 `400 ANNOUNCEMENT_WINDOW_INVALID`。
4. **新增 Playwright E2E 测试**（`tests/p2-optimization.spec.js`，**不破坏既有 `tests/p0.spec.js` 与 `p1` 测试**）：
   - 覆盖 `/account/profile` 上传真实 PNG 头像 → 侧栏与个人资料即时刷新 → 恢复默认 SVG 头像；
   - 覆盖 `/status` 在中/英文 × 浅/深色 × 390px 手机 / 1280px 桌面下的渲染、时间范围切换、延迟图与零横向溢出；
   - 覆盖 `/admin/announcements` 创建公告 → 验证 `/account` 与 `/status` 展示公告条、点击关闭持久化隐藏 → 后台下线/删除公告后前台消失；验证 `/admin/announcements` 在 390px 手机与 1280px 桌面下零横向溢出。

---

## 5. 最终验收检查清单（必跑命令）

```powershell
# 1. 前端静态检查（零错误、零 v-html、零 .ts 文件）与生产构建
npm run lint
npm run build

# 2. 后端全量编译与集成测试（需先启动 npm run dev:services）
./server/mvnw.ps1 -q verify

# 3. 独立测试库全量 Playwright E2E 回归（既有 P0/P1 + 新增 P2 全部通过）
npm run e2e:services
npm run test:e2e
```
