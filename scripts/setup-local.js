import fs from 'node:fs/promises'
import path from 'node:path'
import crypto from 'node:crypto'
import { spawn } from 'node:child_process'
import { request } from '@playwright/test'
const base = path.resolve(process.env.LOCAL_STATE_DIR || '.local')
await fs.mkdir(base, { recursive: true })
const adminFile = path.join(base, 'dev-admin.json')
let admin
try {
  admin = JSON.parse(await fs.readFile(adminFile, 'utf8'))
} catch {
  admin = { email: 'admin@linyan.local', password: crypto.randomBytes(24).toString('base64url') }
  const env = {
    ...process.env,
    ADMIN_EMAIL: admin.email,
    ADMIN_PASSWORD: admin.password,
    PORT: process.env.BOOTSTRAP_PORT || '8081',
  }
  await new Promise((resolve, reject) => {
    const child = spawn(
      'java',
      ['-jar', 'target/linyan-id-0.3.0.jar', '--spring.profiles.active=bootstrap'],
      { cwd: path.resolve('server'), env, windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'] },
    )
    let log = ''
    child.stdout.on('data', (v) => {
      log += v
    })
    child.stderr.on('data', (v) => {
      log += v
    })
    child.on('error', reject)
    child.on('close', (code) =>
      code === 0 ? resolve() : reject(new Error('Bootstrap failed. ' + log.slice(-3000))),
    )
  })
  await fs.writeFile(adminFile, JSON.stringify(admin, null, 2), { mode: 0o600, flag: 'wx' })
}
const api = await request.newContext({ baseURL: process.env.ID_ORIGIN || 'http://127.0.0.1:5173' })
let csrf = await (await api.get('/api/v1/auth/csrf')).json()
const login = await api.post('/api/v1/auth/login', {
  form: admin,
  headers: { [csrf.headerName]: csrf.token },
})
if (login.status() !== 200)
  throw new Error('Local administrator sign-in failed; inspect .local/dev-admin.json and the database.')
csrf = await (await api.get('/api/v1/auth/csrf')).json()
const existing = { items: [] }
for (let page = 1; ; page++) {
  const response = await api.get('/api/v1/admin/applications?page=' + page + '&size=100')
  if (!response.ok()) throw new Error('Reading registered clients failed')
  const batch = await response.json()
  existing.items.push(...batch.items)
  if (existing.items.length >= batch.total) break
}
let saved = {}
try {
  saved = JSON.parse(await fs.readFile(path.join(base, 'example-clients.json'), 'utf8'))
} catch {
  saved = {}
}
for (const [id, port, name] of [
  ['example-web', 3001, '林言示例网站'],
  ['example-second', 3002, '第二个示例网站'],
]) {
  if (!existing.items.some((c) => c.id === id)) {
    const response = await api.post('/api/v1/admin/applications', {
      data: {
        id,
        name,
        type: 'CONFIDENTIAL',
        redirectUris: ['http://127.0.0.1:' + port + '/callback'],
        scopes: ['openid', 'profile', 'email'],
        confirmed: true,
      },
      headers: { [csrf.headerName]: csrf.token },
    })
    if (response.status() !== 201) throw new Error('Registering example failed: ' + (await response.text()))
    const value = await response.json()
    saved[id] = { id, secret: value.secret, port }
  } else if (!saved[id]?.secret)
    throw new Error(
      'Example exists without a saved secret. Reset it in Administration and update .local/example-clients.json.',
    )
}
await fs.writeFile(path.join(base, 'example-clients.json'), JSON.stringify(saved, null, 2), { mode: 0o600 })
await api.dispose()
console.log('Local administrator: .local/dev-admin.json · Example credentials: .local/example-clients.json')
