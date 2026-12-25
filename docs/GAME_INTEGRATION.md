# 林言 ID 游戏接入 / Linyan ID game integration

## 接入顺序 / Onboarding

1. 游戏方提供独立 HTTPS 游戏入口 `launchUrl`、随机高熵 `providerKey`，推送模式另提供 `authEndpointUrl`。两个 URL 都不得带账号、密码、密钥或片段。游戏与平台必须分属不同源。
2. 管理员在「游戏管理」保存，单独安全交付 `platformGameId` 和仅显示一次的 `platformSecret`。后台接入文档可选游戏导出中英文 Markdown，密钥保持占位。轮换后重新认证和上架。
3. 游戏后端向平台发送下文的 verify 请求。管理员检测内嵌响应头和握手，双向认证通过后上架。
4. 玩家在平台点击开始。每个游戏按独立的 `openId` 建唯一索引，原子插入或读取原角色，直接创建游戏会话。不能要求二次注册。以数据库记录为准，`isNewPlayer` 只是提示。

Supply an independent HTTPS launch URL and a random provider key. For push mode also supply the authentication endpoint. Keep credentials and fragments out of URLs. The admin delivers the platform ID and one-time secret over a secure channel. Verify the credentials from the game server, then have the admin check framing and handshake before publishing. Repeat verification after rotation. On launch, upsert by the game-specific open ID and start a session immediately. Treat the new-player flag as a hint. Retry with the same unique key.

## 游戏方调用平台 / Server calls to the platform

从交付包读取真实平台源。所有请求为 JSON POST，禁用重定向。使用 Basic 或下列两个请求头，凭证只存服务端。禁止把平台 Secret 当作推送 Key。每游戏和每 IP 分别限流。

Use the origin in the integration pack. Send JSON POST requests without redirects. Use HTTP Basic with the platform ID and secret, or both headers below. Keep both credentials server-side and separate from the push key. Limits apply per game and IP.

~~~http
POST /api/v1/games/provider/verify
Content-Type: application/json
X-Linyan-Game-Id: <PLATFORM_GAME_ID>
X-Linyan-Platform-Secret: <YOUR_PLATFORM_SECRET>

{"version":"1.0"}
~~~

| POST /api/v1/games | JSON | 成功 / Success | 每分钟 / min |
| --- | --- | --- | --- |
| /provider/verify | `{}` | 200 · ok, platformGameId, slug, status, handshakeStatus, frameStatus, verifiedAt, providerVerifiedAt | 30 |
| /tickets/exchange | `{"ticket":"gt_..."}` | 200 · PlayerProfile | 300 |
| /players/ack | `{"openId":"pg_...","providerPlayerId":"p1"}` | 200 · `{"ok":true}` | 300 |

## Mode A · 签名推送 / Signed push

平台向游戏后端 POST 原始 UTF-8 JSON。检查游戏 ID，使用原始字节验签，时间偏差限 ±300 秒，验签后原子占用 nonce 直到时间窗口过期。Bearer 模式改用 `Authorization: Bearer <YOUR_PROVIDER_KEY>` 恒定时间比对并保留时间和去重检查。禁止在日志记录凭证、请求正文和入口码。

Check the game ID and verify the original UTF-8 bytes before parsing. Reject stale timestamps and atomically reserve each nonce through the end of its validity window. In Bearer mode compare the exact authorization header in constant time and keep the time and nonce checks. Redact credentials, request bodies and entry codes from logs.

~~~js
import { createHmac, timingSafeEqual } from 'node:crypto'
async function verify(headers, raw, redis) {
  const ts = headers['x-linyan-timestamp'], nonce = headers['x-linyan-nonce']
  const id = process.env.PLATFORM_GAME_ID
  if (!id || headers['x-linyan-game-id'] !== id || !nonce ||
      !Number.isSafeInteger(Number(ts)) || Math.abs(Math.floor(Date.now()/1000)-Number(ts)) > 300) return false
  const mac = createHmac('sha256', process.env.PROVIDER_KEY).update(ts+'.'+nonce+'.').update(raw)
  const expected = Buffer.from('v1='+mac.digest('hex'))
  const given = Buffer.from(headers['x-linyan-signature'] || '')
  if (expected.length !== given.length || !timingSafeEqual(expected,given)) return false
  return (await redis.set('nonce:'+id+':'+nonce, '1', {NX:true, EX:601})) === 'OK'
}
~~~

~~~json
{"event":"HANDSHAKE","gameId":"ly_game_...","slug":"orbit","timestamp":1798160000}
~~~

返回 / Return HTTP 200 `{"ok":true}`.

~~~json
{"event":"PLAYER_LAUNCH","gameId":"ly_game_...","slug":"orbit","timestamp":1798160000,"launchId":"uuid","openId":"pg_...","nickname":"Lin","avatar":"https://id.example.com/api/v1/avatar/pg_...","locale":"zh-CN","isNewPlayer":true}
~~~

返回 / Return HTTP 200

~~~json
{"ok":true,"playerId":"p1","launchUrl":"https://game.example.com/game?code=one_time_code"}
~~~

启动地址必须和配置入口的协议、主机、有效端口一致。也可用 `"sessionToken":"one_time_code"` 替代 launchUrl，平台将入口码放入 `#<ticketParam>=...`。入口码应随机、短效且只能消费一次，成功后清理地址栏。

The launch URL must match the registered scheme, host and effective port. Alternatively return a sessionToken instead of launchUrl. Read the code from the fragment under the configured ticket parameter. Consume a short-lived random code once and remove it from the address bar.

## Mode B · 票据拉取 / Ticket exchange

未填写推送端点时，iframe 打开 `/game?ly_ticket=gt_...&ly_game=ly_game_...&ly_lang=zh-CN`。核对游戏 ID，从配置的 ticketParam 取票据。游戏后端在 60 秒内核销一次。成功后按 openId 建号，可向 ack 回传游戏 UID。重放或过期返回 400 GAME_TICKET_INVALID，应回平台重新启动。网关日志移除查询串。

Without a push endpoint, check the game ID and read the configured ticket parameter from the query. Exchange it server-side within 60 seconds, upsert the player and optionally acknowledge the resulting UID. Restart from the hub on an expired or replayed ticket. Strip query strings from logs. Both modes omit email and emailVerified unless shareEmail is explicitly enabled.

~~~json
{"openId":"pg_...","nickname":"Lin","avatar":"https://id.example.com/api/v1/avatar/pg_...","locale":"en-US","isNewPlayer":true}
~~~

两种模式默认都不共享邮箱。仅在明确开启 shareEmail 后发送 email 与 emailVerified。

## 内嵌与会话 / Embedding and session storage

游戏入口的 HEAD 和 GET 都应允许平台源。移除冲突的 X-Frame-Options DENY 或 SAMEORIGIN，禁止顶层跳转。跨站 Cookie 可用 `SameSite=None; Secure; Partitioned; HttpOnly`，浏览器限制第三方 Cookie 时可用内存或 sessionStorage 保存短期会话，勿持久化接入密钥。

Serve the following header on HEAD and GET using the exact platform origin. Remove conflicting frame restrictions. Avoid top navigation. Use secure partitioned cookies where available or keep short-lived game sessions in memory or sessionStorage. Never expose integration keys to the browser.

~~~nginx
add_header Content-Security-Policy "frame-ancestors https://id.example.com" always;
~~~

## 本地参考 / Local reference

在非生产环境启动平台时设 `ID_GAMES_ALLOW_LOCAL=true`，创建游戏时填 `http://127.0.0.1:4100/game`，推送地址填 `http://127.0.0.1:4100/api/linyan/handshake` 或留空。用同一组密钥启动 Demo。它只监听回环地址，进程重启会清空角色、Nonce 和入口码。

Enable local targets only for development. Register the URLs above, leaving the push endpoint blank for Mode B. Start the loopback demo with the same credentials, then call the verification route and run the admin checks. In-memory demo data resets on restart. Optional settings are GAME_PORT, AUTH_MODE and TICKET_PARAM.

~~~powershell
$env:PLATFORM_ORIGIN='http://127.0.0.1:5173'
$env:PROVIDER_KEY='<YOUR_PROVIDER_KEY>'
$env:PLATFORM_GAME_ID='<PLATFORM_GAME_ID>'
$env:PLATFORM_SECRET='<YOUR_PLATFORM_SECRET>'
npm run example:game
# Another terminal
Invoke-RestMethod -Method Post http://127.0.0.1:4100/api/linyan/verify-platform
~~~
