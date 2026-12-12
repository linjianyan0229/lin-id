# OIDC 接入

平台使用 Spring Authorization Server 的授权码流程。客户端可由管理员登记，或由已验证邮箱的用户在「应用对接」自助创建；接入应用负责自己的业务权限，以 issuer + sub 绑定账号。不要把邮箱作为不可变主键，也不要把平台 ADMIN 角色当作应用权限。

发现入口为公开 issuer 下 /.well-known/openid-configuration。其他端点从发现文档取得；本地实际为 /oauth2/authorize、/oauth2/token、/oauth2/jwks、/userinfo、/oauth2/revoke、/oauth2/introspect。不要给协议请求套业务 API 结构或 CSRF 请求头。

| 配置 | 首版要求 |
| --- | --- |
| response_type | code |
| PKCE | 每次随机 verifier，S256 challenge，所有客户端强制 |
| state / nonce | 每次随机并与本地会话绑定，回调时验证 |
| redirect_uri | 与已登记值逐字匹配；正式 HTTPS，本地只允许 loopback HTTP |
| PUBLIC | token 请求不带密钥，client_id + verifier，不签发 Refresh Token |
| CONFIDENTIAL | client_secret_basic；密钥只保存在服务端；可轮换刷新 |
| 授权码 / Access Token / Refresh Token | 2分钟 / 5分钟 / 7天 |
| 平台会话 | 空闲30分钟；正式 Secure、HttpOnly、SameSite=Lax |

openid 提供 sub；profile 提供 name 与 picture（绝对 URL，自定义头像含版本参数；已签发令牌的声明不变，重新请求 UserInfo 可取得最新头像）；email 提供 email 与 email_verified。ID Token 用于登录身份，Access Token 用于 UserInfo 等资源接口。只请求所需范围，校验最终 scope，不推定请求过就一定获准。示例与回归使用成熟 openid-client，校验 state、PKCE、nonce、签名、issuer、audience、有效期及 UserInfo sub 一致性。

浏览器先访问授权端点，需要时进入平台登录；成功后完整导航回框架保存的授权请求，不能用 SPA 路由替代协议导航。未验证邮箱不能授权；应用名及资料范围由服务端提供。新增范围要求重新确认。拒绝返回 access_denied 并保持原 state，不能据此建立应用会话。

## 可运行示例

### 工作台自助接入

1. 登录并验证邮箱，进入 `/account/apps`，填写应用名称、主页 URL 和可选图标。管理员可以关闭自助创建或调整每人配额；停用锁只能由管理员解除。
2. 默认生成机密客户端、Client ID、一次性 Client Secret，以及 `{主页}/api/auth/linyan/callback`（后端）和 `{主页}/auth/callback`（前端）两个精确回调。可以在保存前微调同源路径，本地同 host 回环地址允许不同端口。
3. 复制凭据或 `.env`。Client Secret 仅在创建/重置时交付，关闭后不会再次显示；丢失时重置，旧令牌随之失效。
4. 从页面公开端点摘要取得 discovery URL，使用成熟 OIDC 客户端执行授权码 + PKCE，校验 state、nonce、签名与回调。授权页会显示应用图标和主页；授权后可在「已授权应用」中撤销。

两个回调是供不同接入架构选择的已登记地址，一次流程只使用一个。BFF/服务端应用在后端完成 token 交换并将 Secret 放在服务端；纯浏览器 SPA 应在高级设置选择 PUBLIC，使用 PKCE，不签发 Refresh Token。前端回调地址不代表可以将机密客户端的 Secret 写入前端代码、VITE_ 变量或 localStorage。

修改应用配置会撤销该客户端既有授权和同意；停用后不能继续授权或刷新，重新启用需要重新授权。删除应用会清除凭据、图标、授权与同意。上传图标仅支持 PNG/JPEG/WebP，最大 256 KB、16–1024 像素。

examples/oidc/server.js 是独立 Node.js 网站，CLIENT_ID、CLIENT_SECRET、ID_ISSUER、EXAMPLE_PORT、EXAMPLE_ORIGIN、EXAMPLE_SESSION_SECRET 通过服务端环境注入；本地 setup:local 自动写入示例凭据，启动方法见 README。

示例一默认 3001，示例二默认 3002，使用不同 client_id、密钥和本地会话 Cookie。它们复用平台登录态，但各自同意与撤销隔离。示例使用内存会话，仅作为接入参考；实际业务应用需选择自己的持久化会话存储、稳定密钥和生产 HTTPS 配置。

## 撤销和退出

- 退出当前应用只清除当前应用会话。
- 退出平台只清除当前平台会话，不代表所有应用已退出。
- 撤销应用授权删除该用户与该应用的同意和令牌，旧令牌不能刷新，UserInfo 实时拒绝。
- 改密保留当前平台会话，撤销其他会话与全部应用刷新资格；重置撤销全部平台会话和刷新资格。
- 停用用户阻止登录/授权并清除会话和授权；停用应用阻止接入与刷新，重新启用后要重新授权。
- 外部资源离线验证 JWT 时，撤销后的令牌可能在剩余 5 分钟有效期内仍被接受；需要即时失效时应接入在线状态检查。

## 签名密钥

私钥由受控持久文件加载，JWKS 只提供公钥。轮换先预发布新公钥，等待接入方 JWKS 缓存更新，再切换签发并保留旧公钥；操作见 RUNBOOK。接入方应支持基于 kid 的公钥刷新，不能永久固定一份 JWKS。
