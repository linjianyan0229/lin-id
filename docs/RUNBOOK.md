# 运行、部署与恢复手册

决策基线见 DECISIONS.md。首版使用 Java 17、PostgreSQL 17、Spring Boot 3.5、Vue 3 和 Node.js 22.12+。DNS、正式主机、SMTP 账户和证书需由环境负责人提供；本地验证不代表生产验收。

## 本地运行

在 PowerShell 7 中执行：

    npm ci
    npm run dev:services

另外两个终端分别运行：

    npm run server
    npm run dev

页面 http://127.0.0.1:5173；邮件收件箱 http://127.0.0.1:8025；PostgreSQL 127.0.0.1:5432；SMTP 127.0.0.1:1025。首次初始化数据库可能需要等待。数据保留在 .local/postgres。安装依赖若提示构建脚本未获运行，可执行 npm install-scripts approve esbuild @embedded-postgres/windows-x64；服务也会自动修复 embedded-postgres 所需的本地链接。

首次创建唯一管理员和两个示例客户端：

    npm run setup:local
    npm run example
    npm run example:second

管理员随机密码保存在 .local/dev-admin.json，示例机密凭据在 .local/example-clients.json，均已加入忽略列表。示例网站地址分别是 http://127.0.0.1:3001 和 http://127.0.0.1:3002。该凭据仅供开发，不复用到测试或正式环境。公开客户端没有客户端密钥。停止时在各终端 Ctrl+C，数据库目录保持持久化。

## 配置

服务端从进程环境读取 DB_URL、DB_USERNAME、DB_PASSWORD、ID_ISSUER、ID_ORIGIN、ID_KEY_PATH、SMTP_HOST、SMTP_PORT、SMTP_USERNAME、SMTP_PASSWORD、SMTP_FROM。根目录 .env 可以由 scripts/server.ps1 在本地启动时加载。ID_KEY_PATH 使用绝对路径更易部署；当前路径基于 Java 工作目录，默认在 server 下运行时为 ../.local/signing.jwk。生产密钥由受控存储预先提供，禁止放在 VITE_ 前端变量中。

正式使用 prod profile：ID_ISSUER 和 ID_ORIGIN 都填相同的 HTTPS origin；DNS 和证书必须真实受控。数据库服务账号权限、网络、防火墙和 SMTP 发信域需在部署环境配置。默认 prod 仅绑定本机 loopback，仅信任回环地址的 Tomcat remote IP/protocol 头；本机 TLS 代理覆盖 X-Forwarded-For 为 remote_addr、X-Forwarded-Proto 为 https，并保留原始 Host。这样后端能设置 Secure Cookie，同时按实际客户端地址限流。禁止把后端端口直接暴露或信任客户端自带转发头。生产 Cookie 为 Secure、HttpOnly、SameSite=Lax，平台写接口校验 CSRF。SMTP 必须开启认证与 TLS。配置示例中的密码只供本地使用。

## 动态配置密钥与后台运维

`/admin/settings` 提供注册策略、SMTP 和 Cloudflare Turnstile 设置。修改需显式确认，当前实例提交后立即生效，多实例缓存最长 10 秒；所有操作记录脱敏审计。关闭公开注册不影响已有账号登录，关闭自助创建不妨碍用户管理已有应用。

生产启动必须设置 `ID_SETTINGS_KEY`，值为 32 字节随机密钥的 Base64。可在受控 PowerShell 中生成并直接交给密钥管理服务：

    [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))

该密钥用于 AES-256-GCM 加密数据库 SMTP 密码与 Turnstile Secret，独立于签名 JWK。不要放进前端变量、代码、日志或公开 Artifact；各实例使用同一值。开发未配置时在签名文件同目录自动生成 `settings.key`，独立 E2E 使用自己的 `.local/e2e/settings.key`。重启须保留该文件。

数据库备份包含应用图标和敏感配置密文，但不包含解密密钥。应通过密钥管理系统单独加密备份 `ID_SETTINGS_KEY`（本地为 settings.key），恢复演练同时验证 SMTP 密码/Turnstile Secret 可以解密。现有 `infra/backup.sh` 备份数据库和签名密钥，动态设置密钥需另行备份。替换密钥前须停写并用旧密钥解密、再以新密钥重加密；当前没有自动轮换命令，直接替换会导致已保存配置无法读取。

SMTP 默认回退启动环境；启用后台通道后支持 NONE/STARTTLS/SSL_TLS、认证、显示名、验证与重置专用发件邮箱，连接/读取/写入超时 5 秒。密码留空保留、勾选清除才移除。界面「发送测试邮件」使用当前草稿（不必先保存），本地可在 8025 收件箱核验。生产先测试 SMTP，再保存启用；若保存错误可关闭后台 SMTP 恢复环境通道。

Turnstile 默认关闭且不发外网请求。使用对应站点 Site Key 与 Secret Key，选择注册/登录/找回/重发保护场景；建议先验证注册场景，再开启登录保护。开启后缺 token、验证失败或服务不可用分别返回 CAPTCHA_REQUIRED、CAPTCHA_FAILED、CAPTCHA_UNAVAILABLE，不绕过校验。生产需允许后端访问官方 siteverify 及浏览器加载官方脚本；本地测试可设置 `ID_TURNSTILE_VERIFY_URL` 指向受控模拟服务，不在生产使用该覆盖。Secret 留空保留、只显示已保存状态。若错误配置阻断登录，可在受控数据库事务中将 `turnstile.enabled` 设为 `false`，等待最多 10 秒缓存更新后进入后台修正；保留操作记录。

## 正式管理员首次引导

在受控一次性执行环境注入 ADMIN_EMAIL、ADMIN_PASSWORD 和 bootstrap profile，运行后端一次。首位管理员存在时引导会拒绝，成功后程序退出。密码至少 12 字符，不超过 72 UTF-8 字节。立即移除管理员密码和 bootstrap profile；正式服务使用 prod。需要同时执行生产检查时可启用 prod,bootstrap，并把引导实例 PORT 设为独立端口。公开注册不接受管理员角色。

## 构建与发布

    npm ci
    npm run lint
    npm run build
    npm run test:e2e
    ./server/mvnw.ps1 -q verify

dist/ 作为静态资源发布，server/target/linyan-id-0.3.1.jar 作为 Java 服务发布。Nginx 示例见 infra/nginx.conf。SPA 页面回落 index.html，协议端点和业务接口代理到 Java；令牌、授权、用户信息、登录和管理响应不得被代理缓存。HTTPS、HSTS、响应大小与基础限流在网关实施。健康探针只暴露 UP/DOWN，不公开细节。私钥和日志目录只授予服务账号必要权限。

发布先备份数据库和签名密钥，再执行向前兼容迁移，部署兼容的应用包，执行健康检查和真实流程验收。Flyway 自动迁移；禁止修改已经执行的迁移。失败时停止新应用、保存日志，评估前向修复；不要直接回退已执行的数据库结构。保留旧版本应用包，仅在数据结构兼容时切回。

## 备份与恢复

PostgreSQL 客户端通过 PGHOST、PGPORT、PGDATABASE、PGUSER、PGPASSFILE 连接，数据库密码由受控配置提供：

    pg_dump --format=custom --no-owner --file=linyan.dump
    pg_restore --list linyan.dump

单独加密备份 JWK 文件，数据库 dump 不含文件密钥。将备份置于不同权限域的加密存储，记录日期、版本、操作者、校验值与保留期。恢复到全新隔离数据库，不覆盖生产：

    createdb linyan_recovery
    pg_restore --no-owner --dbname=linyan_recovery linyan.dump

指向恢复库和备份的稳定签名密钥启动同版本后端，检查 Flyway、账号/应用/授权数量、管理员登录、JWKS kid、OIDC 回调和 UserInfo。确认恢复后由负责人安全清理恢复环境。至少每季度与重大上线前演练一次，记录实测结果；不通过删除当前开发目录或生产数据来模拟恢复。

## 监控与保留

外部系统轮询 /actuator/health，采集数据库连接、磁盘、CPU、内存、5xx、429、邮件失败与备份日期。重要操作写审计，包含操作者、目标、动作、结果和时间，避免密码与完整令牌。请求返回 X-Request-ID 便于定位。验证凭证和过期限流每小时清理。V6 起 audit_event 与 app_access_event 均保留 365 天，每小时删除超过保留期的记录。生产日志滚动保留 14 天、总量 1GB。

签名文件支持一个活动私钥与多个公钥的 JWKSet，并兼容最初单 RSA JWK。轮换分 prepare/activate/retire，先发布后签发，保留重叠窗口，详见下节。Access Token 最长 5 分钟，机密客户端刷新令牌轮换，公开客户端不启用刷新；改密、重置、停用和撤销会使对应刷新资格失效。离线 JWT 的外部资源可能在剩余有效期内仍接受旧令牌，平台 UserInfo 进行实时账号与授权检查。

## 待目标环境验收

正式域名、SMTP、HTTPS、目标网关、监控告警和备份存储尚未提供。上线前须在目标环境验证注册邮件、重置邮件、真实授权回调、撤销授权、账户中心、管理接口权限与恢复演练，不能以本地通过代替。

## 签名密钥的实际操作

生产首次在受控目录初始化：

    node scripts/signing-keys.js init <absolute-key-path>

文件仅允许服务账号读取；Windows 需设置相应 NTFS ACL（mode 0600 只在支持的平台有效）。生产缺少密钥时拒绝启动。不要在运行中直接覆盖私钥；加载采用启动时快照，因此每一步需要受控重启或逐实例滚动。

1. 备份当前密钥与数据库，记录操作者、当前 kid、版本和时间。
2. 执行 prepare <key-path>，生成 .next 私钥并把新公钥加入现有 JWKSet；原私钥仍用于签发。
3. 重启/滚动全部实例，使 JWKS 先发布新旧公钥。验证发现配置、公钥列表及没有私钥字段。至少等待接入方最长 JWKS 缓存周期，并验证主要客户端已能取得新 kid。
4. 执行 activate <key-path> 并重启/滚动：用新私钥签发，旧公钥继续保留；.next 在成功切换后删除。
5. 在最后一次旧密钥签发的所有 JWT 到期、允许时钟偏差和客户端缓存窗口结束后，执行 retire <key-path> <old-kid> 并重启。默认至少留 24 小时并确认实际最长 JWT 有效期；不能仅按 Access Token 的 5 分钟决定删除时间。
6. 每步仅记录 kid、时间与操作者，不打印私钥或令牌；验证失败恢复备份文件并受控重启。所有节点必须使用一致密钥环，不要各自生成不同密钥。

## 已执行的本地恢复演练

2026-12-09 已用 PostgreSQL 17.12 官方发行二进制中的 pg_dump/pg_restore 完成恢复；工具压缩包由发布方 SHA256 校验。备份与私钥保存在被忽略的 .local 路径，不进入代码或静态资源。

复现时先启动 dev:services 与 e2e:services，准备 PostgreSQL 17 客户端工具（Windows 默认路径 .local/pg-tools，或指定 PG_TOOLS_DIR），运行：

    node scripts/recovery-drill.js

脚本仅接受本地 linyan_e2e 源库；创建唯一命名的恢复库与本地目录，不覆盖任何已有数据库。验证账号、应用、授权和迁移数量、重启会话、恢复会话、UserInfo、稳定 kid、公钥预发布及新旧签名验证。每次写入 result.json 和 dump SHA256。恢复环境和备份含敏感内容，应在检查后按受控流程清理；脚本故意保留以供复核。

## 版本与本地工具

依赖实际解析版本由 package-lock.json、Spring Boot BOM 与 Maven 版本记录固定；升级先在独立测试库验证。Node/Vue/Vite/数据库/浏览器实际版本见 ACCEPTANCE。内嵌 PostgreSQL 及 SMTP 收件箱只供开发，邮件在内存中保留，停止后清空。独立浏览器环境不启动示例网站以避免端口冲突；两个真实示例在开发环境 3001/3002 验收。

## Linux 服务与定时备份模板

infra/linyan-id.service、linyan-backup.service、linyan-backup.timer 与 backup.sh 提供可编辑模板，未安装到任何目标主机。服务配置示例为 infra/server.env.example；仅在受控目录填写凭据。安装前创建独立服务账号、日志目录、配置文件权限，备份账号须有数据库只读备份权限与密钥读取权限；BACKUP_DIR 必须指向受控加密存储，PGPASSFILE 权限 0600，备份目录不可在网站静态根目录下。

backup.sh 按 UTC 时间建立独立备份目录，保存数据库、密钥环和待启用私钥，生成校验和，不自动删除既有备份。timer 每日 UTC 02:30 执行并补跑错过任务。复制脚本后赋予执行权限，再由主机管理员安装 unit、配置备份存储及监控任务结果。目标环境需实际验证 systemd、Nginx、TLS、SMTP 和备份存储，当前仅本地恢复演练已通过。

## V5 头像、服务状态和公告

- 升级前备份数据库，启动时由 Flyway 增量创建 user_avatar、service_status_sample 和 announcement，保留 V1–V4。头像字节随数据库备份；按 5 MiB/自定义头像上限预留容量。Nginx 示例使用 `client_max_body_size 10m;`，其他入口也要为 multipart 留余量。Spring 文件/请求限制为 6/8 MB，业务层仍分别限制头像 5 MiB、应用图标 256 KiB。公开头像路径保留应用缓存头，其余 API 不缓存。
- 打开 /status 检查采样时间。服务就绪采样一次，之后按 id.status.probe-interval-ms（默认 60000 ms）固定延迟执行，每小时清除超过 30 天的采样。按默认频率每实例约 43200 条/月；多实例会各自采样。内存缓存按范围保留 15 秒。数据库不可写期间，本实例暂存至多 43200 条待写样本，恢复后补写；进程退出会丢失未写样本。停机未采样区间不算成功。
- 数据库查询达到 500 ms 为降级；认证检测会话表，OIDC 检查签名环与客户端表。SMTP 探针使用当前生效主机和端口，TCP 连接超时 2 秒，不发信；连接失败或近 15 分钟最近两次投递均失败则降级。Turnstile 未启用不计故障；启用时近 15 分钟出现上游不可用才降级。公开响应只包含状态、统计和时间，禁止输出地址、账号、密钥及异常堆栈。该看板依赖应用本身，不能替代外部可用性监控。
- 在 /admin/announcements 设置投放位置、级别、时间窗和是否允许关闭。页面显示浏览器本地时间，按 UTC 提交。客户端按公告 ID 和更新时间记住关闭选择，重新编辑后恢复展示。紧急撤回可直接下线；其他已打开的可见页面通常在 20 秒内同步。

## V6 访问统计与用户热力图

- 启动时 Flyway 执行 V6__analytics_charts.sql，创建 app_access_event 及用户时间、用户应用时间、全局时间索引，同时为 id_user.created_at 和 audit_event(action,result,created_at) 增加索引。V1–V5 文件禁止改写。迁移只回填库中现存授权的最近一次 access_token_issued_at，且要求用户、客户端仍存在。此前未持久化的历史访问无法恢复，空白时段按 0 显示。
- 事件表只保存 user_id、client_id、event_type、created_at 及流水号，删除用户会级联清除其访问事件。撤销授权、删除客户端后仍保留周期内访问历史。应用访问与审计统一保留 365 天，满足 52 周视图。升级前已按旧 180 天策略删除的审计无法补回，历史较早区间只反映仍存留的真实数据。备份容量应包含一年访问事件与审计，备份文件按原有敏感数据流程保管。
- ACCESS_TOKEN 签发写入 TOKEN_ISSUED，成功 UserInfo 读取写入 USERINFO。写入使用独立事务，RuntimeException 仅记录简化异常类名警告并被捕获，避免写失败中断协议流程或污染外层事务。客户端查询异常也被捕获。统计失败不补造记录，恢复后继续记录后续真实访问。可检索 Access event recording failed 或 Access event client lookup failed 警告排查缺失区间。
- /account/grants 提供 7、30、90 天自然日访问图，/admin/users 提供 12、26、52 周日历及 30、90 天星期与小时矩阵。浏览器提交本地 IANA 时区，数据库保存 UTC 时间点。管理员接口仅返回聚合计数及展示所需日期、时区、色阶，不返回用户 ID、邮箱、昵称或密码哈希。账号授权统计始终按当前会话隔离。
- 热力图缓存每实例 30 秒、最多 64 项。手动刷新携带 refresh=true。列表搜索和翻页不会触发热力图请求，多实例各自缓存。新注册、登录后查看统计可等待缓存过期或手动刷新。
- 本地验收先启动 npm run dev:services，依次运行 npm run lint、npm run build、./server/mvnw.ps1 -q verify，再启动 npm run e2e:services 并运行 npm run test:e2e。AnalyticsChartsTest.java 使用 linyan_test，tests/p3-analytics.spec.js 与原 P0/P1/P2 使用隔离库 linyan_e2e。P3 覆盖真实 Code + PKCE、访问计数、撤销联动、双视图筛选、键盘读数、双语主题和三个视口的横向溢出检查。

## 游戏平台部署与排查

- 备份 PostgreSQL 与独立的 ID_SETTINGS_KEY，再应用 Flyway V7。禁止改写旧迁移。游戏方密钥复用设置密钥加密，丢失设置密钥需重新录入。平台 Secret 只存 BCrypt，遗失请轮换后安全交付并重新认证、上架。
- prod 禁止 ID_GAMES_ALLOW_LOCAL=true。开发环境仅联调回环地址时打开。ID_GAMES_TICKET_TTL 默认 60 秒，范围 1–60。生产只允许独立公网 HTTPS 源，出站请求禁止重定向。部署时同时用网络出口 ACL 阻断私网、回环、链路本地与云元数据目标，防止 DNS 变化绕过应用层检查。限制对外解析器和出站端口。
- 反代保留 Host 与可信代理的客户端地址，禁止缓存认证结果、目录及启动响应。公开媒体允许缓存一天。平台可用 frame-ancestors 'none' 防点击劫持，若另设 frame-src 则加入已审核游戏源。游戏站点的 HEAD 和 GET 必须允许 ID_ORIGIN，排查冲突的 X-Frame-Options、CSP 和第三方 Cookie 策略。不要将游戏反代到身份平台同源。
- 入口和票据、认证、回执请求绝不记录查询串、请求体、Authorization 或自定义密钥头。每小时清理过期超过一天的票据、超过 365 天的游玩日志。玩家累计时长独立保存，删除游戏会级联清除玩家映射、媒体、票据与日志。先维护或下架，再确认删除。
- 联调见 [接入指南](GAME_INTEGRATION.md)。在本地启动 npm run dev:services，运行 npm run lint、npm run build 和 ./server/mvnw.ps1 -q verify。测试库为 linyan_test。随后在单独终端设置 $env:ID_GAMES_ALLOW_LOCAL='true' 并运行 npm run e2e:services，待 linyan_e2e 就绪后执行 npm run test:e2e。P4 自动启动仅监听回环地址的独立 Demo。

## V8 游戏图片链接

- v0.3.1 首次启动自动将 `game_media` 扩展为每个图标、封面分别保存文件或外链。升级保留所有已上传图片。替换或移除后旧来源不会自动恢复。
- 使用可公开访问的长期 HTTPS 图片地址。管理员预览和玩家浏览时由浏览器直接访问图片站点，平台不下载、缓存或备份外链图片。请勿在链接中放入密钥或私有令牌。
- 如果网关配置了 CSP `img-src`，请允许所使用的图片源及本地预览所需的 `blob:`。若图片站点拒绝外链或图片失效，游戏中心会显示默认图案，可改回上传文件。
