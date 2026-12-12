# 业务接口

业务路径以 /api/v1 开头，JSON 请求与资源响应。平台采用服务端会话 Cookie，浏览器不能自行保存平台 Access Token。先 GET /auth/csrf 获取 token、headerName；所有写入携带返回的请求头，并保持会话 Cookie。登录与退出后重新获取 CSRF。登录使用 application/x-www-form-urlencoded，其余业务写接口使用 JSON。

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
| GET | /account/grants | 当前用户授权：client_id,client_name,authorities,granted_at | 200 数组 |
| DELETE | /account/grants/{clientId} | 撤销自己对此应用的授权及刷新资格 | 204 |
| GET | /account/audit | 最近 50 项安全事件 | 200 数组 |
| GET | /consent | clientId,scope 查询参数；当前授权请求的展示资料 | 200 |
| GET | /avatar/{uuid} | 默认 SVG 头像 | 200 SVG |

用户对象包含 id、nickname、email、verified、status、role、locale、createdAt、avatar，不返回密码哈希。邮箱去首尾空白且整体小写；点号和加号保留。密码至少 12 字符且最多 72 UTF-8 字节；确认密码由表单核对，服务端独立验证实际密码规则。验证令牌 24 小时、重置令牌 30 分钟，数据库仅存 SHA256 且单次消费。

## 管理接口

以下路径仅 ADMIN 可用。status/secret/create/update 均要求 confirmed:true。前端确认框不替代服务端管理员校验。禁止管理员停用自己或其他 ADMIN，避免失去管理入口。

| 方法 | 路径 | 输入 / 返回 |
| --- | --- | --- |
| GET | /admin/users | q,page,size；分页搜索邮箱/昵称 |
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
