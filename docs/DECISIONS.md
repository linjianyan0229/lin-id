# P0 产品与技术决策

记录日期：2026-12-09。状态：首版实施基线；目标环境参数待部署前配置。

## 首版范围

P0 指阶段 0–7；包含工程初始化、账号、标准授权、用户中心、最小后台、真实联调与部署交付。P1 才包含更换邮箱、头像上传、MFA、Passkey、原生 App 示例、第三方登录及开发者自助接入。

首版邮箱加密码注册；注册开关由服务端控制。用户持有独立 UUID，邮箱在去除首尾空白后按项目约定整体小写并加唯一约束；不移除加号、不改写点号。角色为 USER/ADMIN，状态为 ACTIVE/DISABLED，邮箱验证单独记录。未验证用户可登录并重新发送验证邮件，不能向外部应用授权。默认头像由编号生成，昵称可编辑。公开注册不接受角色和账号状态。

## 技术基线

- 前端 Vue 3、Vite、Element Plus、JavaScript；Vue Router、Pinia、Vue I18n、Axios；禁止 TypeScript 源码。中英双语，浅色/深色/系统主题。
- 后端 Java 17、Spring Boot 3.5.16；Spring Security、Authorization Server、Spring Session 版本由 Boot BOM 管理，不独立覆盖。当前 JDK 17 可直接使用，避免为初始化增加大版本迁移。
- PostgreSQL 17、Spring JDBC、Flyway。框架客户端、授权、同意与会话沿用框架 JDBC schema；账号、邮箱、凭据、凭证与审计分别建表。
- Maven 3.9.12；依赖锁定到 package-lock.json 和 Boot BOM。前端 Node 要求以所选 Vite engine 为准；记录实际验收版本。
- 模块化单体，一个后端与一个数据库。账号、认证、应用、授权、会话、审计、邮件和管理用例分包。

依据：Spring Boot 3.5 system requirements、Spring Authorization Server configuration model/core components/PKCE guide（2026-12-09 查询官方文档）。公开客户端不签发刷新令牌；机密客户端可使用轮换刷新令牌。

## 环境与配置

| 环境 | 页面与业务接口 | issuer | 邮件 |
| --- | --- | --- | --- |
| 本地 | http://127.0.0.1:5173；/api/v1 经 Vite 代理至 8080 | http://127.0.0.1:5173 | 本地 SMTP 1025，收件箱 HTTP 8025 |
| 测试 | 独立 HTTPS 同源域名，部署时填写 | 与测试公开 origin 一致 | 独立 SMTP 测试账户 |
| 正式 | 独立 HTTPS 同源域名，部署时填写 | 与正式公开 origin 一致，上线后固定 | 正式 SMTP 与经验证的发信域 |

本地协议端点也经 Vite 代理，避免同一浏览器会话在两个 origin 间切换。示例网站位于 http://127.0.0.1:3001，另一个隔离客户端位于 3002。测试和正式的域名、SMTP 凭据、数据库和部署主机尚未提供；以环境变量注入，禁止把占位域名当作已部署结果。无此信息不阻塞本地初始化，阻塞目标环境验收。后端配置从进程环境读取，开发启动脚本加载根目录 .env；生产不依赖前端环境变量保存密钥。

## 身份、授权与会话

平台管理身份、登录、资料授权；应用自己维护订单、会员、内容与业务权限。应用使用 issuer + sub 绑定用户，禁止用可变邮箱作主键。管理员登记机密或公开客户端；回调精确匹配，正式必须 HTTPS，本地只允许 loopback HTTP。

授权码加 PKCE，要求 S256、state 与 nonce；协议端点由框架提供，以 discovery 为准。不提供密码授权、隐式授权、动态客户端注册。openid 始终只表达身份；profile 返回昵称与默认头像；email 返回邮箱和验证状态；不把平台角色授权为应用业务权限。

账号注册 → 验证邮件 → 平台登录 → 授权端点 → 已验证且启用的用户 → 同意/拒绝 → 已登记回调 → 客户端库验证 state/nonce/签名/issuer/audience/有效期。新增范围再次确认。撤销删除该应用的同意与可刷新授权。禁用用户/客户端撤销相关授权和会话。

平台 UI 使用 HttpOnly、SameSite=Lax 会话 Cookie，正式 Secure；写接口校验 CSRF，登录后更换会话标识。平台不向 localStorage 保存令牌。授权码 2 分钟，Access Token 5 分钟，机密客户端 Refresh Token 7 天且轮换，平台空闲会话 30 分钟。改密保留当前会话并撤销其他会话和刷新资格；密码重置撤销所有会话和刷新资格。

退出应用只清理应用会话；退出平台只清理当前平台会话；撤销授权删除同意并阻止旧令牌刷新。外部资源离线校验的已发 JWT 最长仍可用 5 分钟，平台 UserInfo 额外检查授权和账号状态。首版不承诺所有外部应用统一立即退出。签名密钥持久化到服务端受控路径，生产由运维提供和备份。

## 页面与 API 契约

| 页面 | 路由 | 访问 |
| --- | --- | --- |
| 登录、注册 | /login、/register | 公开，注册受开关控制 |
| 验证、找回、重置 | /verify-email、/forgot-password、/reset-password | 公开，凭证有期限且单次使用 |
| 授权确认 | /consent | 登录且邮箱已验证 |
| 概览、资料、安全、会话、授权、安全记录 | /account 及子路由 | 当前用户 |
| 用户、应用、审计 | /admin/users、/admin/applications、/admin/audit | 管理员，服务端逐项鉴权 |
| 无权限、未找到、服务错误 | /forbidden、其他未知路由与错误状态 | 双语主题与重试入口 |

业务接口前缀 /api/v1。成功返回 JSON 资源或 { items, total, page, size }；创建用 201，统一受理用 202，无内容删除用 204。错误使用 { code, fieldErrors?, requestId }，前端按稳定 code 翻译，服务端不把堆栈或数据库信息返回用户。401 表示未登录，403 表示权限/CSRF/邮箱验证限制，400 参数或凭证格式错误，409 资源冲突，429 限流，503 邮件等暂不可用。OAuth/OIDC 错误保留标准结构，不包业务响应。

稳定错误码：VALIDATION_ERROR、REGISTRATION_CLOSED、EMAIL_IN_USE、INVALID_CREDENTIALS、AUTH_REQUIRED、ACCESS_DENIED、CSRF_INVALID、EMAIL_UNVERIFIED、ACCOUNT_DISABLED、TOKEN_INVALID、CURRENT_PASSWORD_INVALID、NOT_FOUND、CONFLICT、RATE_LIMITED、MAIL_UNAVAILABLE、INTERNAL_ERROR。找回密码/公开重发采用统一 202 反馈，避免泄露账号是否存在；已登录用户在账户页看到自己的验证状态。

时间以 UTC 时间点存储并返回 ISO 8601；前端按用户浏览器时区及当前语言显示。列表分页默认 20，最大 100；输入在服务端校验，关键状态变更、凭证消费与唯一性使用事务和约束。

## 完成记录

P0-00 的产品、技术与接口边界已形成记录。P0-01–07 必须按实际构建、真实流程、测试和目标环境结果勾选，不能用本文的设计代替功能完成。
