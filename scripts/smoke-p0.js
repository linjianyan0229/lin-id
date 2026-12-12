import fs from 'node:fs/promises'
import { request, chromium, expect } from '@playwright/test'

const origin = 'http://127.0.0.1:5173'
const admin = JSON.parse(await fs.readFile('.local/dev-admin.json', 'utf8'))
async function csrf(ctx) {
  return await (await ctx.get('/api/v1/auth/csrf')).json()
}
async function call(ctx, method, path, data, kind = 'data') {
  const c = await csrf(ctx)
  const opts = { headers: { [c.headerName]: c.token } }
  opts[kind] = data
  return ctx[method](path, opts)
}
async function mailFor(email, subject) {
  const all = await (await fetch('http://127.0.0.1:8025/api/messages')).json()
  const item = all.find((x) => String(x.to).includes(email) && (!subject || x.subject === subject))
  if (!item) throw new Error('No mail for ' + email)
  return item
}
async function createUser(prefix = 'p0') {
  const ctx = await request.newContext({ baseURL: origin })
  const email = prefix + '-' + Date.now() + '@example.test',
    password = 'p0-long-password-' + Date.now()
  let r = await call(ctx, 'post', '/api/v1/auth/register', {
    email,
    password,
    nickname: 'P0 ' + prefix,
    locale: 'zh-CN',
  })
  if (r.status() !== 201) throw new Error('register ' + r.status() + ' ' + (await r.text()))
  const mail = await mailFor(email)
  const token = mail.text.match(/token=([A-Za-z0-9_-]{43})/)[1]
  r = await call(ctx, 'post', '/api/v1/auth/verify', { token })
  if (r.status() !== 204) throw new Error('verify ' + r.status())
  r = await call(ctx, 'post', '/api/v1/auth/verify', { token })
  if (r.status() !== 400) throw new Error('single-use token expected 400, got ' + r.status())
  return { ctx, email, password }
}
async function login(ctx, credentials) {
  const c = await csrf(ctx)
  return ctx.post('/api/v1/auth/login', { form: credentials, headers: { [c.headerName]: c.token } })
}
const result = {}
const normal = await createUser('normal')
result.registration = 'ok'
result.verificationSingleUse = 'ok'
let loginResponse = await login(normal.ctx, { email: normal.email, password: normal.password })
if (loginResponse.status() !== 200)
  throw new Error('normal login ' + loginResponse.status() + ' ' + (await loginResponse.text()))
result.login = 'ok'
let me = await normal.ctx.get('/api/v1/auth/me')
if (me.status() !== 200 || !(await me.json()).verified) throw new Error('me failed')
const unauth = await request.newContext({ baseURL: origin })
let r = await unauth.get('/api/v1/admin/users')
if (r.status() !== 401) throw new Error('unauth admin expected 401 got ' + r.status())
result.unauthenticatedAdmin = 'ok'
r = await normal.ctx.get('/api/v1/admin/users')
if (r.status() !== 403) throw new Error('normal admin expected 403 got ' + r.status())
result.userForbidden = 'ok'
await unauth.dispose()
let forgot = await call(normal.ctx, 'post', '/api/v1/auth/forgot-password', { email: normal.email })
if (forgot.status() !== 202) throw new Error('forgot ' + forgot.status())
const resetMail = await mailFor(normal.email)
const resetToken = resetMail.text.match(/token=([A-Za-z0-9_-]{43})/)[1]
const newPassword = 'p0-new-password-' + Date.now()
let reset = await call(normal.ctx, 'post', '/api/v1/auth/reset-password', {
  token: resetToken,
  password: newPassword,
})
if (reset.status() !== 204) throw new Error('reset ' + reset.status())
const oldCtx = await request.newContext({ baseURL: origin })
if ((await login(oldCtx, { email: normal.email, password: normal.password })).status() !== 401)
  throw new Error('old password still works')
if ((await login(oldCtx, { email: normal.email, password: newPassword })).status() !== 200)
  throw new Error('new password failed')
result.passwordReset = 'ok'
await oldCtx.dispose()
const adminCtx = await request.newContext({ baseURL: origin })
if ((await login(adminCtx, admin)).status() !== 200) throw new Error('admin login failed')
const userData = await (
  await adminCtx.get('/api/v1/admin/users?q=' + encodeURIComponent(normal.email))
).json()
const userId = userData.items[0].id
let status = await call(adminCtx, 'patch', '/api/v1/admin/users/' + userId + '/status', {
  status: 'DISABLED',
  confirmed: true,
})
if (status.status() !== 204) throw new Error('disable ' + status.status() + ' ' + (await status.text()))
if ((await normal.ctx.get('/api/v1/auth/me')).status() !== 401)
  throw new Error('disabled session still active')
status = await call(adminCtx, 'patch', '/api/v1/admin/users/' + userId + '/status', {
  status: 'ACTIVE',
  confirmed: true,
})
if (status.status() !== 204) throw new Error('re-enable ' + status.status())
result.disableAndReenable = 'ok'
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ locale: 'en-US' })
for (const id of ['example-web', 'example-second'])
  await call(adminCtx, 'delete', '/api/v1/account/grants/' + id)
for (const [index, port, name] of [
  [0, 3001, '林言示例网站'],
  [1, 3002, '第二个示例网站'],
]) {
  await page.goto('http://127.0.0.1:' + port + '/login')
  if (index === 0) {
    await page.locator('input[type=email]').fill(admin.email)
    await page.locator('input[type=password]').fill(admin.password)
    await page.locator('form button.primary-button').click()
  }
  await expect(page).toHaveURL(/\/consent\?/)
  await expect(page.locator('h1')).toHaveText(name)
  await page.getByRole('button', { name: /同意并继续|Approve and continue/ }).click()
  await expect(page).toHaveURL('http://127.0.0.1:' + port + '/')
  await expect(page.locator('body')).toContainText(/身份校验通过|Identity verified/)
}
const grants = await (await adminCtx.get('/api/v1/account/grants')).json()
if (!['example-web', 'example-second'].every((id) => grants.some((g) => g.client_id === id)))
  throw Error('Missing isolated app consent')
await call(adminCtx, 'delete', '/api/v1/account/grants/example-web')
if (
  !(await (await adminCtx.get('/api/v1/account/grants')).json()).some((g) => g.client_id === 'example-second')
)
  throw Error('Revocation leaked into another app')
result.firstOidcClient = 'ok'
result.secondOidcClient = 'ok'
result.sharedLoginAndIsolatedConsent = 'ok'
await browser.close()
await normal.ctx.dispose()
await adminCtx.dispose()
console.log(JSON.stringify(result, null, 2))
