import fs from 'node:fs/promises'
import crypto from 'node:crypto'
import express from 'express'
import session from 'express-session'
import * as oidc from 'openid-client'
const issuer = new URL(process.env.ID_ISSUER || 'http://127.0.0.1:5173')
const local = issuer.protocol === 'http:' && ['127.0.0.1', 'localhost'].includes(issuer.hostname)
if (issuer.protocol !== 'https:' && !local)
  throw new Error('HTTPS issuer is required outside loopback development.')
let localClients = {}
try {
  localClients = JSON.parse(
    await fs.readFile((process.env.LOCAL_STATE_DIR || '.local') + '/example-clients.json', 'utf8'),
  )
} catch {
  localClients = {}
}
const clientId =
    process.env.CLIENT_ID || (process.argv.includes('--second') ? 'example-second' : 'example-web'),
  secret = process.env.CLIENT_SECRET || localClients[clientId]?.secret
if (!secret) throw new Error('Run npm run setup:local or set CLIENT_ID and CLIENT_SECRET.')
const port = Number(process.env.EXAMPLE_PORT || localClients[clientId]?.port || 3001)
const origin = process.env.EXAMPLE_ORIGIN || 'http://127.0.0.1:' + port
const config = await oidc.discovery(
  issuer,
  clientId,
  { client_secret: secret },
  oidc.ClientSecretBasic(secret),
  { execute: [...(local ? [oidc.allowInsecureRequests] : []), oidc.enableNonRepudiationChecks] },
)
const app = express()
app.disable('x-powered-by')
app.use(express.urlencoded({ extended: false }))
app.use(
  session({
    name: 'example_' + clientId,
    secret: process.env.EXAMPLE_SESSION_SECRET || crypto.randomBytes(32).toString('hex'),
    resave: false,
    saveUninitialized: false,
    cookie: { httpOnly: true, sameSite: 'lax', secure: origin.startsWith('https:'), maxAge: 3600000 },
  }),
)
const escape = (value) =>
  String(value).replace(
    /[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c],
  )
const zh = {
  title: '通过林言 ID 登录',
  lead: '这是独立的接入网站。它只取得你同意分享的资料。',
  signIn: '使用林言 ID 登录',
  signedIn: '身份校验通过',
  logout: '退出此应用',
  home: '返回示例网站',
  denied: '授权被拒绝或回调验证失败，请重试。',
  details: '已授权用户资料',
  scope: '请求资料：openid profile email',
}
const en = {
  title: 'Sign in with Linyan ID',
  lead: 'An independent website. It receives only the information you approve.',
  signIn: 'Continue with Linyan ID',
  signedIn: 'Identity verified',
  logout: 'Sign out of this app',
  home: 'Back to example',
  denied: 'Consent was declined or callback validation failed. Try again.',
  details: 'Authorized profile',
  scope: 'Requested scopes: openid profile email',
}
function text(req) {
  return req.session.locale === 'en-US' ? en : zh
}
function page(req, body) {
  return (
    '<!doctype html><html lang="' +
    (req.session.locale || 'zh-CN') +
    '"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>' +
    escape(text(req).title) +
    '</title><style>:root{color-scheme:light dark}body{font:16px system-ui;margin:0;background:light-dark(#f4f6f2,#101d19);color:light-dark(#18372f,#e2eee6)}main{max-width:620px;margin:10vh auto;padding:40px;background:light-dark(white,#182923);border:1px solid light-dark(#e1e7df,#30473b);border-radius:24px}h1{font-size:30px;line-height:1.3}p{line-height:1.8;color:light-dark(#6b7b73,#a6b8ad)}a,button{display:inline-block;background:#196859;color:white;padding:13px 18px;border:0;border-radius:10px;text-decoration:none;font:inherit;cursor:pointer}pre{white-space:pre-wrap;overflow-wrap:anywhere;background:light-dark(#edf3ed,#203a2e);padding:20px;border-radius:12px;font-size:13px}.langs{display:flex;gap:9px;justify-content:flex-end}.langs button{padding:5px 10px;font-size:11px}.eyebrow{font-size:10px;letter-spacing:2px}@media(max-width:650px){main{margin:25px 16px;padding:26px}}</style><main><form class="langs" method="post" action="/locale"><input type="hidden" name="csrf" value="' +
    req.session.csrf +
    '"><button name="locale" value="zh-CN">简体中文</button><button name="locale" value="en-US">English</button></form><p class="eyebrow">LINYAN · ' +
    escape(clientId) +
    '</p>' +
    body +
    '</main></html>'
  )
}
app.use((req, res, next) => {
  req.session.csrf ||= crypto.randomBytes(24).toString('base64url')
  res.set('Cache-Control', 'no-store')
  res.set('Referrer-Policy', 'no-referrer')
  next()
})
app.get('/', (req, res) => {
  const t = text(req)
  res
    .type('html')
    .send(
      page(
        req,
        '<h1>' +
          escape(req.session.user ? t.signedIn : t.title) +
          '</h1><p>' +
          escape(t.lead) +
          '</p>' +
          (req.session.user
            ? '<h2>' +
              escape(t.details) +
              '</h2><pre>' +
              escape(JSON.stringify(req.session.user, null, 2)) +
              '</pre><form method="post" action="/logout"><input type="hidden" name="csrf" value="' +
              req.session.csrf +
              '"><button>' +
              escape(t.logout) +
              '</button></form>'
            : '<p>' + escape(t.scope) + '</p><a href="/login">' + escape(t.signIn) + '</a>'),
      ),
    )
})
app.post('/locale', (req, res) => {
  if (req.body.csrf !== req.session.csrf) return res.sendStatus(403)
  req.session.locale = req.body.locale === 'en-US' ? 'en-US' : 'zh-CN'
  res.redirect('/')
})
app.get('/login', async (req, res) => {
  const verifier = oidc.randomPKCECodeVerifier(),
    state = oidc.randomState(),
    nonce = oidc.randomNonce()
  req.session.flow = { verifier, state, nonce, created: Date.now() }
  const url = oidc.buildAuthorizationUrl(config, {
    redirect_uri: origin + '/callback',
    scope: 'openid profile email',
    code_challenge: await oidc.calculatePKCECodeChallenge(verifier),
    code_challenge_method: 'S256',
    state,
    nonce,
  })
  req.session.save(() => res.redirect(url.href))
})
app.get('/callback', async (req, res) => {
  const flow = req.session.flow
  delete req.session.flow
  try {
    if (!flow || Date.now() - flow.created > 600000) throw new Error('Expired flow')
    const tokens = await oidc.authorizationCodeGrant(config, new URL(req.originalUrl, origin), {
      pkceCodeVerifier: flow.verifier,
      expectedState: flow.state,
      expectedNonce: flow.nonce,
    })
    const claims = tokens.claims()
    const user = await oidc.fetchUserInfo(config, tokens.access_token, claims.sub)
    req.session.user = { issuer: claims.iss, ...user }
    res.redirect('/')
  } catch {
    res
      .status(400)
      .type('html')
      .send(
        page(req, '<h1>' + escape(text(req).denied) + '</h1><a href="/">' + escape(text(req).home) + '</a>'),
      )
  }
})
app.post('/logout', (req, res) => {
  if (req.body.csrf !== req.session.csrf) return res.sendStatus(403)
  req.session.destroy(() => res.redirect('/'))
})
app.listen(port, '127.0.0.1', () => console.log('OIDC example ' + clientId + ' at ' + origin))
