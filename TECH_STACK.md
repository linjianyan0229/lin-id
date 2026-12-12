# 林言 ID 项目技术栈与使用文档

本文描述已落地的实际技术栈、实现约定和本地运行方法。P0 首版已初始化并通过构建及回归；部署环境参数仍按目标环境注入。强制规则见 [PROJECT_RULES.md](./PROJECT_RULES.md)。

功能实施顺序、首版验收和后续扩展安排见 [PROJECT_PLAN.md](./PROJECT_PLAN.md)。

## 1. 技术栈

| 层级 | 技术 | 用途 |
| --- | --- | --- |
| 前端框架 | Vue 3 | 页面与业务组件，使用 Composition API |
| 构建工具 | Vite | 开发服务器与生产构建 |
| 组件库 | Element Plus | 表单、表格、弹窗、反馈和基础控件 |
| 语言 | JavaScript | 页面逻辑、组件和工具函数；不使用 TypeScript |
| 路由 | Vue Router | 页面导航、路由守卫和元信息 |
| 国际化 | Vue I18n | 中文/英文消息、切换和格式化 |
| 状态管理 | Pinia | 用户会话、语言、主题和应用状态 |
| 网络请求 | Axios | 请求封装、鉴权、错误和取消处理 |
| 样式 | CSS / SCSS | 主题变量、响应式布局和组件覆盖 |
| 图标 | Element Plus Icons 或统一图标集 | 操作和状态表达 |
| 代码质量 | ESLint、Prettier | 代码检查与格式统一 |

新增前端源码使用 `.js` 和 `.vue` 文件，配置也使用 JavaScript。禁止新增 `.ts`、`.tsx` 文件或引入 TypeScript 工作流；依赖包自带类型声明不受影响。Vue 组件统一使用 `<script setup>`。

## 2. 依赖安装

运行与开发依赖均已在 package.json 中声明：

    npm ci

Node.js 至少 22.12，实际验收版本见第 13 节；用 package-lock.json 复现依赖。项目已初始化 ESLint、Prettier 与 JavaScript 配置。

动效优先采用 CSS Transition 和 Vue Transition。只有交互需求确实需要时再增加动画库。

## 3. 推荐目录

    src/
      api/                 请求实例及 auth、applications 等接口
      assets/styles/       variables.css、theme.css、Element Plus 覆盖样式
      components/common/   LSelect、LMultiSelect、LRemoteSelect、LDialog 等
      components/business/ 业务专用组件
      composables/         useTheme.js、useLocale.js、useRequest.js
      layouts/             页面布局
      locales/             zh-CN.js、en-US.js、index.js
      router/index.js
      stores/              auth.js、app.js、theme.js
      utils/
      views/               按 auth、account、admin 等业务域组织
      App.vue
      main.js
    PROJECT_RULES.md
    TECH_STACK.md

## 4. 应用初始化

在 src/main.js 创建 Vue 应用，并注册路由、Pinia、Vue I18n 和 Element Plus。全局引入 Element Plus 基础样式及项目主题变量，之后挂载应用。可改用按需加载，但需保持统一主题变量和组件覆盖样式。

## 5. Vue 组件规范

组件使用 `<script setup>`、Composition API 和 JavaScript。通过 Vue I18n 的 useI18n 获取 t 函数；模板内产品界面文案均从词条读取。props、事件和插槽保持精简，公共组件说明其用途和用法。视图、API 请求、状态和格式化逻辑按职责分开。

示例结构：

    <script setup>
    import { ref } from 'vue'
    import { useI18n } from 'vue-i18n'

    const { t } = useI18n()
    const loading = ref(false)
    </script>

    <template>
      <el-button :loading="loading">{{ t('common.actions.submit') }}</el-button>
    </template>

## 6. Element Plus 和统一下拉框

Element Plus 是 Web 基础组件库。业务代码使用公共组件封装基础交互，集中管理默认尺寸、样式、无障碍属性、加载和错误反馈。

选择控件由项目公共组件实现，内部基于 Element Plus 的 el-select 等控件。按需求提供 LSelect、LMultiSelect、LRemoteSelect、LTreeSelect 等统一入口，选项结构建议为 label、value、disabled。组件统一支持国际化、占位符、清空、禁用、加载、空状态、键盘操作和主题样式。

下拉面板使用统一 popper class 与 CSS 变量管理层级、圆角、阴影、间距和选中/悬浮状态；弹层在暗色模式下需同步更新。页面不得使用原生 select/option，不得自行复制下拉样式。

语言、主题和用户操作菜单使用基于 `el-dropdown` 的公共封装 LDropdown，沿用统一的浮层样式。公共样式放在全局样式文件，覆盖挂载到 `body` 的浮层；页面局部 scoped 样式不承担这类覆盖。封装应透传必要属性、事件和插槽，保持 v-model、焦点和键盘行为。

## 7. 中文/英文国际化

将中文和英文消息分别保存在 src/locales/zh-CN.js 与 src/locales/en-US.js，通过 src/locales/index.js 创建 Vue I18n 实例。两种语言必须维护相同的 key 结构。

    common: { actions: { save: '保存' } }
    auth: { login: { title: '登录林言 ID' } }

英文词条保持相同 key，例如 common.actions.save 和 auth.login.title。页面通过 t('auth.login.title') 显示文案。用户选择写入本地持久化；初次进入按保存值、产品默认值和浏览器语言策略确定。切换时即时更新页面。日期、时间、数字按当前语言格式化。路由标题、验证和动态提示也走词条，新增功能须同时补齐中英文。

统一使用 `zh-CN` 和 `en-US`，读取已保存值时校验支持范围；没有有效选择时，浏览器中文映射为 `zh-CN`，其余映射为 `en-US`，缺失词条回退到 `zh-CN`。初始化设置 `legacy: false`，全站切换修改全局 locale。

在根组件通过 `el-config-provider` 的 locale 绑定 Element Plus 语言包，并随全局语言响应式变化：`zh-CN` 对应 `element-plus/es/locale/lang/zh-cn`，`en-US` 对应 `element-plus/es/locale/lang/en`。使用日期控件时补齐 Day.js 所需语言资源，避免业务文案已切换而日期控件仍保留旧语言。

语言切换还需更新 `document.documentElement.lang`、浏览器标题、选项和验证消息。动态选项和校验规则使用 computed 或等效响应式逻辑生成；接口返回稳定错误码，由前端映射词条。用户内容、邮箱和应用名称保持原值。

## 8. 主题系统

主题模式为 light、dark、system，默认 system。用户选择保存在本地；system 通过 prefers-color-scheme 跟踪系统变化。将当前模式应用于 document.documentElement，并统一驱动 CSS 变量和 Element Plus 暗色变量。

颜色、文字、边框、阴影、圆角和层级集中维护在样式变量文件。html.dark 或等效主题选择器覆盖深色变量。主题逻辑尽早初始化，避免首屏闪烁。下拉浮层和弹窗要检查其挂载位置，确保继承正确主题。

引入 `element-plus/theme-chalk/dark/css-vars.css`，使用 `html.dark` 激活暗色变量；项目覆盖样式在组件库样式之后加载。区分用户选择的 mode 和实际生效的 resolvedTheme，读取存储时校验 light/dark/system。系统偏好监听应只有一个受控来源，卸载时清理，避免多次调用 composable 重复注册监听器。主题切换保留输入和当前页面状态。

## 9. 路由、接口和会话

- 路由页面按业务域拆分，使用懒加载；标题采用 meta.titleKey 国际化 key。
- Vue Router 守卫统一处理需要登录的路由；切换语言时同步更新浏览器标题。
- Axios 实例集中在 src/api/http.js，统一管理基础地址、会话凭据、错误提示与会话过期处理；令牌刷新行为按后端最终认证方案实现，避免并发刷新或无限重试。
- 语言和主题属于可持久化偏好，不能直接照搬其存储方式保存长期认证凭据。会话和令牌存储策略在后端接入时统一确定。
- 各业务接口按域拆分文件。远程搜索或视图卸载时取消请求或忽略过期响应。
- 所有写入操作显示加载状态并阻止重复提交；反馈文字使用国际化。

## 10. 动效与响应式实现

- 页面与组件过渡优先使用 Vue Transition、TransitionGroup 和 CSS。
- 使用 transform、opacity 实现常见反馈；缩短交互等待，避免阻塞登录和授权流程。
- 提供 prefers-reduced-motion 降级规则。
- 使用 CSS Grid/Flex 和响应式断点适配桌面、平板与手机，避免页面固定宽度和英文文本溢出。
- 对骨架、空状态、错误提示、成功反馈建立统一样式。

## 11. 常用命令

    npm install
    npm run dev
    npm run build
    npm run preview
    npm run lint

package.json 的 scripts 至少提供 dev、build、preview、lint 命令；依赖和版本以项目实际 package.json 为准。

建议分别映射到 `vite`、`vite build`、`vite preview`、`eslint .`。实际脚本以根目录 package.json 为准，安装使用 npm ci。独立浏览器环境使用 npm run e2e:services 与 npm run test:e2e。

## 12. 新页面交付检查

1. 中文、英文均完整，切换后当前页面即时更新。
2. 无硬编码用户文案；路由标题、验证和反馈已国际化。
3. 所有下拉选择都使用公共组件。
4. 浅色、深色、跟随系统三种模式下页面及浮层可读。
5. 加载、空、错误、禁用和提交中状态完整。
6. 桌面、平板、手机布局稳定，长英文不会截断关键内容。
7. 动效流畅，且响应减少动效设置。
8. 键盘操作、焦点状态和文本对比度满足基本可访问性。

## 13. 后端与实际验收版本

后端为 Java 17 + Spring Boot 3.5.16 的模块化单体，Spring Security 6.5.11、Authorization Server 1.5.8、Spring Session JDBC 3.5.7 由 Boot BOM 管理。数据库 PostgreSQL 17.12、Spring JDBC 与 Flyway，账号、应用、授权和会话均使用数据库持久化。

本次实际验收：Node 26.13.1、npm 11.20.0、Java 17.0.21.0.3、Maven 3.9.12；Vue 3.5.47、Vite 7.3.8、Element Plus 2.14.9、Vue Router 4.6.5、Vue I18n 11.4.27、Pinia 3.0.4、Axios 1.22.0。package-lock.json 锁定完整依赖树，后续使用 npm ci 复现。前端页面按路由懒加载，组件库、Vue 与 HTTP 依赖分包。

平台业务接口采用会话 Cookie + CSRF；外部应用采用 OIDC 授权码 + S256 PKCE。开发与正式均同源访问，密钥不进入前端变量。实际启动、管理员初始化和独立测试命令见 [README](README.md)，协议与配置见 [docs/OIDC.md](docs/OIDC.md) 和 [docs/RUNBOOK.md](docs/RUNBOOK.md)。
