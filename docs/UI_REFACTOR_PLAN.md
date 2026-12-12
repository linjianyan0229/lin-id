# 林言 ID（Linyan ID）UI 美化、组件升级与风格重构计划书

> **执行说明（给实施 Agent）**：本计划书**完全抛弃现有前端视觉风格与旧 `src/assets/styles/theme.css` 样式**，基于通过 Google Flow 生成的 4 组 2K 视觉概念图确立全新品牌设计系统，并严格对齐林言 ID 现有 P0 业务接口、[`PROJECT_RULES.md`](../PROJECT_RULES.md) 强制约束与 [`tests/p0.spec.js`](../tests/p0.spec.js) 端到端测试契约。实施前请先读取 `./assets/ui-refactor/` 下的 4 张视觉概念图，严格按第 5 节 Stage 1 → Stage 7 顺序执行。

---

## 1. 视觉灵感来源与设计定位

### 1.1 Google Flow 概念设计图参考

以下 4 组概念图由 Google Flow（Nano Banana 3，2K）针对林言 ID 的认证流、OIDC 授权卡、浅色账户安全中心与深色管理后台定向生成，已同步保存在 [`docs/assets/ui-refactor/`](./assets/ui-refactor/)：

- **概念图 1A（分屏登录页 + 精简 OAuth 授权卡）**：`docs/assets/ui-refactor/concept-auth-consent-a.jpg`
  ![概念图 1A：分屏登录页与 OAuth 授权确认卡](./assets/ui-refactor/concept-auth-consent-a.jpg)
- **概念图 1B（曜石青瓷分屏登录 + 交互开关式 OAuth 授权卡）**：`docs/assets/ui-refactor/concept-auth-consent-b.jpg`
  ![概念图 1B：曜石青瓷分屏登录与交互开关式 OAuth 授权卡](./assets/ui-refactor/concept-auth-consent-b.jpg)
- **概念图 2A（浅色 Bento 账户安全中心 + 深色曜石管理后台·经典侧栏）**：`docs/assets/ui-refactor/concept-account-admin-a.jpg`
  ![概念图 2A：浅色 Bento 账户安全中心与深色曜石管理后台](./assets/ui-refactor/concept-account-admin-a.jpg)
- **概念图 2B（浅色快捷动作账户中心 + 深色开发者级管理目录）**：`docs/assets/ui-refactor/concept-account-admin-b.jpg`
  ![概念图 2B：浅色快捷动作账户中心与深色开发者级管理目录](./assets/ui-refactor/concept-account-admin-b.jpg)

### 1.2 新品牌美学定义：**曜石青瓷 · 建筑秩序（Obsidian & Jade Editorial）**

1. **视觉气质**：融合瑞士网格编辑秩序感与现代开发者基础设施的精准冷静——用极克制的 `1px` 发丝边框、温润雪花石白（浅色）与深曜石石板（深色）形成清晰层次，以「青瓷翡翠」作为唯一信任与安全锚点，取代 Element Plus 默认蓝与呆板后台模板感。
2. **全新几何品牌徽标**：采用概念图 1A/1B 中的**双线等距几何 `L` 徽标**（纯 SVG Vue 组件，严禁 `v-html`），在曜石底面上呈微光青瓷线稿，在浅色底面上呈锐利曜石墨线。
3. **三类场景化视觉语言统一**：
   - **认证入口（Auth）**：44% / 56% 非对称分屏架构，左侧曜石青瓷建筑网格光晕面板建立品牌仪式感，右侧高留白精准表单画布聚焦输入。
   - **应用授权（Consent）**：居中悬浮信任卡片 + 顶部「林言 ID ┄┄ 🔒 ┄┄ 接入应用」连接桥 + 当前身份摘要条 + 分组权限开关清单。
   - **工作台（Account / Admin）**：左侧纤细导航栏 + 粘性轻量顶栏 + Bento 信息网格 / 高可读性数据表格。
4. **默认头像视觉统一（含后端 SVG 升级）**：将 [`server/src/main/java/com/linyan/id/account/AccountController.java`](../server/src/main/java/com/linyan/id/account/AccountController.java) 中的 `/api/v1/avatar/{id}` 默认 SVG 头像由旧纯色 `#196859` 升级为**曜石青瓷线性渐变**（`#0A1319` → `#0E2429` → `#0F9D7A`）搭配极细青瓷内描边，使全站账户概览、侧栏、授权确认卡及管理表格的头像与新品牌浑然一体。

> **视觉吸收 vs 功能边界红线（严禁引入假功能 / Mock 数据）**
> 概念图中出现的 Passkey 按钮、Google/GitHub/SAML 第三方登录、2FA 评分进度条、威胁拦截计数、IP/城市定位、API Key 轮换属于概念图装饰元素，归属 [`PROJECT_PLAN.md`](../PROJECT_PLAN.md) 的 P1 规划。**重构过程严禁在页面中绘制任何无真实后端支撑的占位按钮、假指标或 Mock 文案**；所有界面元素必须 100% 绑定现有 `/api/v1/*` 接口返回数据。

---

## 2. 强制工程约束与 E2E 测试兼容红线

执行重构的 Agent 必须全程遵守以下硬性规则，任何一条违背都会导致 lint 或 Playwright 回归失败：

| 类别 | 强制要求（不可破坏） | 依据来源 |
| --- | --- | --- |
| **技术栈约束** | 仅使用 Vue 3 (`<script setup>`) + JavaScript (`.js`/`.vue`/`.css`)，**禁止创建 `.ts`/`.tsx`**；禁止 `v-html`（`eslint.config.js` 为 `error`） | `PROJECT_RULES.md` / `eslint.config.js` |
| **下拉控件约束** | 严禁原生 `<select>`/`<option>`；所有选择控件走 `LSelect`，菜单走 `LDropdown`，弹层统一 `popper-class="linyan-popper"` | `PROJECT_RULES.md` §4 |
| **持久化键名** | 必须保留 `localStorage` 键名：`linyan-theme`（`light`/`dark`/`system`）与 `linyan-locale`（`zh-CN`/`en-US`） | `tests/p0.spec.js` L296-297 |
| **HTML 根属性** | `document.documentElement.lang` 与当前语言同步；`html.dark` 类与实际深色状态同步 | `tests/p0.spec.js` L323-326 |
| **全路由 `<h1>`** | 全部 16 个路由（含 `/forbidden`、`/missing`）必须渲染且可见一个 `<h1>` | `tests/p0.spec.js` L322 |
| **零横向溢出** | 桌面 `1280×900`、平板 `768×1024`、手机 `390×844` 下严格满足 `documentElement.scrollWidth <= innerWidth + 1` | `tests/p0.spec.js` L328, L398, L426 |
| **登录提交选择器** | `AuthView` 表单主提交按钮必须保留 `.primary-button` 类，且 `input[type=email]`、`input[type=password]` 可定位 | `tests/p0.spec.js` L277-279 |
| **主题/语言按钮无障碍名** | `LDropdown` 触发按钮的 `aria-label` 必须保持 `t('common.theme')`（`Theme`/`主题`）与 `t('common.language')`（`Language`/`语言`）；菜单项保持 `el-dropdown-item`（`role="menuitem"`）且文案不变 | `tests/p0.spec.js` L359-363 |
| **管理后台精确选择器** | `/admin/users` 按钮名精确为 `Details`，弹窗标题 `User details` 且内含 `.el-descriptions`（包含 `Linyan ID`）；`/admin/applications` 创建按钮精确名 `Register app`（图标加 `aria-hidden="true"`）；**`/admin/applications` 页面主体不可额外放第二个 `LSelect`/`combobox`**，避免打开弹窗时 `page.getByRole('combobox')` 冲突 | `tests/p0.spec.js` L386-395 |
| **授权页按钮名** | 同意按钮保持 `t('consent.approve')`（`同意并继续`/`Approve and continue`），拒绝按钮保持精确 `t('consent.deny')`（`拒绝`/`Decline`） | `tests/p0.spec.js` L281, L424, L430 |

---

## 3. 新前端架构与文件变更总览

```mermaid
flowchart TD
    Main["src/main.js"] --> Styles["src/assets/styles/ (4层模块化CSS)"]
    Main --> App["src/App.vue (按 route.meta.layout 分发壳层)"]
    App --> AuthL["layouts/AuthLayout.vue (非对称分屏)"]
    App --> CenterL["layouts/CenteredLayout.vue (居中悬浮)"]
    App --> WorkL["layouts/WorkspaceLayout.vue (纤细侧栏工作台)"]

    AuthL --> AuthV["views/AuthView.vue"]
    CenterL --> ConsentV["views/ConsentView.vue"]
    CenterL --> ErrorV["views/ErrorView.vue"]
    WorkL --> AccountV["views/AccountView.vue → components/account/*"]
    WorkL --> AdminV["views/AdminView.vue → components/admin/*"]

    Styles --> Tokens["tokens.css (明/暗色板与变量)"]
    Styles --> Base["base.css (排版/焦点/动效/降级)"]
    Styles --> ElOver["element-overrides.css (Element Plus与浮层)"]
    Styles --> LayoutCSS["layouts.css (三壳层与响应式断点)"]
```

### 精确文件操作清单

| 操作 | 文件路径 | 职责说明 |
| --- | --- | --- |
| **删除** | `src/assets/styles/theme.css` | 彻底废弃旧的 925 行单体样式表 |
| **新增** | `src/assets/styles/tokens.css` | 明/暗双主题语义 Token、圆角、阴影、字体、间距、动效、层级 |
| **新增** | `src/assets/styles/base.css` | 基础重置、排版、`tabular-nums`、焦点环、细滚动条、转场与减少动效 |
| **新增** | `src/assets/styles/element-overrides.css` | Element Plus `--el-*` 映射与所有 `body` 传送浮层/弹窗/表格/控件覆盖 |
| **新增** | `src/assets/styles/layouts.css` | 三套壳层布局样式与 `1024px`/`768px`/`390px` 响应式体系 |
| **新增** | `src/composables/useTheme.js` | 统一主题管理单例（`light`/`dark`/`system`、系统监听、`theme-color` 同步） |
| **新增** | `src/composables/useLocale.js` | 统一语言、Element Plus locale、`dayjs` 与页面标题同步 |
| **新增** | `src/composables/useFormat.js` | 本地化日期、时间与短标识格式化工具 |
| **新增** | `src/components/common/LBrandMark.vue` | 新版双线等距几何 `L` SVG 徽标组件 |
| **新增** | `src/components/common/LStatusBadge.vue` | 语义状态药丸（点/图标 + 文字双视觉线索） |
| **新增** | `src/components/common/LPageHeader.vue` | 统一页头（微标签/面包屑 + `<h1>` + 说明 + 右侧操作槽） |
| **新增** | `src/components/common/LSectionCard.vue` | 1px 发丝边框通用内容容器卡片 |
| **新增** | `src/components/common/LEmptyState.vue` | 精致空状态组件（图标徽章 + 说明 + 可选操作槽） |
| **重构** | `src/components/common/LDropdown.vue` | 升级外观、图标与选中态，保留 `aria-label` 与键盘无障碍能力 |
| **重构** | `src/components/common/LSelect.vue` | 扩充 `placeholder`/`clearable`/`disabled`/`loading`/`size` 与统一样式 |
| **重构** | `src/components/common/TaskNotice.vue` | 语义描边反馈条 + 平滑过渡 |
| **重构** | `src/components/common/ConfirmAction.js` | 注入 `customClass: 'linyan-confirm-box'` 与优化文案结构 |
| **新增** | `src/layouts/AuthLayout.vue` | 44/56 曜石青瓷分屏认证壳层（移动端自适应折叠） |
| **新增** | `src/layouts/CenteredLayout.vue` | 极简顶栏 + 径向青瓷雾气居中卡片壳层 |
| **新增** | `src/layouts/WorkspaceLayout.vue` | 账户中心 & 管理后台共用纤细侧栏工作台壳层（含移动端胶囊导航） |
| **新增** | `src/components/account/AccountOverview.vue` | Bento 概览页（身份态势卡 + 快捷操作卡 + 可复制 UUID） |
| **新增** | `src/components/account/AccountProfile.vue` | 头像预览与昵称编辑表单面板 |
| **新增** | `src/components/account/AccountSecurity.vue` | 密码策略说明 + 改密表单 + 实时 12 字符/72 字节指示器 |
| **新增** | `src/components/account/AccountSessions.vue` | 会话卡片列表（当前活跃呼吸灯、短 ID、双时间戳、单条/批量退出） |
| **新增** | `src/components/account/AccountGrants.vue` | 2–3 列已授权应用卡片网格（首字母徽章、范围胶囊、撤销操作） |
| **新增** | `src/components/account/AccountAudit.vue` | 垂直安全活动时间线 |
| **新增** | `src/components/admin/AdminUsersPanel.vue` | 用户搜索栏、表格与美化后的用户详情弹窗 |
| **新增** | `src/components/admin/AdminApplicationsPanel.vue` | OIDC 应用表格与状态/操作控制 |
| **新增** | `src/components/admin/AdminApplicationDialog.vue` | 创建/编辑 OIDC 应用弹窗与深色等宽一次性密钥盒 |
| **新增** | `src/components/admin/AdminAuditPanel.vue` | 全局审计日志表格 |
| **重构** | `index.html`、`src/main.js`、`src/App.vue`、`src/router/index.js` | 首屏无闪烁主题初始化、模块化样式加载、壳层路由分发 |
| **重构** | `src/views/AuthView.vue`、`ConsentView.vue`、`AccountView.vue`、`AdminView.vue`、`ErrorView.vue` | 全面采用新布局、新组件与新视觉结构 |
| **更新** | `src/locales/zh-CN.js`、`src/locales/en-US.js` | 同步补充新界面中英文词条（不修改既有 E2E 关键文案） |
| **修改** | `server/src/main/java/com/linyan/id/account/AccountController.java` | 将默认 SVG 头像升级为新版曜石青瓷渐变风格 |

---

## 4. 设计令牌规范（Design Tokens 精确参数）

### 4.1 色彩系统（`src/assets/styles/tokens.css`）

| 语义变量 | Light Mode（`:root`，雪花石编辑美学） | Dark Mode（`html.dark`，曜石控制台美学） | 用途 |
| --- | --- | --- | --- |
| `--ly-bg-canvas` | `#F7F6F2` | `#0B0E14` | 页面最底层画布 |
| `--ly-bg-sidebar` | `#FBFBF9` | `#0E131B` | 侧栏与副导航区域 |
| `--ly-bg-surface` | `#FFFFFF` | `#121721` | 主卡片、弹窗、表格容器 |
| `--ly-bg-subtle` | `#F2F3F5` | `#171E2B` | 嵌套身份条、代码框、次级容器、表头 |
| `--ly-bg-hover` | `#EAEDF1` | `#1E2736` | 列表/菜单项悬浮底色 |
| `--ly-bg-brand-panel` | `linear-gradient(155deg, #0A1319 0%, #0E2429 54%, #0B1920 100%)` | `linear-gradient(155deg, #060B10 0%, #0D2227 54%, #081218 100%)` | 认证页左侧锚定视觉面 |
| `--ly-text-primary` | `#111821` | `#F3F6FA` | 标题、正文主色（对比度 > 13:1） |
| `--ly-text-secondary` | `#4B5563` | `#9CA8B8` | 说明文案、表单标签（对比度 > 6.5:1） |
| `--ly-text-muted` | `#6B7280` | `#7A889B` | 辅助信息、时间戳、占位符（对比度 >= 4.6:1） |
| `--ly-border-subtle` | `rgba(17, 24, 33, 0.085)` | `rgba(255, 255, 255, 0.085)` | 所有卡片、表格、分割线 1px 描边 |
| `--ly-border-strong` | `rgba(17, 24, 33, 0.16)` | `rgba(255, 255, 255, 0.16)` | 输入框默认边框、次级按钮边框 |
| `--ly-cta-bg` | `#131C26` | `#10B981` | 主操作按钮背景（浅色曜石黑 / 深色翡翠绿） |
| `--ly-cta-bg-hover` | `#1F2D3D` | `#34D399` | 主按钮悬浮态 |
| `--ly-cta-text` | `#FFFFFF` | `#041B14` | 主按钮文字（高对比度） |
| `--ly-accent` | `#0F9D7A` | `#2DD4BF` | 品牌青瓷翡翠主强调色、链接、焦点环 |
| `--ly-accent-hover` | `#0C8567` | `#5EEAD4` | 强调色悬浮态 |
| `--ly-accent-soft` | `rgba(15, 157, 122, 0.10)` | `rgba(45, 212, 191, 0.12)` | 激活态导航胶囊底色、微标签底色 |
| `--ly-accent-border` | `rgba(15, 157, 122, 0.28)` | `rgba(45, 212, 191, 0.30)` | 强调边框与焦点提示 |
| `--ly-success` / `-soft` | `#0D9468` / `rgba(16, 185, 129, 0.11)` | `#34D399` / `rgba(16, 185, 129, 0.15)` | 已验证、启用、当前活跃、成功 |
| `--ly-warning` / `-soft` | `#B45309` / `rgba(245, 158, 11, 0.12)` | `#FBBF24` / `rgba(245, 158, 11, 0.15)` | 待验证、警示确认 |
| `--ly-danger` / `-soft` | `#BE123C` / `rgba(244, 63, 94, 0.10)` | `#FB7185` / `rgba(244, 63, 94, 0.15)` | 停用、撤销、错误反馈 |
| `--ly-shadow-card` | `0 1px 2px rgba(17, 24, 33, 0.04), 0 8px 24px -12px rgba(17, 24, 33, 0.06)` | `0 1px 2px rgba(0, 0, 0, 0.35), 0 12px 28px -12px rgba(0, 0, 0, 0.45)` | 常规卡片微环境阴影 |
| `--ly-shadow-float` | `0 12px 36px -8px rgba(17, 24, 33, 0.12), 0 2px 6px rgba(17, 24, 33, 0.04)` | `0 16px 40px -8px rgba(0, 0, 0, 0.65), 0 0 0 1px rgba(255, 255, 255, 0.06)` | 授权卡、弹窗、下拉浮层 |

### 4.2 排版、圆角与动效尺度

- **字体栈**：
  - `--ly-font-sans`: `'Inter', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei UI', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif`
  - `--ly-font-mono`: `'JetBrains Mono', 'Cascadia Code', 'Fira Code', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace`
- **字号阶梯**：页面主标题 `h1` 桌面 `26px` / 手机 `22px`（`font-weight: 650`, `letter-spacing: -0.025em`, `line-height: 1.25`）；区块标题 `h2` `16px`（`font-weight: 600`）；正文 `14px`（`line-height: 1.6`）；微标签 `.ly-eyebrow` `11px`（`letter-spacing: 0.09em`, `text-transform: uppercase`, `font-weight: 600`）。
- **圆角阶梯**：`--ly-radius-xl: 20px`（授权主卡 / 认证分屏外框）、`--ly-radius-lg: 14px`（工作台卡片 / 弹窗）、`--ly-radius-md: 10px`（输入框 / 常规按钮 / 嵌套行）、`--ly-radius-sm: 8px`（紧凑标签 / 表格内按钮）、`--ly-radius-pill: 9999px`（状态药丸 / 认证主 CTA / 切换器）。
- **动效节奏**：`--ly-ease: cubic-bezier(0.22, 1, 0.36, 1)`、`--ly-dur-fast: 160ms`、`--ly-dur-base: 220ms`、`--ly-dur-page: 260ms`。`@media (prefers-reduced-motion: reduce)` 强制将所有 `transition-duration`、`animation-duration` 降为 `0.01ms` 并禁用位移动效。

---

## 5. 分阶段详细实施路线图（Agent 执行手册）

### Stage 1：基础入口、Composables 与 4 层模块化样式系统

**目标**：替换旧 `theme.css`，建立完整的双主题 Token、Element Plus 覆盖与无闪烁偏好管理系统。

#### 具体改动点

1. **编辑 `index.html`**：
   - 更新 `<meta name="theme-color" content="#F7F6F2" />`。
   - 完善 `<head>` 内联防闪烁脚本：在设置 `html.dark` 的同时写入 `document.documentElement.dataset.theme`，并同步更新 `meta[name="theme-color"]` 为 `#0B0E14`（暗色）或 `#F7F6F2`（浅色）。
2. **新增 `src/composables/useTheme.js`**：
   - 维护模块级单例 `mode = ref(...)`（校验 `['light', 'dark', 'system']`，回退 `'system'`）与 `resolvedTheme = computed(...)`。
   - 暴露 `setTheme(nextMode)`、`startThemeSync()`、`stopThemeSync()`，内部仅注册唯一一个 `window.matchMedia('(prefers-color-scheme: dark)')` 监听器。
   - 切换时写入 `localStorage.setItem('linyan-theme', value)`，切换 `html.dark`，更新 `dataset.theme` 与 `meta[name="theme-color"]`。
3. **新增 `src/composables/useLocale.js`**：
   - 联动 `src/locales/index.js` 的 `setLocale`，提供响应式 `locale`、`elementLocale`（`zhCn` / `en`）、`changeLocale(val)`。
   - 监听 `locale` 与 `route.meta.titleKey`，同步 `dayjs.locale(...)`、`document.documentElement.lang` 和 `document.title`。
4. **新增 `src/composables/useFormat.js`**：
   - 提供 `formatDate(value)`、`formatDateTime(value)`、`shortId(id, len = 8)`；基于当前 `locale` 使用 `Intl.DateTimeFormat`，对非法/空时间安全返回 `—`。
5. **删除 `src/assets/styles/theme.css`，并新建以下 4 个样式文件**：
   - `src/assets/styles/tokens.css`：写入第 4 节全部明/暗色板变量与尺度变量。
   - `src/assets/styles/base.css`：
     - `*, *::before, *::after { box-sizing: border-box; }`
     - `html, body { margin: 0; background: var(--ly-bg-canvas); color: var(--ly-text-primary); font-family: var(--ly-font-sans); -webkit-font-smoothing: antialiased; overflow-x: clip; }`
     - 统一 `:focus-visible { outline: 2px solid var(--ly-accent); outline-offset: 2px; }`
     - `.ly-mono { font-family: var(--ly-font-mono); font-variant-numeric: tabular-nums; }`
     - `.ly-eyebrow` 微标签、`.primary-button` / `.secondary-button` / `.ghost-button` 统一按钮体系（确保 `.primary-button` 具备禁用态、加载态、键盘焦点与微抬悬浮动效）。
     - `<transition name="page">` 与 `<transition name="fade-slide">` 及 `@media (prefers-reduced-motion: reduce)` 规则。
   - `src/assets/styles/element-overrides.css`：
     - 在 `:root` 与 `html.dark` 中映射 `--el-color-primary: var(--ly-accent)`、`--el-bg-color: var(--ly-bg-surface)`、`--el-bg-color-overlay: var(--ly-bg-surface)`、`--el-text-color-primary: var(--ly-text-primary)`、`--el-text-color-regular: var(--ly-text-secondary)`、`--el-border-color: var(--ly-border-strong)`、`--el-border-color-light: var(--ly-border-subtle)`、`--el-fill-color-blank: var(--ly-bg-surface)`、`--el-border-radius-base: 10px`。
     - 精细覆盖：
       - `.linyan-popper.el-popper`（背景 `var(--ly-bg-surface)`、`1px solid var(--ly-border-subtle)`、`border-radius: 12px`、`box-shadow: var(--ly-shadow-float)`、`padding: 4px`，隐藏或统一样式化 `.el-popper__arrow`；下拉项 `.el-dropdown-menu__item` / `.el-select-dropdown__item` 圆角 `8px`、悬浮 `var(--ly-bg-hover)`、选中态 `var(--ly-accent-soft)` + `var(--ly-accent)` 加粗）。
       - `.el-input__wrapper` / `.el-textarea__inner`：高度 `42px`（表单）/ `38px`（工具栏），1px 柔和边框，聚焦时呈现 `0 0 0 3px var(--ly-accent-soft)` + `border-color: var(--ly-accent)` 翡翠光晕。
       - `.el-table`：表头使用 `var(--ly-bg-subtle)` + `11px` 大写追踪微标题，行高舒适（`14px 12px` padding），取消生硬竖线，悬浮行使用 `var(--ly-bg-hover)`，彻底适配暗色模式无白色刺眼边框。
       - `.el-dialog.linyan-dialog` 与 `.el-message-box.linyan-confirm-box`：大圆角 `16px`、`1px solid var(--ly-border-subtle)`、`box-shadow: var(--ly-shadow-float)`、清晰头部与底部分割线。
       - `.el-switch`（用于授权页权限开关）：开启色 `var(--ly-cta-bg)`（浅色曜石黑，暗色翡翠绿），呼应概念图 1B。
       - `.el-descriptions`：统一深/浅色单元格标签底色 `var(--ly-bg-subtle)` 与内容区 `var(--ly-bg-surface)`，防长 UUID 换行溢出（`word-break: break-all`）。
   - `src/assets/styles/layouts.css`：定义 `AuthLayout`、`CenteredLayout`、`WorkspaceLayout` 的全部栅格与三端响应式样式（见 Stage 3）。
6. **编辑 `src/main.js`**：
   - 在 `element-plus/index.css` 与 `element-plus/theme-chalk/dark/css-vars.css` 之后，按顺序引入 `tokens.css` → `base.css` → `element-overrides.css` → `layouts.css`。

---

### Stage 2：公共基础组件全面升级（`src/components/common/`）

**目标**：建立高复用、统一审美、无障碍达标的公共 UI 积木，避免在业务视图中重复写样式。

#### 逐组件规格

1. **新建 `src/components/common/LBrandMark.vue`**：
   - Props：`size` (`'sm' | 'md' | 'lg'`，默认 `'md'`)、`tone` (`'auto' | 'light' | 'glow'`，默认 `'auto'`)。
   - 纯 `<svg viewBox="0 0 40 40" fill="none" aria-hidden="true">` 绘制概念图 1A/1B 中的双线折角等距 `L` 标识（外折线 + 内折线形成建筑结构感）；`tone="glow"` 时叠加柔和翡翠滤镜光晕。
2. **重构 `src/components/common/LDropdown.vue`**：
   - Props：保留 `label`（必填）、`value`、`options`（必填），新增可选 `compact`（Boolean，移动端自动收窄内边距）。
   - Slots：支持 `#icon`（在文案前渲染语义图标，如语言/主题图标）。
   - 模板关键点：
     - 触发按钮使用 `<el-button class="ly-dropdown-trigger" :aria-label="label">`（**严格保留 `aria-label="label"` 以通过 E2E 的 `getByRole('button', { name: 'Theme' })` 与 `Language`**）。
     - 箭头改为 `@element-plus/icons-vue` 的 `<ArrowDown />` 搭配 `aria-hidden="true"`。
     - 下拉项内展示文案 + 选中态右侧 `<Check />` 图标（`aria-hidden="true"`，不影响 `menuitem` 文本匹配）。
3. **重构 `src/components/common/LSelect.vue`**：
   - Props：`modelValue`、`options`（`[{ value, label, disabled, description? }]`）、`label`、`multiple`、`disabled`、`clearable`、`loading`、`placeholder`、`size`。
   - 绑定 `popper-class="linyan-popper"`、`v-bind="$attrs"`、`:aria-label="label"`，并支持选项带次级说明文字的优雅展示，且不破坏 `<el-option :label="item.label">` 的 `role="option"` 文本。
4. **新建 `src/components/common/LStatusBadge.vue`**：
   - Props：`tone` (`'jade' | 'amber' | 'rose' | 'slate'`)、`pulse`（Boolean，当前会话可用呼吸圆点，减少动效下自动静止）、`size` (`'sm' | 'md'`)。
   - 结构：`<span class="ly-badge" :class="[tone, size]"><span class="ly-badge-dot" :class="{ pulse }" aria-hidden="true" /><slot /></span>`。
5. **新建 `src/components/common/LPageHeader.vue`**：
   - Props：`eyebrow`、`title`（渲染唯一 `<h1>`）、`description`（可选）。
   - Slots：`#actions`（右侧主操作按钮区，移动端自动换行对齐不溢出）。
6. **新建 `src/components/common/LSectionCard.vue`**：
   - Props：`title`、`description`、`flush`（Boolean，用于表格卡片去掉多余内边距）。
   - Slots：`#extra`（卡片头右侧）、默认内容插槽、`#footer`。
7. **新建 `src/components/common/LEmptyState.vue`**：
   - Props：`title`、`description`（可选）；Slots：`#icon`（默认渲染柔和圆形底图标）、`#action`。
8. **重构 `src/components/common/TaskNotice.vue`**：
   - 保留 `error`、`success` props 与 `role="alert"` / `role="status"`。
   - 外观改为高质感 1px 彩色描边提示条（`.ly-notice`），左侧渲染 `<CircleCloseFilled />` / `<SuccessFilled />`，外层套 `<transition name="fade-slide">`。
9. **重构 `src/components/common/ConfirmAction.js`**：
   - 在 `ElMessageBox.confirm` 配置中增加 `customClass: 'linyan-confirm-box'`、`confirmButtonClass: 'ly-confirm-ok'`、`cancelButtonClass: 'ly-confirm-cancel'`，支持可选第 2 参数 `{ title?, type?, confirmText? }` 向下兼容原单参数调用。

---

### Stage 3：三大布局壳层与根应用路由分发

**目标**：彻底改变“所有页面挤在一个朴素顶栏里”的旧结构，让认证、授权、工作台各自拥有高契合度的空间架构。

#### 具体改动点

1. **更新 `src/router/index.js`**：
   - 为每条路由补充 `meta.layout`：
     - `/login`, `/register`, `/forgot-password`, `/reset-password`, `/verify-email` → `layout: 'auth'`
     - `/consent`, `/forbidden`, `/:pathMatch(.*)*` → `layout: 'centered'`
     - `/account/:section?` → `layout: 'workspace', workspace: 'account'`
     - `/admin/:section(users|applications|audit)` → `layout: 'workspace', workspace: 'admin'`
   - 保持全部既有 `beforeEach` 守卫逻辑与 `titleKey` 映射不变。
2. **新增 `src/layouts/AuthLayout.vue`**：
   - **桌面端（`>= 1024px`）**：全视口双栏分屏（`grid-template-columns: minmax(380px, 44%) 1fr; min-height: 100vh`）：
     - **左栏（`.ly-auth-brand`）**：背景使用 `var(--ly-bg-brand-panel)`，叠加纯 SVG 建筑正交细线与双圆弧装饰（`opacity: 0.22`，`pointer-events: none`）；上方显示微标签 `LINYAN · IDENTITY`；中部垂直居中 `LBrandMark(size="lg", tone="glow")` + 品牌名 + `t('tagline')` + `t('auth.lead')`；底部固定一行低调协议标识（`OIDC Core 1.0 · PKCE S256`）。
     - **右栏（`.ly-auth-stage`）**：顶部右侧放置精巧的语言与主题 `LDropdown`（外加若已登录则可返回账户中心链接）；中部居中表单容器（`width: 100%; max-width: 420px; padding: 32px 24px`）；底部克制版权行。
   - **平板/手机（`< 1024px`）**：单栏流式布局；顶部显示紧凑型深曜石青瓷品牌条（左侧 `LBrandMark(sm, glow)` + 品牌名，右侧语言与主题 `LDropdown` 紧凑版），下方立即呈现表单卡片，确保 390px 宽度一屏内看到 `<h1>` 与核心输入，**绝无横向滚动**。
3. **新增 `src/layouts/CenteredLayout.vue`**：
   - 背景叠加极克制的右上/左下柔和青瓷径向雾气渐变（`radial-gradient`）。
   - 顶部精简透明导航栏（`max-width: 960px` 居中）：左侧 `LBrandMark` + 品牌名链接至 `/account`，右侧语言与主题 `LDropdown` + 若 `auth.user` 存在显示轻量退出按钮。
   - 中部弹性居中容器（`max-width: 500px; width: 100%`），承载授权确认卡或 403/404 错误卡。
4. **新增 `src/layouts/WorkspaceLayout.vue`**：
   - **桌面端（`>= 1024px`）**：`grid-template-columns: 256px minmax(0, 1fr); min-height: 100vh`：
     - **左侧纤细侧栏（`.ly-sidebar`）**：背景 `var(--ly-bg-sidebar)`，右边框 `1px solid var(--ly-border-subtle)`，粘性定位 `position: sticky; top: 0; height: 100vh`：
       - 顶部：品牌标头（`LBrandMark` + `林言 ID` + 副标题区分「账户安全中心」或「管理后台」）。
       - 中部：分组导航胶囊列表（带 `@element-plus/icons-vue` 线性图标，激活态使用 `var(--ly-accent-soft)` + 左侧细翡翠竖条指示器 + `var(--ly-text-primary)` 加粗）。
       - 当 `auth.user?.role === 'ADMIN'` 时：账户中心侧栏底部呈现清晰的「管理后台」分组入口；管理后台侧栏顶部/底部呈现「返回账户中心」一键切换按钮。
       - 底部：精巧的用户身份胶囊卡片（头像 + 昵称 + 邮箱截断 + 退出登录图标按钮）。
     - **右侧工作区（`.ly-workspace-main`）**：
       - 顶部 56px 粘性工具栏（`backdrop-filter: blur(12px)` 半透明底 + `1px` 底边框）：左侧展示当前区域路径面包屑，右侧展示语言与主题 `LDropdown` 及退出登录按钮。
       - 主内容容器：`max-width: 1040px; width: 100%; margin: 0 auto; padding: 28px 32px 48px`。
   - **平板/手机（`< 1024px`）**：
     - 顶栏保留品牌标志 + 语言/主题切换 + 退出按钮（控件紧凑排列确保 390px 不换行爆宽）。
     - 导航自动变为**横向胶囊标签栏**（`display: flex; overflow-x: auto; gap: 6px; padding: 10px 16px; border-bottom: 1px solid var(--ly-border-subtle); max-width: 100vw`），每个标签 `flex-shrink: 0; white-space: nowrap`，且管理员可直接切换至后台标签。
5. **重构 `src/App.vue`**：
   - 接入 `useTheme()` 与 `useLocale()`，通过 `<el-config-provider :locale="elementLocale">` 包裹动态布局组件（根据 `route.meta.layout` 切换 `AuthLayout` / `CenteredLayout` / `WorkspaceLayout`）。
   - 保留 `session-expired` 全局事件监听与首屏 `auth.load()` 逻辑。

---

### Stage 4：认证流程页与 OIDC 应用授权页重构

#### 4.1 认证视图（`src/views/AuthView.vue`）

- **结构设计**（参照概念图 1B 右栏，全功能对应 P0 5 种模式）：
  - 顶部小号 `LBrandMark(size="sm")`（桌面端仅作为精细印记，移动端可隐藏避免与顶栏重复）+ 清晰 `<h1>{{ title }}</h1>` + `muted` 副标题。
  - `<TaskNotice>` 反馈区 + 若 `configError` 提供带加载态的「重试」按钮。
  - **状态完成卡片**（注册成功待验证 / 忘记密码已发信 / 邮箱验证完成 / 注册关闭）：采用精致内嵌状态盒（居中大号语义圆图标 + 标题 + 说明文字 + 明确主按钮如「前往登录」）。
  - **表单优化**：
    - 每个字段使用规范的 `.ly-field` 容器与关联 `<label :for="...">` + 带前缀图标的 `<el-input>`（`Message`、`User`、`Lock`）。
    - **登录模式细节**：密码标签行使用 `display: flex; justify-content: space-between`，左侧「密码」，右侧青瓷色 `<router-link to="/forgot-password">`（`忘记密码？`），提升视觉节奏与操作直觉。
    - **注册 / 重置密码模式细节**：在密码输入框下方新增轻量化**密码规则实时提示条**（纯前端计算字符数 `>= 12` 与 UTF-8 字节数 `<= 72`，用柔和进度条与勾选图标实时反馈，不做复杂花哨评分）。
    - **提交按钮**：保留 `class="primary-button ly-auth-submit"`（**确保 `form .primary-button` 选择器命中**），全宽 `height: 44px`，胶囊圆角，文字 + `<Right />` 图标平滑微移，提交中自动锁定防重。
    - **底部切换导航**：细分割线下方居中清晰的次级跳转（`还没有账号？创建账号` / `已有账号？登录`）。

#### 4.2 OIDC 应用授权页（`src/views/ConsentView.vue`）

- **结构设计**（参照概念图 1A/1B 右侧卡片，100% 绑定 `/api/v1/consent` 与 `POST /oauth2/authorize`）：
  1. **加载态**：精致骨架屏卡片（`.ly-consent-card` 内嵌 `<el-skeleton :rows="6" animated />`）。
  2. **信任连接桥（`.ly-consent-bridge`）**：
     - 左侧药丸：`[LBrandMark(sm)] {{ t('brand') }}`
     - 中间虚线连接线 + 圆形微徽章锁图标 `<Lock />`
     - 右侧药丸：`[应用首字母方形徽章] {{ request.name }}`
  3. **授权标题**：`<h1>{{ request.name }}</h1>` + 明确说明文案 `t('consent.requested')`。
  4. **当前登录身份条（`.ly-consent-identity`）**：
     - 从 `useAuth().user` 展示当前用户头像（`36px` 圆角）、昵称、邮箱，以及右侧 `LStatusBadge(tone="jade")`（已验证），避免用户授权错账号。
  5. **分组权限列表（`.ly-consent-scopes`）**：
     - 顶部大写微标题：`{{ t('consent.permissionsHeading') }}`（`请求的权限范围` / `REQUESTED PERMISSIONS`）。
     - 每条 scope 放入统一 1px 描边分组容器中（内部分割线分隔）：
       - 左侧语义图标圆徽：`openid` → `<Key />`，`profile` → `<User />`，`email` → `<Message />`。
       - 中间双行文本：权限人类可读标题（`t('consent.identity' | 'profile' | 'email')`）+ 等宽小标签 `scope`（若在 `request.previousScopes` 中额外显示「曾授权」微标）。
       - 右侧交互控制：
         - `openid`：锁定必需徽章（`LStatusBadge(tone="slate")`，不可关闭，始终随同意提交）。
         - `profile` / `email`：绑定到响应式 `selectedScopes` 的 `<el-switch>`（**默认全部开启 `true`**），用户可真实收窄可选授权范围；点击「同意并继续」时，表单仅提交已启用的 scope（默认行为与原实现完全一致，且完整利用后端已有的 scope 收窄支持）。
  6. **操作区（`.ly-consent-actions`）**：
     - 桌面端并排（拒绝在左、同意在右或堆叠），390px 手机端纵向全宽堆叠（同意在上、拒绝在下）确保触控与长英文绝不截断。
     - 按钮文案严格保持 `t('consent.approve')` 与 `t('consent.deny')`。
  7. **底部信任注脚**：轻量文字说明「可随时在林言 ID 账户中心撤销授权」。
  8. **异常请求态**：`!request` 时展示居中 `LEmptyState` + `<h1>{{ t('consent.unknown') }}</h1>` + 返回账户中心主按钮。

---

### Stage 5：账户安全中心重构与子组件拆分

**目标**：将原 263 行单体 `src/views/AccountView.vue` 拆分为清晰的容器 + 6 个高质感业务面板，实现概念图 2A/2B 左侧的 Bento 秩序感，同时修复“局部操作触发整页骨架屏闪烁”的交互瑕疵。

#### 5.1 容器重构（`src/views/AccountView.vue`）
- 仅负责：监听路由 `section`（含 `watch(section, ...)` 确保切页必定刷新数据）、拉取对应接口、展示全局未验证邮箱琥珀横幅（`.ly-verify-banner`，含防重发按钮）、以及按 `section` 渲染对应子组件。
- 区分 `initialLoading`（首次拉取展示骨架屏）与 `actionBusy`（按钮局部提交锁定），避免点一下保存或撤销时整页消失重绘。

#### 5.2 六个子面板组件（`src/components/account/`）

1. **`AccountOverview.vue`**（Bento 双列网格，手机单列）：
   - `LPageHeader`（`eyebrow: t('brand')`，`title: t('account.overview')`，`description: t('tagline')`）。
   - **Bento Card 1（身份态势主卡，占比 7/12）**：
     - 头部：大号圆角头像（`56px`）+ 昵称 + 邮箱 + `LStatusBadge`（账号正常/停用 + 邮箱已验证/待验证）。
     - 中部：结构化关键信息行——**林言 ID**（等宽 `auth.user.id` + 一键复制按钮与「已复制」轻提示）、角色（`t('roles.' + role)`）、创建时间（`formatDate`）。
   - **Bento Card 2（安全快捷入口卡，占比 5/12）**：
     - 标题「快捷操作」，列出 4 个真实可点击卡片行（带左图标 + 文案 + 右箭头），分别路由至 `/account/profile`、`/account/security`、`/account/sessions`、`/account/grants`。
2. **`AccountProfile.vue`**：
   - `LPageHeader` + `LSectionCard`（`max-width: 640px`）：
     - 顶部水平展示默认头像预览 + 昵称实时预览 + 只读邮箱行（附说明首版邮箱不可修改）。
     - 昵称输入字段（带字符计数 `nickname.length / 80`）+ 保存主按钮。
3. **`AccountSecurity.vue`**：
   - `LPageHeader` + `LSectionCard`（`max-width: 640px`）：
     - 顶部精巧安全提示条（展示 `t('account.passwordPolicy')`）。
     - 当前密码、新密码、确认新密码 3 个带 `<Lock />` 前缀与显隐切换的输入框 + 新密码实时长度/字节校验提示 + 更新密码主按钮。
4. **`AccountSessions.vue`**：
   - `LPageHeader`（右侧 `#actions` 放「退出其他会话」次级按钮，仅当存在其他会话或列表非空时可用）。
   - 会话列表卡片（`LSectionCard` 内部用精致分割行展示每条会话，呼应概念图 2B）：
     - 左侧圆角容器内的 `<Monitor />` 图标。
     - 中间：标题（`当前会话` / `浏览器会话`）+ `LStatusBadge(tone="jade", pulse)`（仅当前会话显示）+ 副信息行（等宽短 ID `#a1b2c3d4` · 开始时间 · 最近活动时间）。
     - 右侧：非当前会话展示精致的次级危险按钮「退出登录」（`.el-button--danger.is-plain` 定制化）。
   - 空状态使用 `LEmptyState`。
5. **`AccountGrants.vue`**：
   - `LPageHeader` + 响应式 **2–3 列应用卡片网格**（`grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 16px`，呼应概念图 2A/2B）：
     - 每张卡片头部：基于 `client_name` 生成的首字母柔和渐变徽标（`38px`）+ 应用名 + 等宽 `client_id`。
     - 中部：已授予权限范围拆分为独立精致药丸胶囊（`openid`/`profile`/`email` 翻译后的清晰标签）+ 授权时间。
     - 底部：全宽清晰次级按钮「撤销授权」，点击走 `confirmAction`。
   - 空状态使用 `LEmptyState`。
6. **`AccountAudit.vue`**：
   - `LPageHeader` + 垂直时间线卡片：每条记录含左侧语义圆点与竖向连接线、事件名称、本地化完整日期时间（`tabular-nums`），右侧 `LStatusBadge`（`SUCCESS` 翡翠 / `FAILURE` 玫瑰红）。

---

### Stage 6：管理后台重构与子组件拆分

**目标**：将 `src/views/AdminView.vue` 升级为具备概念图 2A/2B 右侧水准的开发者级现代控制台，同时 100% 严守 E2E 交互与选择器契约。

#### 具体改动点

1. **容器重构（`src/views/AdminView.vue`）**：
   - 使用 `watch(section, ...)` 在切换 `users` / `applications` / `audit` 时重置页码为 1 并通过新的 `AbortController` 取消过时请求（修复原仅在 `onMounted` 加载一次的潜在体验问题）。
   - 页头顶部展示精巧计数摘要条（仅展示当前视图真实 `total` 总数等真实统计，绝无假 KPI）。
2. **新增 `src/components/admin/AdminUsersPanel.vue`**：
   - 搜索栏：圆角搜索输入框（前置 `<Search />` 图标、支持清空与回车检索）+ 清晰的搜索按钮。
   - 数据表格（外包 `.ly-table-scroll` 支持容器内横向平滑滚动，确保 390px 手机端不撑宽页面）：
     - 用户列：迷你头像 + 昵称 + 管理员角色微徽章（若 `ADMIN`）。
     - 邮箱列：清晰等宽/正文邮箱。
     - 邮箱验证列：`LStatusBadge`（`jade` 已验证 / `amber` 待验证）。
     - 状态列：`LStatusBadge`（`jade` 正常 / `rose` 已停用）。
     - 操作列：`Details` 按钮（精确文案 `t('admin.details')`）+ 非管理员显示 `Disable`/`Enable` 按钮。
   - **用户详情弹窗**：`<el-dialog class="linyan-dialog" :title="t('admin.userDetails')" width="min(560px, 94vw)">`，顶部增加头像+状态+角色概览卡，下方**严格保留 `<el-descriptions :column="1" border>` 且包含 `Linyan ID` 项**，完整兼容 E2E 断言。
3. **新增 `src/components/admin/AdminApplicationsPanel.vue` & `AdminApplicationDialog.vue`**：
   - 页头右侧主按钮：`<button class="primary-button compact-button" @click="open()"><el-icon aria-hidden="true"><Plus /></el-icon>{{ t('admin.create') }}</button>`（确保无障碍名称精确为 `Register app` / `登记应用`）。
   - **严禁在本页工具栏增加额外的 `LSelect` / `combobox`**，保持弹窗内客户端类型选择器为本页唯一 `combobox`。
   - 表格列：应用首字母徽章 + 名称、等宽 `client_id`、客户端类型药丸（`CONFIDENTIAL` / `PUBLIC`）、状态 `LStatusBadge`、操作列（编辑、启停、机密客户端重置密钥）。
   - 弹窗 `AdminApplicationDialog.vue`（`class="linyan-dialog"`）：
     - 分组表单字段，回调地址使用等宽 `<el-input type="textarea" :rows="3" />`，Scope 输入框下方附带一键参考说明，客户端类型使用升级版 `<LSelect>`（编辑态禁用并清晰展示说明）。
     - 确认复选框包裹在柔和琥珀描边确认盒（`.ly-confirm-strip`）中。
     - 一次性密钥盒（`.ly-secret-box`）：采用曜石深色等宽代码块风格 + 醒目「仅显示一次」警示标签 + 一键复制按钮与复制成功反馈。
4. **新增 `src/components/admin/AdminAuditPanel.vue`**：
   - 审计表格：事件名（配动作状态圆点）、等宽操作者与目标（带 `title` 完整悬停提示，长 UUID 优雅省略）、结果 `LStatusBadge`、本地化时间戳（`tabular-nums`）。
   - 分页条美化：居中/右对齐紧凑型 `<el-pagination>`，在浅色与深色模式下保持 crisp 1px 描边与高对比激活页。

---

### Stage 7：错误页、双语词条补齐与后端默认头像升级

1. **重构 `src/views/ErrorView.vue`**：
   - 居于 `CenteredLayout` 内，呈现大号等宽状态码（`403` / `404`）+ 精致圆形安全图标 + `<h1>` + 说明文案 + 主按钮「返回账户中心」与次级按钮「返回上一页」。
2. **同步更新 `src/locales/zh-CN.js` 与 `src/locales/en-US.js`**：
   - **仅做增量补充，不改既有 E2E 依赖文案**，确保两份文件 key 结构 100% 对称：
     - `auth`: `protocolBadge`, `passwordRules`, `charsProgress`, `goToLogin`, `verifySuccessTitle`, `mailSentTitle`
     - `consent`: `permissionsHeading`, `signingInAs`, `requiredScope`, `previouslyGranted`, `securityNote`, `authorizedBridge`
     - `account`: `quickActions`, `quickProfileDesc`, `quickSecurityDesc`, `quickSessionsDesc`, `quickGrantsDesc`, `copyId`, `copied`, `sessionId`, `activeNow`, `backToAccount`, `adminConsole`, `avatarNote`, `readOnlyEmail`
     - `admin`: `totalRecords`, `usersLead`, `applicationsLead`, `auditLead`, `clientId`, `secretWarning`
     - `common`: `goBack`, `copy`, `copied`
3. **升级后端默认 SVG 头像为曜石青瓷渐变（必做项）**：
   - 编辑 [`server/src/main/java/com/linyan/id/account/AccountController.java`](../server/src/main/java/com/linyan/id/account/AccountController.java) 的 `avatar(@PathVariable String id)` 方法（第 152–165 行），保持接口路径、UUID 校验、`image/svg+xml` 响应头与 `CacheControl` 缓存策略完全不变，将 SVG 字符串升级为新版曜石青瓷线性渐变与柔和描边：
     ```java
     String svg =
         "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 96 96' width='96' height='96'>"
             + "<defs><linearGradient id='g' x1='0%' y1='0%' x2='100%' y2='100%'>"
             + "<stop offset='0%' stop-color='#0A1319'/>"
             + "<stop offset='52%' stop-color='#0E2429'/>"
             + "<stop offset='100%' stop-color='#0F9D7A'/>"
             + "</linearGradient></defs>"
             + "<rect width='96' height='96' rx='24' fill='url(#g)'/>"
             + "<rect x='2' y='2' width='92' height='92' rx='22' fill='none' stroke='#2DD4BF' stroke-opacity='0.28' stroke-width='1.5'/>"
             + "<text x='48' y='58' text-anchor='middle'"
             + " font-family='Inter, -apple-system, BlinkMacSystemFont, sans-serif'"
             + " font-weight='600' font-size='30' letter-spacing='1.5' fill='#F3F6FA'>"
             + letter
             + "</text></svg>";
     ```

---

## 6. 验收与回归检查清单

全部 Stage 完成后，执行 Agent 必须按以下顺序运行完整校验并检查实拍截图：

1. **前端静态检查与生产构建**：
   ```powershell
   npm run lint
   npm run build
   ```
   确认零 ESLint 错误、零 `vue/no-v-html` 违规、零 `.ts` 文件、Vite 打包通过。
2. **后端编译与集成测试（验证 SVG 头像改动及整体后端回归）**：
   先确保 `npm run dev:services` 运行，再执行：
   ```powershell
   ./server/mvnw.ps1 -q verify
   ```
   确认全部 10 项后端集成测试 0 失败、0 错误、0 跳过。
3. **全量 Playwright E2E 回归（独立库 5174 / 8082）**：
   ```powershell
   npm run e2e:services
   npm run test:e2e
   ```
   确认全部 13 组 E2E 回归 100% 通过（覆盖 16 个路由 × 双语 × 明暗 × 390px 手机 × 768px 平板 × 1280px 桌面 × 减少动效 × 键盘焦点 × 系统主题跟随 × 授权页双语明暗拒绝回调）。
4. **视觉人工复核**：
   - 逐张检查 `test-results/account-zh-CN-light.png`、`account-zh-CN-dark.png`、`account-en-US-light.png`、`account-en-US-dark.png`、`admin-dialog-tablet-dark.png`，以及实测补充检查 `/login`、`/consent` 在桌面与手机明暗模式下的排版、长英文换行、浮层主题、曜石青瓷渐变头像与文字对比度。

---

## 7. Stage 6–7 实施验收记录（2026-12-11）

- Stage 6 已完成：管理容器与用户、应用、应用弹窗、审计四个业务组件拆分；搜索、分页、栏目切换、请求取消及局部操作状态均已接入真实接口。
- 应用登记、编辑、启停、机密客户端密钥重置与一次性密钥复制均已完成端到端验证，保留原有管理页无障碍名称及唯一客户端类型选择器契约。
- Stage 7 已完成：403/404 错误页与恢复操作、中英文增量词条、曜石青瓷默认 SVG 头像；头像接口、UUID 校验、响应类型与一天缓存策略保持原契约。
- 已清理 `layouts.css` 中旧后台与错误页样式，`tokens.css` 不再含过渡别名；表格条纹色使用双主题语义变量。
- `npm run lint`、前端 Prettier 检查与 `npm run build` 通过。构建仍有 Element Plus 单个产物超过 500 kB 的体积提示。
- `./server/mvnw.ps1 -q verify`：11 项测试通过，0 失败、0 错误、0 跳过，包含新增头像响应与缓存回归。
- `npm run test:e2e`：23 项通过，覆盖既有 P0 流程与新增管理操作、栏目导航、分页、错误页恢复；补充审计表格无翻译警告断言。
- 中英文 251 个词条键完全对称；额外 120 个视觉检查点覆盖后台、弹窗、浮层、错误页、账户头像与登录页在双语、明暗主题及 390/768/1280px 三种宽度下的显示，未出现页面横向溢出、运行异常或翻译警告。
- 本次隔离回归使用 `linyan_e2e` 数据库、5176 前端与 8082 后端，以避开已有开发服务；标准 E2E 脚本的默认端口配置保持不变。

## 8. 最终 UI 收尾验收（2026-12-11）

- 后台用户表、审计表最小宽度调整为 760px，应用表为 855px；同步收紧列宽与操作间距，状态列保留完整英文单行文案。在 1280px 桌面宽度的双语、明暗组合中，三张表内外层可视宽度与滚动宽度均为 958px，无右侧裁切；窄屏保留容器内横向滚动。
- 手机与平板认证顶栏补齐 Element Plus 常规文字颜色并提高偏好触发器选择器优先级；浅色主题的深色顶栏图标及悬浮状态均保持品牌面板文字色。认证说明使用均衡换行，移动工作台导航隐藏原生滚动条轨道。
- 应用状态徽章移除重复图标；403/404 图标继承对应语义色并使用柔和同色底面与边框；标准权限链接左对齐；审计操作者与目标为空时显示 `—`。
- 修复客户端类型选择器关闭后吞掉 Escape 的问题：弹窗表单在捕获阶段处理按键，展开时保留下拉框默认关闭行为，收起后再次按 Escape 关闭弹窗；提交期间保持锁定。端到端回归包含连续两次 Escape 与 1280px 三表完整宽度断言。
- 全量校验通过：`npm run lint`、`npm run build`、`./server/mvnw.ps1 -q verify`（11 项，0 失败/错误/跳过）、`npm run test:e2e`（23 项）。前端 Prettier 检查通过；构建仍有既有 Element Plus 单包超过 500 kB 的提示。
- 补充 120 个双语、明暗及 390/768/1280px 视觉检查点，包含表格内外层宽度、顶栏图标颜色与悬浮态、导航滚动条、错误页语义色、权限链接位置和 Escape 交互；全部通过，无运行异常或翻译警告。代表性截图保存在 `.local/ui-final-screenshots/`。
