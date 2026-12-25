import express from 'express'
import { createHmac, randomBytes, timingSafeEqual, randomUUID } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const token = () => randomBytes(32).toString('base64url')
function equal(expected, value) {
  const a = Buffer.from(expected),
    b = Buffer.from(value || '')
  return a.length === b.length && timingSafeEqual(a, b)
}

// Loopback-only reference. Use a shared atomic nonce store and durable player table in production.
export function createGame(env = process.env) {
  const app = express()
  const origin = new URL(env.PLATFORM_ORIGIN || 'http://127.0.0.1:5173').origin
  const gameId = env.PLATFORM_GAME_ID,
    key = env.PROVIDER_KEY,
    secret = env.PLATFORM_SECRET
  const param = env.TICKET_PARAM || 'ly_ticket'
  const gameOrigin = 'http://127.0.0.1:' + (env.GAME_PORT || 4100)
  const players = new Map(),
    nonces = new Map(),
    entries = new Map()
  const localId = (openId) => {
    if (!players.has(openId)) players.set(openId, randomUUID())
    return players.get(openId)
  }
  function sweep() {
    const now = Date.now()
    for (const [n, expiry] of nonces) if (now > expiry) nonces.delete(n)
    for (const [code, entry] of entries) if (now > entry.expiry) entries.delete(code)
  }
  app.disable('x-powered-by')
  app.use((req, res, next) => {
    res.setHeader('Content-Security-Policy', 'frame-ancestors ' + origin)
    res.setHeader('Referrer-Policy', 'no-referrer')
    res.setHeader('Cache-Control', 'no-store')
    sweep()
    next()
  })
  async function call(endpoint, data) {
    if (!gameId || !secret) throw Error('Missing credentials')
    const r = await fetch(origin + '/api/v1/games/' + endpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Linyan-Game-Id': gameId,
        'X-Linyan-Platform-Secret': secret,
      },
      body: JSON.stringify(data),
      signal: AbortSignal.timeout(5000),
      redirect: 'error',
    })
    if (!r.ok) throw Error('Platform refused request')
    return r.json()
  }
  app.post('/api/linyan/verify-platform', async (req, res) => {
    if (req.get('Origin') && req.get('Origin') !== gameOrigin) return res.sendStatus(403)
    res.json(await call('provider/verify', { version: '1.0' }))
  })
  app.post(
    '/api/linyan/handshake',
    express.raw({ type: 'application/json', limit: '64kb', inflate: false }),
    (req, res) => {
      const ts = req.get('X-Linyan-Timestamp'),
        nonce = req.get('X-Linyan-Nonce')
      if (
        !key ||
        !gameId ||
        req.get('X-Linyan-Game-Id') !== gameId ||
        !Buffer.isBuffer(req.body) ||
        !/^[0-9]{1,12}$/.test(ts) ||
        Math.abs(Math.floor(Date.now() / 1000) - Number(ts)) > 300 ||
        !nonce ||
        nonces.has(nonce)
      )
        return res.sendStatus(401)
      const valid =
        env.AUTH_MODE === 'BEARER_KEY'
          ? equal('Bearer ' + key, req.get('Authorization'))
          : equal(
              'v1=' +
                createHmac('sha256', key)
                  .update(ts + '.' + nonce + '.')
                  .update(req.body)
                  .digest('hex'),
              req.get('X-Linyan-Signature'),
            )
      if (!valid) return res.sendStatus(401)
      nonces.set(nonce, (Number(ts) + 301) * 1000)
      const payload = JSON.parse(req.body)
      if (payload.gameId !== gameId) return res.sendStatus(401)
      if (payload.event === 'HANDSHAKE') return res.json({ ok: true })
      if (payload.event !== 'PLAYER_LAUNCH' || !payload.openId) return res.sendStatus(400)
      const playerId = localId(payload.openId)
      const code = token()
      entries.set(code, { player: payload, expiry: Date.now() + 60000 })
      res.json({ ok: true, playerId, launchUrl: gameOrigin + '/game?code=' + code })
    },
  )
  app.head('/game', (req, res) => res.sendStatus(200))
  app.get('/game', async (req, res) => {
    let player
    if (req.query.ly_game === gameId && typeof req.query[param] === 'string') {
      player = await call('tickets/exchange', { ticket: req.query[param] })
      const providerPlayerId = localId(player.openId)
      await call('players/ack', { openId: player.openId, providerPlayerId })
    } else {
      const entry = entries.get(req.query.code)
      entries.delete(req.query.code)
      player = entry?.player
    }
    if (!player) return res.sendStatus(401)
    const { nickname, avatar, isNewPlayer, locale } = player
    res.type('html').send(render({ nickname, avatar, isNewPlayer, locale }))
  })
  app.use((err, req, res, next) => {
    if (res.headersSent) return next(err)
    res.status(err instanceof SyntaxError ? 400 : 502).json({ ok: false })
  })
  return app
}

function render(profile) {
  const zh = profile.locale === 'zh-CN'
  const text = zh
    ? ['青瓷星轨', '自动注册成功', '欢迎回来', '点击光球得分', '得分']
    : ['Jade Orbit', 'Account created automatically', 'Welcome back', 'Tap the glowing orb', 'Score']
  const data = JSON.stringify(profile).replaceAll('<', '\\u003c')
  return `<!doctype html><html lang="${zh ? 'zh-CN' : 'en-US'}"><head><meta charset="UTF-8">
 <meta name="viewport" content="width=device-width,initial-scale=1"><title>${text[0]}</title>
 <style>
 *{box-sizing:border-box}body{margin:0;background:radial-gradient(ellipse at 50% 55%,#0d3338,#060c16 75%);color:#f3f6fa;font:16px system-ui}
 main{height:100dvh;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:16px;padding:24px}
 header{display:flex;align-items:center;gap:12px;max-width:85%}img{border:1px solid #5eead4;border-radius:50%}div{min-width:0;overflow-wrap:anywhere}
 small{display:block;color:#5eead4} canvas{width:min(100%,680px);height:min(55vh,500px);border-radius:28px;border:1px solid #5eead42e;touch-action:none;cursor:crosshair}
 h2{margin:0;letter-spacing:.06em;font-size:clamp(20px,4vw,42px)}output{color:#5eead4;font:24px monospace}
 </style></head>
 <body><main><header><img width="42" height="42" alt=""><div><strong></strong><small>${text[profile.isNewPlayer ? 1 : 2]}</small></div></header>
 <h2>${text[0]}</h2><output>${text[4]} · 0</output>
 <canvas tabindex="0" aria-label="${text[3]}"></canvas><small>${text[3]}</small></main>
 <script>
 history.replaceState(null,'','/game')
 const player=${data}
 document.querySelector('strong').textContent=player.nickname
 document.querySelector('img').src=player.avatar
 const c=document.querySelector('canvas'),ctx=c.getContext('2d')
 let x,y,score=0
 function draw(){
 const w=c.clientWidth,h=c.clientHeight,d=Math.min(2,devicePixelRatio)
 c.width=w*d;c.height=h*d;ctx.scale(d,d)
 ctx.strokeStyle='#5eead41a'
 for(let i=0;i<8;i++){
 ctx.beginPath();ctx.ellipse(w/2,h/2,w*(.15+i*.04),h*(.15+i*.04),-.45,0,Math.PI*2);ctx.stroke()
 }
 for(let i=1;i<98;i++){
 ctx.fillStyle=i%3?'#ffffff30':'#5eead48a'
 ctx.fillRect((i*163.2)%w,(i*17.1*i)%h,1.5,1.5)
 }
 x=34+Math.random()*(w-68);y=34+Math.random()*(h-68)
 const g=ctx.createRadialGradient(x-6,y-6,1,x,y,28)
 g.addColorStop(0,'#edfffc');g.addColorStop(.5,'#5eead4');g.addColorStop(1,'#119e91')
 ctx.shadowColor='#2dd4bf';ctx.shadowBlur=28;ctx.fillStyle=g;ctx.beginPath();ctx.arc(x,y,28,0,Math.PI*2);ctx.fill()
 }
 function hit(){document.querySelector('output').textContent='${text[4]} · '+(++score);draw()}
 c.onpointerdown=e=>{if(Math.hypot(e.offsetX-x,e.offsetY-y)<=32)hit()}
 c.onkeydown=e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();hit()}}
 new ResizeObserver(draw).observe(c)
 </script></body></html>`
}
if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const port = Number(process.env.GAME_PORT || 4100)
  createGame().listen(port, '127.0.0.1', () => console.log('Game demo on http://127.0.0.1:' + port))
}
