# 林言 ID（Linyan ID）数据可视化计划书：授权应用访问频率统计图与管理员用户量热力图

> **执行说明（给实施 Agent）**：本计划书基于林言 ID 当前已完成的代码库（Java 17 + Spring Boot 3.5.16 + Spring Authorization Server + Spring JDBC + Flyway `V1–V5` + PostgreSQL 17；前端 Vue 3 + Vite 7 + Element Plus + 纯 JavaScript + 曜石青瓷设计系统），增量实现两项数据洞察与可视化能力：
> 1. **用户侧 — 授权应用访问频率统计图（`/account/grants`）**：基于真实 OIDC 令牌签发（`TOKEN_ISSUED`）与资料读取（`USERINFO`）事件落库统计，在用户「授权应用」页提供按日访问频率交互式统计图、时间范围与单应用联动筛选、以及各授权应用访问占比排行与单卡统计摘要。
> 2. **管理员侧 — 用户量热力图（`/admin/users`）**：在管理后台「用户管理」页顶部嵌入管理员专属用户量热力图看板，基于真实 `id_user`、`audit_event` 与 `app_access_event` 数据，支持 **日历热力图（12 周 / 26 周 / 52 周）** 与 **7×24 时段热力矩阵（30 天 / 90 天）** 双视图，以及 **日活用户（DAU）/ 新增注册 / 登录与授权总次数** 三口径切换。
>
> **强制红线**：
> - 严禁修改已执行的 Flyway `V1–V5` 迁移，新表与新索引必须写入 `V6__analytics_charts.sql`；
> - 前端严禁 `.ts`/`.tsx`、严禁 `v-html`、严禁原生 `<select>`、**严禁引入重型第三方图表库（如 ECharts / Chart.js）**，全部图表沿用 `StatusLatencyChart.vue` 的纯 Vue + SVG / CSS Grid 架构，严格适配浅色/深色主题与中/英双语；
> - **诚实数据原则**：零记录时段必须如实渲染为 `0`（Level 0 浅底色）或 `LEmptyState`，严禁伪造任何演示或兜底数据；
> - **不破坏既有回归测试**：`GET /api/v1/account/grants` 与 `GET /api/v1/admin/users` 保持 100% 向后兼容；`/account/grants` 与 `/admin/users` 在 `390×844`、`768×1024`、`1280×900` 视口下必须**零整页横向溢出**（热力图宽矩阵必须在卡片内部独立滚动），且 `/account/grants` 保持唯一 `<h1>`（`t('account.grants')`）。

---

## 1. 总体架构与数据流

```mermaid
flowchart TB
    subgraph OIDC["OIDC / 认证协议层（真实埋点）"]
        TokenHook["SecurityConfig.claims() → ACCESS_TOKEN 签发记录 TOKEN_ISSUED"]
        UserInfoHook["SecurityConfig.userInfoMapper() → /userinfo 读取记录 USERINFO"]
        LoginAudit["已有 audit_event（LOGIN/SUCCESS、REGISTER/SUCCESS）& id_user.created_at"]
    end

    subgraph DB["PostgreSQL 17（Flyway V6）"]
        AccessTbl["app_access_event（user_id, client_id, event_type, created_at）"]
        IdxUser["idx_user_created_at（id_user.created_at desc）"]
        IdxAudit["idx_audit_action_time（audit_event(action, result, created_at desc)）"]
    end

    subgraph BE["Spring Boot 分析与统计模块"]
        Recorder["analytics/AppAccessRecorder.java（轻量容错写入，绝不阻塞 OIDC）"]
        GrantSvc["analytics/GrantUsageService.java → GET /api/v1/account/grants/usage"]
        AdminSvc["analytics/AdminAnalyticsService.java → GET /api/v1/admin/analytics/user-heatmap"]
    end

    subgraph FE["Vue 3 前端（纯 JS · 纯 SVG / CSS Grid）"]
        GrantChart["account/GrantUsageChart.vue（挂载于 /account/grants 顶部）"]
        Heatmap["admin/AdminUserHeatmap.vue（挂载于 /admin/users 顶部）"]
    end

    TokenHook --> Recorder --> AccessTbl
    UserInfoHook --> Recorder
    AccessTbl --> GrantSvc --> GrantChart
    AccessTbl --> AdminSvc --> Heatmap
    LoginAudit --> IdxUser --> AdminSvc
    LoginAudit --> IdxAudit --> AdminSvc
```

---

## 2. 数据库增量迁移设计（Flyway `V6`）

**文件路径**：新建 `server/src/main/resources/db/migration/V6__analytics_charts.sql`。

```sql
-- V6: 授权应用访问频率事件表与用户量热力图查询索引
create table app_access_event (
  id bigserial primary key,
  user_id varchar(36) not null references id_user(id) on delete cascade,
  client_id varchar(100) not null,
  event_type varchar(20) not null check (event_type in ('TOKEN_ISSUED', 'USERINFO')),
  created_at timestamptz not null default now()
);

create index idx_app_access_user_time
  on app_access_event(user_id, created_at desc);

create index idx_app_access_user_client_time
  on app_access_event(user_id, client_id, created_at desc);

create index idx_app_access_time
  on app_access_event(created_at desc);

-- 加速管理员热力图按时间窗聚合查询
create index idx_user_created_at
  on id_user(created_at desc);

create index idx_audit_action_time
  on audit_event(action, result, created_at desc);

-- 一次性安全回填历史已有 OIDC 令牌签发记录（仅回填仍在库中的有效用户与客户端）
insert into app_access_event(user_id, client_id, event_type, created_at)
select a.principal_name, c.client_id, 'TOKEN_ISSUED', a.access_token_issued_at
from oauth2_authorization a
join oauth2_registered_client c on c.id = a.registered_client_id
where a.access_token_issued_at is not null
  and exists (select 1 from id_user u where u.id = a.principal_name);
```

> **数据保留策略**：在 `server/src/main/java/com/linyan/id/notification/ExpiredRecords.java` 的每小时清理任务中追加：
> ```java
> db.update("delete from app_access_event where created_at < now() - interval '365 days'");
> ```
> 既满足管理员 52 周热力图与用户 90 天访问频率统计需求，又防止事件表无限增长。
>
> **注**：`audit_event` 保留期为 180 天（约 26 周），而 `id_user` 永久保留、`app_access_event` 保留 365 天。为保证 52 周「日活 / 登录总次数」口径完整，建议同步将 `ExpiredRecords.java` 中 `audit_event` 保留期从 `180 days` 调整为 `365 days`（并在 `docs/RUNBOOK.md` 说明），或保持 180 天并在 52 周口径中通过 `id_user`（新增）+ `app_access_event`（授权）+ `audit_event`（近 180 天登录）自然聚合——**推荐直接将 `audit_event` 保留期统一为 `365 days`**，使 52 周热力图全年口径一致无断层。

---

## 3. REST API 契约规范（全部位于 `/api/v1`）

### 3.1 用户授权应用访问频率接口

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | Query 参数 | 成功响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/account/grants/usage` | 已登录用户 | `range=7d\|30d\|90d`（默认 `30d`）、`clientId`（可选，筛选单应用）、`tz`（IANA 时区如 `Asia/Shanghai`，非法或空回退 `UTC`） | `200 GrantUsageOverview` |
| `GET` | `/account/grants` | 已登录用户 | 无（保持既有字段 100% 不变，仅增量补充 `access_count_30d` 与 `last_accessed_at`） | `200 GrantItem[]` |

**`GrantUsageOverview` 响应示例**：
```json
{
  "range": "30d",
  "timezone": "Asia/Shanghai",
  "selectedClientId": "",
  "summary": {
    "totalAccesses": 42,
    "tokenIssued": 24,
    "userInfoReads": 18,
    "activeDays": 11,
    "topClientId": "ly_app_demo",
    "topClientName": "AI 工作台",
    "lastAccessedAt": "2026-12-13T00:05:12Z"
  },
  "apps": [
    {
      "clientId": "ly_app_demo",
      "clientName": "AI 工作台",
      "iconUrl": "/api/v1/apps/ly_app_demo/icon?v=1765500000000",
      "total": 28,
      "tokenIssued": 16,
      "userInfoReads": 12,
      "lastAccessedAt": "2026-12-13T00:05:12Z",
      "granted": true
    }
  ],
  "daily": [
    {
      "date": "2026-11-14",
      "total": 0,
      "tokenIssued": 0,
      "userInfoReads": 0
    },
    {
      "date": "2026-12-13",
      "total": 5,
      "tokenIssued": 3,
      "userInfoReads": 2
    }
  ]
}
```
> **说明**：
> - `daily` 必须按连续自然日补齐（`7d` 固定 7 项、`30d` 固定 30 项、`90d` 固定 90 项，截至用户本地时区的今天），无事件日返回 `0`，前端直接渲染连续时间轴无需补洞。
> - `apps` 始终返回当前时间窗内全部有访问记录的应用（及当前已授权但 0 次访问的应用，按 `total desc, clientName asc` 排序），方便用户切换应用筛选；当传了 `clientId` 时，`daily` 与 `summary` 仅针对该应用计算，而 `apps` 保持完整列表便于继续切换。
> - `granted` 标识该应用目前是否仍处于已授权状态（若用户撤销了授权但历史周期内仍有访问记录，前端可柔和标注「已撤销」）。

### 3.2 管理员用户量热力图接口

| 方法 | 路径（省略 `/api/v1`） | 鉴权 | Query 参数 | 成功响应 |
| --- | --- | --- | --- | --- |
| `GET` | `/admin/analytics/user-heatmap` | `ROLE_ADMIN` | `mode=calendar\|weekly`（默认 `calendar`）、`metric=active\|new\|logins`（默认 `active`）、`range`（`calendar` 支持 `12w\|26w\|52w` 默认 `26w`；`weekly` 支持 `30d\|90d` 默认 `30d`）、`tz`（IANA 时区，默认 `UTC`）、`refresh=true`（可选，跳过 30s 缓存） | `200 UserHeatmapOverview` |

**`UserHeatmapOverview` 响应示例**：
```json
{
  "mode": "calendar",
  "metric": "active",
  "range": "26w",
  "timezone": "Asia/Shanghai",
  "generatedAt": "2026-12-13T00:10:00Z",
  "summary": {
    "totalUsers": 128,
    "verifiedUsers": 119,
    "todayValue": 14,
    "activeUsers30d": 63,
    "periodTotal": 412,
    "peakValue": 29,
    "peakLabel": "2026-12-11"
  },
  "thresholds": [1, 4, 10, 20],
  "calendar": [
    { "date": "2026-06-15", "weekday": 1, "value": 0, "level": 0 },
    { "date": "2026-12-13", "weekday": 7, "value": 14, "level": 3 }
  ],
  "weekly": []
}
```
当 `mode=weekly` 时，`calendar` 为空数组，`weekly` 返回固定 168 项（`weekday: 1..7` 周一至周日 × `hour: 0..23`）：
```json
{
  "weekly": [
    { "weekday": 1, "hour": 0, "value": 2, "level": 1 },
    { "weekday": 1, "hour": 9, "value": 18, "level": 4 }
  ]
}
```
> **安全与口径说明**：
> - 严禁返回任何用户 ID、邮箱、昵称等 PII，仅返回聚合后的统计值。
> - `metric` 三口径精确定义：
>   - **`active`（活跃用户数）**：统计每个时间桶（天或星期×小时）内去重用户数 `COUNT(DISTINCT user_id)`，数据来源为 `audit_event(action='LOGIN', result='SUCCESS', actor is not null)` 与 `app_access_event(user_id)` 的 `UNION`。
>   - **`new`（新增注册用户数）**：统计每个时间桶内 `id_user.created_at` 落入该桶的注册用户数 `COUNT(*)`。
>   - **`logins`（登录与授权总次数）**：统计每个时间桶内 `LOGIN (SUCCESS)` 与 `app_access_event` 的总事件数 `COUNT(*)`。
> - **色阶分位算法（Level 0–4）**：
>   - `value == 0` 恒为 `level = 0`；
>   - 对所有非零格子的值升序排序计算 25% / 50% / 75% 分位点（或当 `max <= 4` 时按线性 `1, 2, 3, 4` 映射），分别映射到 `level 1 / 2 / 3 / 4`，并在 `thresholds` 返回 4 档下限供图例与无障碍朗读使用。
> - **非法参数校验**：非法 `mode`、`metric`、`range` 均抛出 `400 VALIDATION_ERROR`；非法 `tz` 自动安全回退 `UTC`（不报 500）。

---

## 4. 分阶段详细实施路线图（Agent 执行手册）

### Stage 1：数据库迁移（`V6`）与 OIDC 访问事件埋点

**目标**：建立 `app_access_event` 表与热力图索引，并在 OIDC 令牌签发和 `/userinfo` 读取节点实现零侵入、容错的事件记录。

#### 精确文件清单与改法
1. **新建 `server/src/main/resources/db/migration/V6__analytics_charts.sql`**：按第 2 节完整建表、建索引与一次性安全回填。
2. **新建 `server/src/main/java/com/linyan/id/analytics/AppAccessRecorder.java`**：
   - `@Service`，注入 `JdbcTemplate db`。
   - 提供 `void record(String userId, String clientId, String eventType)`：
     - 校验 `userId`、`clientId` 非空且 `eventType` 属于 `TOKEN_ISSUED` / `USERINFO`；
     - 在 `try/catch (RuntimeException e)` 内执行 `insert into app_access_event(user_id, client_id, event_type) values(?, ?, ?)`；异常时仅用 `LoggerFactory` 记录简化类名警告，**绝不向外抛异常影响 OIDC 正常登录**。
3. **编辑 [`server/src/main/java/com/linyan/id/authentication/SecurityConfig.java`](../server/src/main/java/com/linyan/id/authentication/SecurityConfig.java)**：
   - 在 `claims(Accounts accounts, AppAccessRecorder recorder)` Bean 中：
     - 当 `OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())` 且 `context.getRegisteredClient() != null` 时，调用 `recorder.record(id, context.getRegisteredClient().getClientId(), "TOKEN_ISSUED")`。（注意仅对 `ACCESS_TOKEN` 触发一次，避免同一次 `/oauth2/token` 交换因为同时签发 `access_token` 和 `id_token` 而重复计数 2 次！）
   - 在 `protocol(...)` 的 `oidc().userInfoEndpoint().userInfoMapper(...)` 中（同步注入 `Clients clients` 与 `AppAccessRecorder recorder`）：
     - 通过 `var client = clients.findById(a.getRegisteredClientId());` 取得对外 `client_id`（非空时），调用 `recorder.record(a.getPrincipalName(), client.getClientId(), "USERINFO")`。
4. **编辑 [`server/src/main/java/com/linyan/id/notification/ExpiredRecords.java`](../server/src/main/java/com/linyan/id/notification/ExpiredRecords.java)**：
   - 新增 `db.update("delete from app_access_event where created_at < now() - interval '365 days'");`；
   - 将 `audit_event` 清理窗口同步扩展为 `interval '365 days'`（保障 52 周管理员热力图数据连续无断层）。

---

### Stage 2：用户应用频率统计 & 管理员热力图后端服务与控制器

**目标**：实现高性能、时区准确、零 PII 泄露的统计聚合接口，并向后兼容增强 `/api/v1/account/grants`。

#### 精确文件清单与改法
1. **新建 `server/src/main/java/com/linyan/id/analytics/TimeZones.java`**（包级工具）：
   - `static ZoneId resolve(String raw)`：长度校验 `<= 64`，调用 `ZoneId.of(raw.strip())`，异常或空白安全回退 `ZoneOffset.UTC`；返回标准化时区 ID 字符串（用于 PostgreSQL `AT TIME ZONE ?`）。
2. **新建 `server/src/main/java/com/linyan/id/analytics/GrantUsageService.java`**：
   - `usage(String userId, String range, String clientId, String tz)`：
     - `range` 白名单：`7d`（7 天）、`30d`（30 天）、`90d`（90 天），其余抛 `400 VALIDATION_ERROR`；
     - 计算本地时区起止时间：`LocalDate today = LocalDate.now(zone)`，`LocalDate startDay = today.minusDays(days - 1)`，`Instant from = startDay.atStartOfDay(zone).toInstant()`；
     - **查询 1（应用维度排行）**：按 `client_id` 聚合 `app_access_event`（`user_id = ? and created_at >= ?`），统计 `total`、`token_issued`、`userinfo_reads`、`last_accessed_at`，并与 `oauth2_authorization_consent` + `oauth2_registered_client` + `client_metadata` 合并，确保「已授权但 0 次访问的应用」也在列表中出现且带正确的 `clientName` 与 `iconUrl`；
     - **查询 2（按日分桶）**：使用 `date(created_at at time zone ?)` 按日分组（若传了 `clientId` 则加 `and client_id = ?`），然后在 Java 中遍历 `startDay..today` 逐日补齐 0 值；
     - 汇总生成 `summary`（`totalAccesses`、`tokenIssued`、`userInfoReads`、`activeDays`、`topClientId`、`topClientName`、`lastAccessedAt`）。
3. **编辑 [`server/src/main/java/com/linyan/id/grants/GrantController.java`](../server/src/main/java/com/linyan/id/grants/GrantController.java)**：
   - 注入 `GrantUsageService grantUsage`；
   - 新增 `@GetMapping("/account/grants/usage")`：调用 `grantUsage.usage(p.getName(), range, clientId, tz)`；
   - 增强既有 `GET /api/v1/account/grants` SQL：通过 `LEFT JOIN` 子查询（聚合近 30 天 `app_access_event`）附加两个向后兼容字段 `access_count_30d`（`coalesce(..., 0)`）与 `last_accessed_at`（可为 `null`），既有 `client_id`、`client_name`、`authorities`、`granted_at`、`homepage_url`、`icon_updated_at` 字段名与类型保持 100% 不变。
4. **新建 `server/src/main/java/com/linyan/id/analytics/AdminAnalyticsService.java`**：
   - 内存缓存：`Map<String, CachedHeatmap>`，TTL 30 秒，容量上限 64 条（超出自动淘汰最旧项，防止不同 `tz` 参数打爆内存），`refresh=true` 时跳过缓存重新聚合；
   - `userHeatmap(String mode, String metric, String range, String tz, boolean refresh)`：
     - 严格校验 `mode` ∈ `{calendar, weekly}`、`metric` ∈ `{active, new, logins}`、`range`（`calendar`: `{12w, 26w, 52w}`；`weekly`: `{30d, 90d}`），不合法抛 `400 VALIDATION_ERROR`；
     - **全局 KPI 查询**：`totalUsers`、`verifiedUsers`、`activeUsers30d`（近 30 天去重活跃用户）、`todayValue`（当前所选 `metric` 今日数值）；
     - **日历模式（`calendar`）**：起始日对齐到目标周数前的周一（`today.minusWeeks(weeks - 1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))`），SQL 按 `date(ts at time zone ?)` 分组聚合，Java 补全起始周一至今天的全部日期并附带 `weekday`（ISO `1..7`）；
     - **时段模式（`weekly`）**：按 `extract(isodow from ts at time zone ?)::int` 与 `extract(hour from ts at time zone ?)::int` 分组聚合，补全固定 `7 × 24 = 168` 格；
     - 计算 `thresholds` 与每格 `level (0..4)`，找出 `peakValue` 与 `peakLabel`。
5. **新建 `server/src/main/java/com/linyan/id/analytics/AdminAnalyticsController.java`**：
   - `@RestController @RequestMapping("/api/v1/admin/analytics")`（自动受 `SecurityConfig` 中 `/api/v1/admin/**` 的 `ROLE_ADMIN` 权限保护）；
   - `@GetMapping("/user-heatmap")` 委托 `AdminAnalyticsService`。

---

### Stage 3：前端用户侧 — 授权应用访问频率统计图（`/account/grants`）

**目标**：打造与曜石青瓷设计语言完全融合的纯 Vue SVG 访问频率统计图，并与授权应用卡片双向联动。

#### 精确文件清单与改法
1. **新建 `src/components/account/GrantUsageChart.vue`**：
   - Props：`selectedClientId`（String，可选，支持从下方授权卡片点击聚焦）、`refreshKey`（Number，撤销授权后自动刷新）。
   - Emits：`update:selectedClientId`。
   - 内部独立调用 `GET /api/v1/account/grants/usage`，自动传入浏览器本地时区 `Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'`，支持请求取消（`AbortController`）与加载骨架态（`<el-skeleton>`）。
   - **布局与交互设计**：
     - 卡片壳：`<LSectionCard :title="t('grantsUsage.title')" :description="t('grantsUsage.lead')">`。
     - 顶部控制条（Flex 自动换行，零原生 `<select>`）：
       - 左侧时间范围胶囊组：`7 天` / `30 天` / `90 天`（`aria-pressed`，复用 `StatusView.vue` 的 `.ranges` 青瓷胶囊样式）；
       - 右侧轻量手动刷新按钮；
       - 应用筛选胶囊行（当有 `>= 2` 个应用时展示：「全部应用」+ 各应用胶囊，支持一键切换）。
     - **KPI 概览条（3–4 枚胶囊，等宽数字 `tabular-nums`）**：
       - 周期总访问次数（含令牌签发 / 资料读取细分提示）、活跃天数、最常访问应用（单应用模式下改为最近访问时间）。
     - **纯 Vue SVG 按日柱状堆叠频率图**（`viewBox="0 0 640 190"`）：
       - Y 轴 4 档整数刻度 + 水平虚线网格参考线；
       - 每个自然日绘制圆角柱体（底部 `tokenIssued` 使用 `var(--ly-accent)` 主青瓷色，顶部堆叠 `userInfoReads` 使用 `color-mix(in srgb, var(--ly-accent) 42%, var(--ly-bg-surface))` 浅青瓷色，0 次日期显示 2px 极淡基线保持节奏感）；
       - 支持鼠标悬停、点击、键盘 `Tab` / `←` / `→` 聚焦任意日期柱体，在图内 `<output>` 浮层读出：`日期 · 总计 X 次（令牌签发 Y · 资料读取 Z）`；
       - X 轴起止与中点日期标签 + 底部双色图例（`令牌签发` / `资料读取`）。
     - **各应用访问排行条（下方双列或单列紧凑列表）**：
       - 每项展示 `<LAppIcon :size="24" />`、应用名（已撤销应用附带 `LStatusBadge` 柔和标注）、青瓷占比进度条、访问次数与百分比；
       - 点击任意排行项即可选中/取消选中该应用，实时联动过滤上方 SVG 柱状图！
     - **空状态**：当周期内总访问为 `0` 且无历史数据时，图表区诚实展示 `<LEmptyState :title="t('grantsUsage.empty')" :description="t('grantsUsage.emptyHint')" />`。
2. **编辑 [`src/components/account/AccountGrants.vue`](../src/components/account/AccountGrants.vue)**：
   - 在 `<LPageHeader>` 与 `.ly-grants-grid` 之间嵌入 `<GrantUsageChart v-model:selected-client-id="selectedClientId" :refresh-key="usageRefreshKey" />`；
   - 在每张 `.ly-grant-card` 内，位于 `ly-grant-date` 旁补充轻量访问频次行：`近 30 天访问 N 次` 与 `最近访问`（若 `last_accessed_at` 为空显示 `暂无访问记录`）；卡片右上或底部增加轻量「查看频率」筛选联动按钮（或点击卡片内频次芯片联动上方统计图，并给对应卡片加上 `.is-focused` 青瓷描边高亮）；
   - 当用户成功撤销某个应用授权（`emit('revoked', ...)`）后，自增 `usageRefreshKey` 并在选中被撤销应用时自动清空 `selectedClientId`，保证统计图即时同步。

---

### Stage 4：前端管理员侧 — 用户量热力图（`/admin/users`）

**目标**：在管理后台首页 `/admin/users` 顶部呈现高密度、建筑秩序感十足的用户量热力图看板，零第三方依赖、浅深色双主题通透美观、移动端零横向溢出。

#### 精确文件清单与改法
1. **新建 `src/components/admin/AdminUserHeatmap.vue`**：
   - 独立调用 `GET /api/v1/admin/analytics/user-heatmap`（带 `tz` 参数、`AbortController`、骨架屏与错误重试），不随下方用户列表分页/搜索重复拉取。
   - **卡片头部与控制区**（`<LSectionCard :title="t('admin.heatmap.title')" :description="t('admin.heatmap.lead')">`）：
     - 右上角操作区：视图模式切换胶囊（**日历热力图** / **时段热力图**）+ 刷新按钮；
     - 第二行筛选胶囊条（全部使用胶囊按钮，**零 `<select>`**）：
       - 口径切换：**日活用户**（`active`）/ **新增注册**（`new`）/ **登录与授权次数**（`logins`）；
       - 时间范围切换：日历模式为 **12 周 / 26 周 / 52 周**，时段模式为 **近 30 天 / 近 90 天**。
   - **4 项顶部 KPI 指标卡（CSS Grid `repeat(auto-fit, minmax(150px, 1fr))`）**：
     - 总用户数（副标签：已验证人数）
     - 今日活跃 / 今日新增 / 今日次数（随当前 `metric` 语义变化）
     - 近 30 天活跃用户（MAU）
     - 周期峰值（数值 + 对应日期/高峰时段）
   - **5 阶曜石青瓷色阶 Token（组件内语义变量，严格适配 Light & Dark）**：
     - `Level 0`：`var(--ly-bg-subtle)` + `1px solid var(--ly-border-subtle)`（无数据清晰可辨）
     - `Level 1`：`color-mix(in srgb, var(--ly-accent) 22%, var(--ly-bg-surface))`
     - `Level 2`：`color-mix(in srgb, var(--ly-accent) 46%, var(--ly-bg-surface))`
     - `Level 3`：`color-mix(in srgb, var(--ly-accent) 74%, var(--ly-bg-surface))`
     - `Level 4`：`var(--ly-accent)`（饱和青瓷峰值）
   - **模式 A：日历热力图（GitHub 风格）**：
     - 置于 `.ly-heatmap-scroll`（`overflow-x: auto; max-width: 100%; padding-bottom: 6px;`）中，保证 `390px` 手机视口下仅卡片内部平滑横滑，**整页 `scrollWidth <= innerWidth`**；
     - 顶部月份标签行（仅在每月第一周列显示月份缩写）+ 左侧星期标签列（周一 / 周三 / 周五 / 周日）+ `grid-auto-flow: column; grid-template-rows: repeat(7, 13px); gap: 3px;` 圆角方块按钮（`border-radius: 3px`）；
     - 悬停、点击或键盘方向键聚焦任意日期格子，在图上方或下方固定 `<output class="ly-heatmap-readout">`（同时带浮层样式）展示：`2026年12月12日（周六） · 活跃用户 14 人`（或新增/次数），避免浮层在网格边缘被裁剪！
   - **模式 B：7×24 时段热力矩阵**：
     - 同样置于 `.ly-heatmap-scroll` 内，纵轴周一至周日（7 行），横轴 `00`–`23` 小时（24 列，每 3 小时显示整点刻度 `00:00`, `03:00`, ..., `21:00`）；
     - 每格圆角色块支持悬停/点击/键盘聚焦，读出：`周三 14:00–14:59 · 活跃用户 18 人`。
   - **底部图例栏**：左侧显示当前时区标识（如 `时区：Asia/Shanghai`）与更新时间；右侧显示 `少 [L0][L1][L2][L3][L4] 多` 5 阶色块图例。
2. **编辑 [`src/components/admin/AdminUsersPanel.vue`](../src/components/admin/AdminUsersPanel.vue)**：
   - 在 `<TaskNotice>` 之后、`<LSectionCard :title="t('admin.usersDirectory')">` 之前插入 `<AdminUserHeatmap />`（仅在 `/admin/users` 挂载，不影响分页与搜索逻辑）。

---

### Stage 5：顺带收尾上轮实机巡检的 2 处微小体验项

1. **修复二次确认弹窗标题借用**：
   - 编辑 [`src/components/account/AccountProfile.vue`](../src/components/account/AccountProfile.vue#L67)：`confirmAction(t('avatar.confirmReset'), { title: t('avatar.reset'), confirmText: t('avatar.reset') })`。
   - 编辑 [`src/components/admin/AdminAnnouncementsPanel.vue`](../src/components/admin/AdminAnnouncementsPanel.vue#L40)：`confirmAction(t('announcements.confirm', { action, title: title(row) }), { title: action, confirmText: action })`。
2. **补齐个人资料头像防御样式**：
   - 编辑 [`src/components/account/AccountProfile.vue`](../src/components/account/AccountProfile.vue#L181-L186)：为 `.ly-profile-preview img` 增加 `object-fit: cover; background: var(--ly-bg-subtle);`。

---

### Stage 6：双语词条、文档同步与全量自动化测试验收

1. **双语词条同步更新**：
   - 在 [`src/locales/zh-CN.js`](../src/locales/zh-CN.js) 与 [`src/locales/en-US.js`](../src/locales/en-US.js) 中对称补齐 `grantsUsage.*` 与 `admin.heatmap.*` 全部词条（时间范围、口径、星期缩写、空态、无障碍朗读标签、已撤销标记等），**不改动任何既有 E2E 关键文案**。
2. **文档更新**：
   - 同步更新 `docs/API.md`（补充 `/account/grants/usage` 与 `/admin/analytics/user-heatmap` 接口契约及 `/account/grants` 新增字段）与 `docs/RUNBOOK.md`（补充 `app_access_event` 与 `audit_event` 365 天保留策略及无 PII 聚合说明）。
3. **新增后端集成测试**（`server/src/test/java/com/linyan/id/AnalyticsChartsTest.java`）：
   - **授权应用访问埋点与频率查询**：执行完整 OIDC Authorization Code + PKCE 换取令牌并调用 `/userinfo` → 验证 `app_access_event` 精确落库 1 条 `TOKEN_ISSUED` + 1 条 `USERINFO`（不因同时签发 ID Token 重复计数）；调用 `GET /api/v1/account/grants/usage?range=7d&tz=Asia/Shanghai` 返回 7 天连续数组、总次数 2、令牌签发 1、资料读取 1；按 `clientId` 筛选生效；不同用户数据严格隔离；`GET /api/v1/account/grants` 返回 `access_count_30d >= 2` 且 `last_accessed_at != null`；非法 `range` 返回 `400 VALIDATION_ERROR`，非法 `tz` 安全回退 `UTC`。
   - **管理员用户量热力图**：普通用户调用 `GET /api/v1/admin/analytics/user-heatmap` 返回 `403`；管理员分别请求 `mode=calendar`（`active` / `new` / `logins`，`12w` / `26w` / `52w`）与 `mode=weekly`（`30d` / `90d`，固定返回 168 格），验证计数与实际测试用户注册/登录/OIDC 访问数据一致、`level` 严格落在 `0..4`、响应 JSON 绝不含用户邮箱或明文密码；非法 `mode`/`metric`/`range` 返回 `400 VALIDATION_ERROR`。
4. **新增 Playwright E2E 测试**（`tests/p3-analytics.spec.js`，**不破坏既有 P0/P1/P2 测试**）：
   - **用户侧**：完成一次真实 OIDC 授权登录 → 进入 `/account/grants` → 验证频率统计图渲染 SVG 柱体与真实访问次数、切换 `7 天 / 30 天 / 90 天`、点击应用排行项联动筛选、卡片显示近 30 天访问次数；验证 `390×844` 与 `1280×900` 零横向溢出。
   - **管理员侧**：管理员登录进入 `/admin/users` → 验证顶部用户量热力图卡片正常渲染、切换「日历热力图 ↔ 时段热力图」、切换「日活 / 新增注册 / 登录与授权次数」与时间范围、悬停/聚焦色块出现读数、深色模式与英文切换正常；验证 `390×844` 与 `1280×900` 零整页横向溢出。

---

## 5. 最终验收检查清单（必跑命令）

```powershell
# 1. 前端静态检查（零错误、零 v-html、零 .ts 文件）与生产构建
npm run lint
npm run build

# 2. 后端全量编译与集成测试（需先启动 npm run dev:services）
./server/mvnw.ps1 -q verify

# 3. 独立测试库全量 Playwright E2E 回归（既有 P0/P1/P2 + 新增 P3 全部通过）
npm run e2e:services
npm run test:e2e
```
