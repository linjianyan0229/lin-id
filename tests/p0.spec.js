import { test, expect, request } from '@playwright/test'
import fs from 'node:fs/promises'
import crypto from 'node:crypto'
import * as oidc from 'openid-client'
import pg from 'pg'
const origin = process.env.ID_ORIGIN || 'http://127.0.0.1:5174'
const stateDir = process.env.LOCAL_STATE_DIR || '.local/e2e'
let admin, user, credentials, publicId, confId, confSecret, config, userInfo
async function secure(ctx, method, path, data, form = false) {
  const csrf = await (await ctx.get('/api/v1/auth/csrf')).json()
  return ctx[method](path, {
    headers: { [csrf.headerName]: csrf.token },
    ...(data === undefined ? {} : { [form ? 'form' : 'data']: data }),
  })
}
async function signIn(ctx, email, password) {
  return secure(ctx, 'post', '/api/v1/auth/login', { email, password }, true)
}
async function newFlow(scopes = 'openid profile email', overrides = {}) {
  const verifier = oidc.randomPKCECodeVerifier(),
    state = oidc.randomState(),
    nonce = oidc.randomNonce()
  const url = oidc.buildAuthorizationUrl(config, {
    redirect_uri: 'http://127.0.0.1:3999/callback',
    scope: scopes,
    code_challenge: await oidc.calculatePKCECodeChallenge(verifier),
    code_challenge_method: 'S256',
    state,
    nonce,
    prompt: 'consent',
    ...overrides,
  })
  return { url, verifier, state, nonce }
}
async function authorize(flow, approved = ['profile', 'email']) {
  const r = await user.get(flow.url.href, { maxRedirects: 0, headers: { accept: 'text/html' } })
  expect(r.status(), await r.text()).toBe(302)
  const location = new URL(r.headers().location, origin)
  if (location.pathname === '/consent') {
    const csrf = await (await user.get('/api/v1/auth/csrf')).json(),
      body = new URLSearchParams({
        client_id: confId,
        state: location.searchParams.get('state'),
        _csrf: csrf.token,
      })
    for (const scope of approved) body.append('scope', scope)
    const consent = await user.post('/oauth2/authorize', {
      data: body.toString(),
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      maxRedirects: 0,
    })
    expect(consent.status(), await consent.text()).toBe(302)
    return new URL(consent.headers().location, origin)
  }
  return location
}
async function exchange(flow, callback, checks = {}) {
  return oidc.authorizationCodeGrant(config, callback, {
    pkceCodeVerifier: flow.verifier,
    expectedState: flow.state,
    expectedNonce: flow.nonce,
    ...checks,
  })
}
async function mails(email) {
  const list = await (await fetch('http://127.0.0.1:8025/api/messages')).json()
  return list.find((m) => m.to.includes(email))
}
test.describe.configure({ mode: 'serial' })
test.beforeAll(async () => {
  // Repeated runs reset only throttles in the explicitly isolated local test database.
  if (
    ['http://127.0.0.1:5174', 'http://127.0.0.1:5176'].includes(origin) &&
    stateDir.replaceAll('\\', '/').endsWith('/e2e')
  ) {
    const db = new pg.Client({
      host: '127.0.0.1',
      port: 5432,
      user: 'linyan',
      password: 'local-development-only',
      database: 'linyan_e2e',
    })
    await db.connect()
    await db.query('delete from rate_limit')
    await db.end()
  }
  admin = await request.newContext({ baseURL: origin })
  const a = JSON.parse(await fs.readFile(stateDir + '/dev-admin.json', 'utf8'))
  expect((await signIn(admin, a.email, a.password)).status()).toBe(200)
  user = await request.newContext({ baseURL: origin })
  const suffix = Date.now() + '-' + crypto.randomBytes(3).toString('hex')
  credentials = { email: 'e2e-' + suffix + '@example.test', password: 'e2e-password-' + suffix }
  const registration = await secure(user, 'post', '/api/v1/auth/register', {
    ...credentials,
    nickname: 'P0 regression user',
    locale: 'en-US',
  })
  expect(registration.status(), await registration.text()).toBe(201)
  const mail = await mails(credentials.email)
  expect(mail.subject).toBe('Verify your Linyan ID email')
  const token = mail.text.match(/token=([A-Za-z0-9_-]{43})/)[1]
  expect((await secure(user, 'post', '/api/v1/auth/verify', { token })).status()).toBe(204)
  expect((await secure(user, 'post', '/api/v1/auth/verify', { token })).status()).toBe(400)
  expect((await signIn(user, credentials.email, credentials.password)).status()).toBe(200)
  userInfo = await (await user.get('/api/v1/auth/me')).json()
  confId = 'e2e-conf-' + suffix
  publicId = 'e2e-public-' + suffix
  for (const [id, type] of [
    [confId, 'CONFIDENTIAL'],
    [publicId, 'PUBLIC'],
  ]) {
    const r = await secure(admin, 'post', '/api/v1/admin/applications', {
      id,
      type,
      name: 'E2E ' + type,
      redirectUris: ['http://127.0.0.1:3999/callback'],
      scopes: ['openid', 'profile', 'email'],
      confirmed: true,
    })
    expect(r.status(), await r.text()).toBe(201)
    const data = await r.json()
    if (type === 'CONFIDENTIAL') confSecret = data.secret
    else expect(data.secret).toBeUndefined()
  }
  config = await oidc.discovery(
    new URL(origin),
    confId,
    { client_secret: confSecret },
    oidc.ClientSecretBasic(confSecret),
    { execute: [oidc.allowInsecureRequests, oidc.enableNonRepudiationChecks] },
  )
})
test.afterAll(async () => {
  await user?.dispose()
  await admin?.dispose()
})
test('API authorization, CSRF, profile and session isolation', async () => {
  expect((await user.get('/api/v1/admin/users')).status()).toBe(403)
  const other = await request.newContext({ baseURL: origin })
  expect((await other.get('/api/v1/account/sessions')).status()).toBe(401)
  expect((await other.post('/api/v1/auth/register', { data: {} })).status()).toBe(403)
  await other.dispose()
  const profile = await secure(user, 'patch', '/api/v1/account/profile', {
    nickname: 'Updated profile',
    locale: 'en-US',
  })
  expect(profile.status()).toBe(200)
  expect((await profile.json()).id).toBe(userInfo.id)
  const duplicate = await secure(user, 'post', '/api/v1/auth/register', {
    ...credentials,
    nickname: 'Duplicate',
    locale: 'en-US',
  })
  expect(duplicate.status()).toBe(409)
  const badOld = await secure(user, 'post', '/api/v1/account/password', {
    currentPassword: 'incorrect',
    password: 'valid-new-password',
  })
  expect(badOld.status()).toBe(400)
  const sessions = await (await user.get('/api/v1/account/sessions')).json()
  expect(sessions.some((s) => s.current)).toBeTruthy()
})
test('OIDC exchanges code once and only releases approved profile scope', async () => {
  const flow = await newFlow(),
    callback = await authorize(flow, ['profile']),
    tokens = await exchange(flow, callback)
  expect(tokens.claims().sub).toBe(userInfo.id)
  expect(tokens.claims().email).toBeUndefined()
  const info = await oidc.fetchUserInfo(config, tokens.access_token, userInfo.id)
  expect(info.name).toBe('Updated profile')
  expect(info.email).toBeUndefined()
  expect(info.picture).toMatch(/^http/)
  await expect(exchange(flow, callback)).rejects.toThrow()
  const grant = await user.get('/api/v1/account/grants')
  expect((await grant.json()).some((x) => x.client_id === confId)).toBeTruthy()
})
test('declining authorization returns access_denied with original state', async () => {
  const flow = await newFlow(),
    callback = await authorize(flow, [])
  expect(callback.searchParams.get('error')).toBe('access_denied')
  expect(callback.searchParams.get('state')).toBe(flow.state)
  expect(callback.searchParams.get('code')).toBeNull()
})
test('PKCE, callback, state and nonce failures cannot authenticate a client', async () => {
  const bad = await newFlow('openid profile', { redirect_uri: 'http://127.0.0.1:3999/other' }),
    r = await user.get(bad.url.href, { maxRedirects: 0, headers: { accept: 'text/html' } })
  expect([400, 403]).toContain(r.status())
  expect(r.headers().location || '').not.toContain('/other')
  const wrongPort = await newFlow('openid profile', { redirect_uri: 'http://127.0.0.1:3998/callback' })
  const portResponse = await user.get(wrongPort.url.href, {
    maxRedirects: 0,
    headers: { accept: 'text/html' },
  })
  expect(portResponse.status()).toBe(400)
  expect(portResponse.headers().location).toBeUndefined()
  const plain = await newFlow('openid profile', { code_challenge_method: 'plain' }),
    pr = await user.get(plain.url.href, { maxRedirects: 0 })
  expect([302, 400]).toContain(pr.status())
  expect(pr.headers().location || (await pr.text())).toMatch(/invalid_request|error/)
  let flow = await newFlow(),
    callback = await authorize(flow)
  await expect(
    exchange(flow, callback, { pkceCodeVerifier: oidc.randomPKCECodeVerifier() }),
  ).rejects.toThrow()
  flow = await newFlow()
  callback = await authorize(flow)
  await expect(exchange(flow, callback, { expectedState: 'wrong-state' })).rejects.toThrow()
  flow = await newFlow()
  callback = await authorize(flow)
  await expect(exchange(flow, callback, { expectedNonce: 'wrong-nonce' })).rejects.toThrow()
})
test('refresh rotation, revocation and disabled clients take effect', async () => {
  const flow = await newFlow(),
    callback = await authorize(flow),
    tokens = await exchange(flow, callback)
  expect(tokens.refresh_token).toBeTruthy()
  const renewed = await oidc.refreshTokenGrant(config, tokens.refresh_token)
  expect(renewed.refresh_token).not.toBe(tokens.refresh_token)
  await expect(oidc.refreshTokenGrant(config, tokens.refresh_token)).rejects.toThrow()
  expect((await secure(user, 'delete', '/api/v1/account/grants/' + confId)).status()).toBe(204)
  await expect(oidc.fetchUserInfo(config, renewed.access_token, userInfo.id)).rejects.toThrow()
  await expect(oidc.refreshTokenGrant(config, renewed.refresh_token)).rejects.toThrow()
  const next = await newFlow(),
    code = await authorize(next),
    active = await exchange(next, code)
  expect(
    (
      await secure(admin, 'patch', '/api/v1/admin/applications/' + confId + '/status', {
        enabled: false,
        confirmed: true,
      })
    ).status(),
  ).toBe(204)
  await expect(oidc.fetchUserInfo(config, active.access_token, userInfo.id)).rejects.toThrow()
  await expect(oidc.refreshTokenGrant(config, active.refresh_token)).rejects.toThrow()
  expect(
    (
      await secure(admin, 'patch', '/api/v1/admin/applications/' + confId + '/status', {
        enabled: true,
        confirmed: true,
      })
    ).status(),
  ).toBe(204)
})
test('public client uses S256 without a secret or refresh token', async () => {
  const flow = await newFlow('openid profile', { client_id: publicId })
  const r = await user.get(flow.url.href, { maxRedirects: 0 })
  expect(r.status()).toBe(302)
  const loc = new URL(r.headers().location, origin),
    csrf = await (await user.get('/api/v1/auth/csrf')).json(),
    body = new URLSearchParams({
      client_id: publicId,
      state: loc.searchParams.get('state'),
      _csrf: csrf.token,
      scope: 'profile',
    })
  const c = await user.post('/oauth2/authorize', {
    data: body.toString(),
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    maxRedirects: 0,
  })
  const callback = new URL(c.headers().location)
  const response = await fetch(origin + '/oauth2/token', {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'authorization_code',
      client_id: publicId,
      redirect_uri: 'http://127.0.0.1:3999/callback',
      code: callback.searchParams.get('code'),
      code_verifier: flow.verifier,
    }),
  })
  expect(response.status).toBe(200)
  expect((await response.json()).refresh_token).toBeUndefined()
})
test('browser login resumes a saved authorization request', async ({ browser }) => {
  const ctx = await browser.newContext({ locale: 'en-US' }),
    page = await ctx.newPage(),
    flow = await newFlow('openid profile')
  await page.goto(flow.url.href)
  await expect(page).toHaveURL(/\/login$/)
  await page.locator('input[type=email]').fill(credentials.email)
  await page.locator('input[type=password]').fill(credentials.password)
  await page.locator('form .primary-button').click()
  await expect(page).toHaveURL(/\/consent\?/)
  await expect(page.getByRole('button', { name: 'Approve and continue' })).toBeVisible()
  await ctx.close()
})
test('all pages render in two languages and themes with mobile keyboard access', async ({ browser }) => {
  // Four locale/theme combinations navigate all 16 routes and capture the account screen.
  test.setTimeout(90000)
  const failures = []
  for (const language of ['zh-CN', 'en-US'])
    for (const theme of ['light', 'dark']) {
      const ctx = await browser.newContext({
        locale: language,
        viewport: { width: 390, height: 844 },
        reducedMotion: 'reduce',
        storageState: await admin.storageState(),
      })
      await ctx.addInitScript(
        ({ language, theme }) => {
          localStorage.setItem('linyan-locale', language)
          localStorage.setItem('linyan-theme', theme)
        },
        { language, theme },
      )
      const page = await ctx.newPage()
      page.on('pageerror', (e) => failures.push(e.message))
      for (const path of [
        '/login',
        '/register',
        '/forgot-password',
        '/reset-password',
        '/verify-email',
        '/account',
        '/account/profile',
        '/account/security',
        '/account/sessions',
        '/account/grants',
        '/account/audit',
        '/admin/users',
        '/admin/applications',
        '/admin/audit',
        '/forbidden',
        '/missing',
      ]) {
        await page.goto(path)
        await expect(page.locator('h1')).toBeVisible()
        expect(await page.locator('html').getAttribute('lang')).toBe(language)
        expect(await page.locator('html').evaluate((e) => e.classList.contains('dark'))).toBe(
          theme === 'dark',
        )
        expect(
          await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
          path,
        ).toBeTruthy()
        if (path === '/login') {
          await page.keyboard.press('Tab')
          expect(await page.evaluate(() => document.activeElement !== document.body)).toBeTruthy()
        }
      }
      await page.goto('/account')
      await page.screenshot({
        path: 'test-results/account-' + language + '-' + theme + '.png',
        fullPage: true,
      })
      await ctx.close()
    }
  expect(failures).toEqual([])
})
test('theme follows the system and user preferences persist across routes and reloads', async ({
  browser,
}) => {
  const ctx = await browser.newContext({
    locale: 'en-US',
    colorScheme: 'light',
    reducedMotion: 'reduce',
    storageState: await admin.storageState(),
  })
  const page = await ctx.newPage()
  await page.goto('/account')
  await expect(page.locator('html')).not.toHaveClass(/dark/)
  await page.emulateMedia({ colorScheme: 'dark' })
  await expect(page.locator('html')).toHaveClass(/dark/)
  await page.getByRole('button', { name: 'Theme', exact: true }).click()
  await page.getByRole('menuitem', { name: 'Light', exact: true }).click()
  await expect(page.locator('html')).not.toHaveClass(/dark/)
  await page.getByRole('button', { name: 'Language', exact: true }).click()
  await page.getByRole('menuitem', { name: '简体中文', exact: true }).click()
  await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN')
  await page.reload()
  await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN')
  await expect(page.locator('html')).not.toHaveClass(/dark/)
  await page.emulateMedia({ colorScheme: 'light' })
  await page.emulateMedia({ colorScheme: 'dark' })
  await expect(page.locator('html')).not.toHaveClass(/dark/)
  await ctx.close()
})

test('admin detail, themed dialogs and dropdowns work on desktop and tablet', async ({ browser }) => {
  const ctx = await browser.newContext({
    locale: 'en-US',
    viewport: { width: 1280, height: 900 },
    storageState: await admin.storageState(),
  })
  await ctx.addInitScript(() => {
    localStorage.setItem('linyan-locale', 'en-US')
    localStorage.setItem('linyan-theme', 'dark')
  })
  const page = await ctx.newPage()
  for (const section of ['users', 'applications', 'audit']) {
    await page.goto('/admin/' + section)
    await expect(page.locator('.ly-admin-table')).toBeVisible()
    await expect
      .poll(() =>
        page.locator('.ly-table-scroll').evaluate((element) => {
          const body = element.querySelector('.el-scrollbar__wrap')
          return element.scrollWidth <= element.clientWidth + 1 && body.scrollWidth <= body.clientWidth + 1
        }),
      )
      .toBeTruthy()
  }
  await page.goto('/admin/users')
  await page.getByRole('button', { name: 'Details', exact: true }).first().click()
  await expect(page.getByRole('dialog', { name: 'User details' })).toBeVisible()
  await expect(page.locator('.el-descriptions')).toContainText('Linyan ID')
  await page.keyboard.press('Escape')
  await page.goto('/admin/applications')
  await page.getByRole('button', { name: 'Register app', exact: true }).click()
  await page.getByRole('combobox').focus()
  await page.getByRole('combobox').press('ArrowDown')
  await expect(page.getByRole('option', { name: 'Public client' })).toBeVisible()
  await page.getByRole('option', { name: 'Public client' }).click()
  await page.setViewportSize({ width: 768, height: 1024 })
  await expect
    .poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
    .toBeTruthy()
  await page.screenshot({ path: 'test-results/admin-dialog-tablet-dark.png', fullPage: true })
  await page.getByRole('combobox').focus()
  await page.getByRole('combobox').press('ArrowDown')
  await expect(page.getByRole('option', { name: 'Public client' })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('option', { name: 'Public client' })).not.toBeVisible()
  await expect(page.getByRole('dialog')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).not.toBeVisible()
  await ctx.close()
})

test('admin app creation, edits, status changes and one-time secret rotation use real endpoints', async ({
  browser,
}) => {
  test.setTimeout(60000)
  const ctx = await browser.newContext({
    locale: 'en-US',
    storageState: await admin.storageState(),
    permissions: ['clipboard-read', 'clipboard-write'],
  })
  const id = 'a-stage67-' + Date.now()
  let created = false
  let initialSecret
  try {
    const page = await ctx.newPage()
    await page.goto('/admin/applications')
    await page.getByRole('button', { name: 'Register app', exact: true }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Client ID', { exact: true }).fill(id)
    await dialog.getByLabel('Application', { exact: true }).fill('Stage 6–7 real application')
    await dialog.getByRole('button', { name: 'Save changes', exact: true }).click()
    await expect(dialog.getByRole('alert')).toContainText('Review and confirm')
    await dialog.getByText('I reviewed and confirm this change', { exact: true }).click()
    await expect(dialog.getByRole('checkbox')).toBeChecked()
    const registered = page.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1/admin/applications' && r.request().method() === 'POST',
    )
    await dialog.getByRole('button', { name: 'Save changes', exact: true }).click()
    const registeredResponse = await registered
    expect(registeredResponse.status()).toBe(201)
    created = true
    initialSecret = (await registeredResponse.json()).secret
    await expect(dialog.locator('.ly-secret-box code')).toHaveText(initialSecret)
    await dialog.getByRole('button', { name: 'Copy secret', exact: true }).click()
    await expect(dialog.getByRole('status')).toContainText('Client secret copied.')
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(initialSecret)
    await dialog.getByRole('button', { name: 'Done', exact: true }).click()
    const row = page.locator('.el-table__body tr').filter({ hasText: id })
    await expect(row).toBeVisible()
    await row.getByRole('button', { name: 'Edit configuration', exact: true }).click()
    await expect(dialog.locator('.ly-secret-box')).toHaveCount(0)
    await expect(page.getByRole('combobox')).toHaveCount(1)
    await expect(dialog.getByRole('combobox')).toBeDisabled()
    await dialog.getByLabel('Application', { exact: true }).fill('Stage 6–7 edited application')
    await dialog.getByText('I reviewed and confirm this change', { exact: true }).click()
    await expect(dialog.getByRole('checkbox')).toBeChecked()
    await dialog.getByRole('button', { name: 'Save changes', exact: true }).click()
    await expect(dialog).not.toBeVisible()
    await expect(row).toContainText('Stage 6–7 edited application')
    for (const label of ['Disable', 'Enable']) {
      await row.getByRole('button', { name: label, exact: true }).click()
      await page.locator('.linyan-confirm-box').getByRole('button', { name: label, exact: true }).click()
      await expect(row).toContainText(label === 'Disable' ? 'Disabled' : 'Active')
      await expect(page.locator('.ly-admin-loading')).toHaveCount(0)
    }
    await row.getByRole('button', { name: 'Reset confidential client secret', exact: true }).click()
    const reset = page.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1/admin/applications/' + id + '/secret',
    )
    await page
      .locator('.linyan-confirm-box')
      .getByRole('button', { name: 'Reset confidential client secret', exact: true })
      .click()
    const nextSecret = (await (await reset).json()).secret
    expect(nextSecret).not.toBe(initialSecret)
    await expect(dialog.locator('.ly-secret-box code')).toHaveText(nextSecret)
    await dialog.getByRole('button', { name: 'Done', exact: true }).click()
    await row.getByRole('button', { name: 'Edit configuration', exact: true }).click()
    await expect(dialog.locator('.ly-secret-box')).toHaveCount(0)
    const application = (await (await admin.get('/api/v1/admin/applications')).json()).items.find(
      (item) => item.id === id,
    )
    expect(application.name).toBe('Stage 6–7 edited application')
    expect(application.enabled).toBe(true)
    expect(application.secret).toBeUndefined()
  } finally {
    await ctx.close()
    if (created)
      await secure(admin, 'patch', '/api/v1/admin/applications/' + id + '/status', {
        enabled: false,
        confirmed: true,
      })
  }
})

test('admin search, paging and section navigation refresh the correct records', async ({ browser }) => {
  const ctx = await browser.newContext({ locale: 'en-US', storageState: await admin.storageState() })
  try {
    const page = await ctx.newPage()
    const warnings = []
    page.on('console', (message) => {
      if (message.type() === 'warning' && message.text().includes('[intlify]')) warnings.push(message.text())
    })
    await page.goto('/admin/users')
    const search = page.getByRole('textbox', { name: 'Search email or display name', exact: true })
    await search.fill(credentials.email)
    await search.press('Enter')
    await expect(page.locator('.el-table__body tr')).toHaveCount(1)
    await expect(page.locator('.el-table__body tr')).toContainText(credentials.email)
    const nav = page.locator('.ly-workspace-nav')
    const auditLoaded = page.waitForResponse((r) => new URL(r.url()).pathname === '/api/v1/admin/audit')
    await nav.getByRole('link', { name: 'Audit log', exact: true }).click()
    expect(new URL((await auditLoaded).url()).searchParams.get('page')).toBe('1')
    await expect(page.locator('.el-pagination')).toBeVisible()
    const pageTwo = page.waitForResponse((r) => new URL(r.url()).searchParams.get('page') === '2')
    await page.locator('.el-pagination .btn-next').click()
    await pageTwo
    await expect(page.locator('.el-pager li.is-active')).toHaveText('2')
    const usersLoaded = page.waitForResponse((r) => new URL(r.url()).pathname === '/api/v1/admin/users')
    await nav.getByRole('link', { name: 'Users', exact: true }).click()
    const url = new URL((await usersLoaded).url())
    expect(url.searchParams.get('page')).toBe('1')
    expect(url.searchParams.get('q')).toBe('')
    await expect(search).toHaveValue('')
    expect(warnings).toEqual([])
  } finally {
    await ctx.close()
  }
})

test('error pages show recovery actions and return to the account safely', async ({ browser }) => {
  const ctx = await browser.newContext({ locale: 'en-US', storageState: await admin.storageState() })
  try {
    const page = await ctx.newPage()
    await page.goto('/missing')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Page not found')
    await page.getByRole('button', { name: 'Go back', exact: true }).click()
    await expect(page).toHaveURL(origin + '/account')
    await page.goto('/forbidden')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Access denied')
    await page.getByRole('link', { name: 'Back to account', exact: true }).click()
    await expect(page).toHaveURL(origin + '/account')
  } finally {
    await ctx.close()
  }
})

test('consent renders and declines in both languages and themes', async ({ browser }) => {
  for (const language of ['zh-CN', 'en-US'])
    for (const theme of ['light', 'dark']) {
      await secure(user, 'delete', '/api/v1/account/grants/' + confId)
      const ctx = await browser.newContext({
        locale: language,
        viewport: { width: 390, height: 844 },
        storageState: await user.storageState(),
      })
      await ctx.addInitScript(
        ({ language, theme }) => {
          localStorage.setItem('linyan-locale', language)
          localStorage.setItem('linyan-theme', theme)
        },
        { language, theme },
      )
      const p = await ctx.newPage(),
        flow = await newFlow()
      await p.goto(flow.url.href)
      await expect(
        p.getByRole('button', { name: language === 'zh-CN' ? '同意并继续' : 'Approve and continue' }),
      ).toBeVisible()
      expect(await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBeTruthy()
      await p.route('http://127.0.0.1:3999/callback**', (r) =>
        r.fulfill({ contentType: 'text/plain', body: 'OIDC callback received' }),
      )
      await p.getByRole('button', { name: language === 'zh-CN' ? '拒绝' : 'Decline', exact: true }).click()
      await expect(p).toHaveURL(/error=access_denied/)
      expect(new URL(p.url()).searchParams.get('state')).toBe(flow.state)
      await ctx.close()
    }
})

test('consent switches narrow issued tokens and allow required identity alone', async ({ browser }) => {
  for (const optional of [['profile'], []]) {
    await secure(user, 'delete', '/api/v1/account/grants/' + confId)
    const ctx = await browser.newContext({
      locale: 'en-US',
      viewport: { width: 390, height: 844 },
      storageState: await user.storageState(),
    })
    const page = await ctx.newPage()
    const flow = await newFlow()
    await page.route('http://127.0.0.1:3999/callback**', (route) =>
      route.fulfill({ contentType: 'text/plain', body: 'OIDC callback received' }),
    )
    await page.goto(flow.url.href)
    const profile = page.getByRole('switch', { name: 'Display name and default avatar', exact: true })
    const email = page.getByRole('switch', { name: 'Email and verification status', exact: true })
    await expect(profile).toBeChecked()
    await expect(email).toBeChecked()
    await expect(page.getByRole('switch')).toHaveCount(2)
    await email.locator('..').click()
    await expect(email).not.toBeChecked()
    if (!optional.includes('profile')) {
      await profile.focus()
      await page.keyboard.press('Enter')
      await expect(profile).not.toBeChecked()
    }
    const submitted = page.waitForRequest(
      (r) => r.method() === 'POST' && new URL(r.url()).pathname === '/oauth2/authorize',
    )
    await page.getByRole('button', { name: 'Approve and continue', exact: true }).click()
    const form = new URLSearchParams((await submitted).postData())
    expect(form.getAll('scope').sort()).toEqual(['openid', ...optional].sort())
    expect(form.get('decision')).toBe('approve')
    await expect(page).toHaveURL(/\/callback\?code=/)
    const tokens = await exchange(flow, new URL(page.url()))
    expect(tokens.scope.split(' ').sort()).toEqual(['openid', ...optional].sort())
    const info = await oidc.fetchUserInfo(config, tokens.access_token, userInfo.id)
    expect(info.email).toBeUndefined()
    if (optional.includes('profile')) {
      const current = await (await user.get('/api/v1/auth/me')).json()
      expect(info.name).toBe(current.nickname)
    } else expect(info.name).toBeUndefined()
    await ctx.close()
  }
})

test('previously granted consent scopes stay selected and locked', async ({ browser }) => {
  await secure(user, 'delete', '/api/v1/account/grants/' + confId)
  const prior = await newFlow('openid profile')
  await exchange(prior, await authorize(prior, ['profile']))
  const ctx = await browser.newContext({ locale: 'en-US', storageState: await user.storageState() })
  try {
    const page = await ctx.newPage()
    const flow = await newFlow()
    await page.route('http://127.0.0.1:3999/callback**', (route) =>
      route.fulfill({ contentType: 'text/plain', body: 'OIDC callback received' }),
    )
    await page.goto(flow.url.href)
    const profile = page.getByRole('switch', { name: 'Display name and default avatar', exact: true })
    const email = page.getByRole('switch', { name: 'Email and verification status', exact: true })
    const profileRow = page.locator('.ly-consent-scope').filter({ has: profile })
    await expect(profile).toBeChecked()
    await expect(profile).toBeDisabled()
    await expect(profileRow.locator('.ly-consent-previous')).toHaveText('Previously granted')
    await profile.locator('..').click()
    await expect(profile).toBeChecked()
    await expect(email).toBeEnabled()
    await email.locator('..').click()
    await expect(email).not.toBeChecked()
    const submitted = page.waitForRequest(
      (r) => r.method() === 'POST' && new URL(r.url()).pathname === '/oauth2/authorize',
    )
    await page.getByRole('button', { name: 'Approve and continue', exact: true }).click()
    expect(new URLSearchParams((await submitted).postData()).getAll('scope').sort()).toEqual([
      'openid',
      'profile',
    ])
    await expect(page).toHaveURL(/\/callback\?code=/)
    const tokens = await exchange(flow, new URL(page.url()))
    expect(tokens.scope.split(' ').sort()).toEqual(['openid', 'profile'])
    const info = await oidc.fetchUserInfo(config, tokens.access_token, userInfo.id)
    expect(info.name).toBeTruthy()
    expect(info.email).toBeUndefined()
  } finally {
    await ctx.close()
    await secure(user, 'delete', '/api/v1/account/grants/' + confId)
  }
})

test('registration reports character and UTF-8 limits before sending an invalid password', async ({
  browser,
}) => {
  const ctx = await browser.newContext({ locale: 'en-US' })
  const page = await ctx.newPage()
  const registrations = []
  page.on('request', (r) => {
    if (r.method() === 'POST' && r.url().endsWith('/api/v1/auth/register')) registrations.push(r.url())
  })
  await page.goto('/register')
  await expect(page.locator('form .primary-button')).toBeEnabled()
  const password = page.getByLabel('Password', { exact: true })
  const rules = page.locator('#auth-password-rules .ly-password-rule')
  await password.fill('a'.repeat(11))
  await expect(rules.first()).not.toHaveClass(/is-met/)
  await password.fill('a'.repeat(12))
  await expect(rules.first()).toHaveClass(/is-met/)
  await password.fill('中'.repeat(24))
  await expect(rules.last()).toContainText('72 / maximum 72')
  await expect(rules.last()).toHaveClass(/is-met/)
  await password.fill('中'.repeat(25))
  await expect(rules.last()).toContainText('75 / maximum 72')
  await expect(rules.last()).toHaveClass(/is-invalid/)
  await expect(password).toHaveAttribute('aria-invalid', 'true')
  await page.getByLabel('Email', { exact: true }).fill('invalid-byte-limit@example.test')
  await page.getByLabel('Display name', { exact: true }).fill('Password boundary check')
  await page.getByLabel('Confirm password', { exact: true }).fill('中'.repeat(25))
  await page.locator('form .primary-button').click()
  await expect(page.getByRole('alert')).toContainText('Check the form')
  expect(registrations).toEqual([])
  await ctx.close()
})

test('unverified account resends mail once while keeping its account panel visible', async ({ browser }) => {
  const account = await request.newContext({ baseURL: origin })
  const email = 'stage5-unverified-' + Date.now() + '@example.test'
  const password = 'stage5-unverified-password'
  let ctx, release
  const gate = new Promise((resolve) => {
    release = resolve
  })
  try {
    const registration = await secure(account, 'post', '/api/v1/auth/register', {
      email,
      password,
      nickname: 'Unverified account',
      locale: 'en-US',
    })
    expect(registration.status(), await registration.text()).toBe(201)
    expect((await signIn(account, email, password)).status()).toBe(200)
    ctx = await browser.newContext({ locale: 'en-US', storageState: await account.storageState() })
    const page = await ctx.newPage()
    await page.goto('/account')
    const banner = page.locator('.ly-verify-banner')
    await expect(banner).toContainText(email)
    await expect(page.locator('.ly-account-bento')).toBeVisible()
    const send = banner.getByRole('button')
    let sends = 0
    await page.route('**/api/v1/auth/resend-verification', async (route) => {
      sends++
      await gate
      await route.continue()
    })
    await send.click()
    await expect(send).toBeDisabled()
    await expect.poll(() => sends).toBe(1)
    await send.dispatchEvent('click')
    await expect(page.locator('.ly-account-bento')).toBeVisible()
    await expect(page.locator('.ly-account-content .el-skeleton')).toHaveCount(0)
    const sent = page.waitForResponse((r) => r.url().endsWith('/api/v1/auth/resend-verification'))
    release()
    expect((await sent).status()).toBe(202)
    await expect(send).toBeEnabled()
    await expect(page.locator('.ly-notice[role="status"]')).toHaveText(
      'If the account exists, a verification email is on its way.',
    )
    expect(sends).toBe(1)
    await expect
      .poll(async () => {
        const messages = await (await fetch('http://127.0.0.1:8025/api/messages')).json()
        return messages.filter((message) => message.to.includes(email)).length
      })
      .toBe(2)
  } finally {
    release()
    await ctx?.close()
    await account.dispose()
  }
})

test('account profile saves in place and navigation refreshes account panels', async ({ browser }) => {
  const ctx = await browser.newContext({
    locale: 'en-US',
    storageState: await user.storageState(),
    permissions: ['clipboard-read', 'clipboard-write'],
  })
  let release
  const gate = new Promise((resolve) => {
    release = resolve
  })
  try {
    const page = await ctx.newPage()
    await page.goto('/account')
    await page.getByRole('button', { name: 'Copy Linyan ID', exact: true }).click()
    await expect(page.getByRole('button', { name: 'Copied', exact: true })).toBeVisible()
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(userInfo.id)
    await page.locator('.ly-account-shortcuts').getByRole('link').first().click()
    await expect(page).toHaveURL(/\/account\/profile$/)
    const name = 'Stage 5 profile ' + Date.now()
    const nickname = page.getByLabel('Display name', { exact: true })
    await nickname.fill(name)
    await expect(page.locator('.ly-profile-preview strong')).toHaveText(name)
    await page.route(
      '**/api/v1/account/profile',
      async (route) => {
        await gate
        await route.continue()
      },
      { times: 1 },
    )
    const save = page.getByRole('button', { name: 'Save profile', exact: true })
    await save.click()
    await expect(save).toBeDisabled()
    await expect(nickname).toBeVisible()
    await expect(page.locator('.ly-account-content .el-skeleton')).toHaveCount(0)
    release()
    await expect(page.getByRole('status')).toContainText('Profile updated.')
    expect((await (await user.get('/api/v1/auth/me')).json()).nickname).toBe(name)
    const nav = page.getByRole('navigation', { name: 'Account center', exact: true })
    for (const [section, label] of [
      ['sessions', 'Active sessions'],
      ['grants', 'Authorized apps'],
      ['audit', 'Security activity'],
    ]) {
      const loaded = page.waitForResponse(
        (r) => r.url().endsWith('/api/v1/account/' + section) && r.status() === 200,
      )
      await nav.getByRole('link', { name: label, exact: true }).click()
      await loaded
      await expect(page.getByRole('heading', { level: 1, name: label, exact: true })).toBeVisible()
      await expect(page.locator('.ly-account-loading')).toHaveCount(0)
    }
    await expect(page.locator('.ly-audit-timeline')).toContainText('Profile updated')
  } finally {
    release()
    await ctx.close()
  }
})

test('account session and grant actions update only their affected records', async ({ browser }) => {
  const other = await request.newContext({ baseURL: origin })
  const another = await request.newContext({ baseURL: origin })
  const ctx = await browser.newContext({ locale: 'en-US', storageState: await user.storageState() })
  try {
    await signIn(other, credentials.email, credentials.password)
    const otherId = (await (await other.get('/api/v1/account/sessions')).json()).find((s) => s.current).id
    const page = await ctx.newPage()
    await page.goto('/account/sessions')
    await page
      .locator('[data-session-id="' + otherId + '"]')
      .getByRole('button', { name: 'Sign out', exact: true })
      .click()
    await expect(page.locator('[data-session-id="' + otherId + '"]')).toHaveCount(0)
    await expect(page.locator('.ly-account-content .el-skeleton')).toHaveCount(0)
    expect((await other.get('/api/v1/auth/me')).status()).toBe(401)
    await signIn(another, credentials.email, credentials.password)
    const nav = page.locator('.ly-workspace-nav')
    await nav.getByRole('link', { name: 'Overview', exact: true }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Overview', exact: true })).toBeVisible()
    await nav.getByRole('link', { name: 'Active sessions', exact: true }).click()
    await page.getByRole('button', { name: 'Sign out other sessions', exact: true }).click()
    await expect(page.locator('.ly-session-row')).toHaveCount(1)
    await expect(page.locator('.ly-session-row')).toContainText('This session')
    expect((await another.get('/api/v1/auth/me')).status()).toBe(401)
    expect((await user.get('/api/v1/auth/me')).status()).toBe(200)
    await secure(user, 'delete', '/api/v1/account/grants/' + confId)
    const flow = await newFlow()
    const tokens = await exchange(flow, await authorize(flow))
    await nav.getByRole('link', { name: 'Authorized apps', exact: true }).click()
    const card = page.locator('[data-client-id="' + confId + '"]')
    await expect(card).toContainText('Email and verification status')
    await card.getByRole('button', { name: 'Revoke access', exact: true }).click()
    await page
      .locator('.linyan-confirm-box')
      .getByRole('button', { name: 'Revoke access', exact: true })
      .click()
    await expect(card).toHaveCount(0)
    await expect(page.locator('.ly-account-content .el-skeleton')).toHaveCount(0)
    await expect(oidc.fetchUserInfo(config, tokens.access_token, userInfo.id)).rejects.toThrow()
  } finally {
    await ctx.close()
    await other.dispose()
    await another.dispose()
  }
})

test('account password rules preserve failed input and successful changes keep this session', async ({
  browser,
}) => {
  const other = await request.newContext({ baseURL: origin })
  const ctx = await browser.newContext({ locale: 'en-US', storageState: await user.storageState() })
  try {
    await signIn(other, credentials.email, credentials.password)
    const page = await ctx.newPage()
    const submitted = []
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/api/v1/account/password')) submitted.push(r.url())
    })
    await page.goto('/account/security')
    const current = page.getByLabel('Current password', { exact: true })
    const password = page.getByLabel('New password', { exact: true })
    const confirm = page.getByLabel('Confirm new password', { exact: true })
    const button = page.getByRole('button', { name: 'Update password', exact: true })
    await current.fill('incorrect-current-password')
    await password.fill('中'.repeat(25))
    await confirm.fill('中'.repeat(25))
    await button.click()
    await expect(page.locator('.ly-password-rule.is-invalid')).toContainText('75 / maximum 72')
    await expect(page.getByRole('alert')).toBeVisible()
    expect(submitted).toHaveLength(0)
    const next = 'stage5-new-password-' + Date.now()
    await password.fill(next)
    await confirm.fill(next)
    await button.click()
    await expect(page.getByRole('alert')).toContainText('current password is incorrect')
    await expect(password).toHaveValue(next)
    await expect(current).toHaveValue('incorrect-current-password')
    await expect(page.locator('.ly-account-content .el-skeleton')).toHaveCount(0)
    await current.fill(credentials.password)
    await button.click()
    await expect(page.getByRole('status')).toContainText('Password updated.')
    credentials.password = next
    await expect(password).toHaveValue('')
    await expect(current).toHaveValue('')
    expect((await user.get('/api/v1/auth/me')).status()).toBe(200)
    expect((await other.get('/api/v1/auth/me')).status()).toBe(401)
  } finally {
    await ctx.close()
    await other.dispose()
  }
})

test('sessions belong to their owner, expire, and user disablement revokes tokens', async ({ browser }) => {
  const own = await (await user.get('/api/v1/account/sessions')).json()
  const adminSessions = await (await admin.get('/api/v1/account/sessions')).json()
  expect((await secure(user, 'delete', '/api/v1/account/sessions/' + adminSessions[0].id)).status()).toBe(204)
  expect((await admin.get('/api/v1/auth/me')).status()).toBe(200)
  const second = await request.newContext({ baseURL: origin })
  expect((await signIn(second, credentials.email, credentials.password)).status()).toBe(200)
  expect((await secure(user, 'delete', '/api/v1/account/sessions')).status()).toBe(204)
  expect((await second.get('/api/v1/auth/me')).status()).toBe(401)
  await second.dispose()
  const expiring = await request.newContext({ baseURL: origin })
  expect((await signIn(expiring, credentials.email, credentials.password)).status()).toBe(200)
  const expiringId = (await (await expiring.get('/api/v1/account/sessions')).json()).find((s) => s.current).id
  const ctx = await browser.newContext({ baseURL: origin, storageState: await expiring.storageState() })
  const p = await ctx.newPage()
  await p.goto('/account')
  if (origin === 'http://127.0.0.1:5174') {
    const db = new pg.Client({
      host: '127.0.0.1',
      port: 5432,
      user: 'linyan',
      password: 'local-development-only',
      database: 'linyan_e2e',
    })
    await db.connect()
    await db.query('update spring_session set last_access_time=0,expiry_time=0 where session_id=$1', [
      expiringId,
    ])
    await db.end()
  } else {
    await ctx.clearCookies()
  }
  await p.reload()
  await expect(p).toHaveURL(/\/login$/)
  await ctx.close()
  await expiring.dispose()
  const flow = await newFlow(),
    callback = await authorize(flow),
    issued = await exchange(flow, callback)
  expect(
    (
      await secure(admin, 'patch', '/api/v1/admin/users/' + userInfo.id + '/status', {
        status: 'DISABLED',
        confirmed: true,
      })
    ).status(),
  ).toBe(204)
  expect((await user.get('/api/v1/auth/me')).status()).toBe(401)
  await expect(oidc.fetchUserInfo(config, issued.access_token, userInfo.id)).rejects.toThrow()
  await expect(oidc.refreshTokenGrant(config, issued.refresh_token)).rejects.toThrow()
  expect((await signIn(user, credentials.email, credentials.password)).status()).toBe(401)
  expect(
    (
      await secure(admin, 'patch', '/api/v1/admin/users/' + userInfo.id + '/status', {
        status: 'ACTIVE',
        confirmed: true,
      })
    ).status(),
  ).toBe(204)
  expect((await signIn(user, credentials.email, credentials.password)).status()).toBe(200)
  expect(own.length).toBeGreaterThan(0)
})

test('password changes preserve this session, revoke others, and reset expires all sessions', async () => {
  const second = await request.newContext({ baseURL: origin })
  expect((await signIn(second, credentials.email, credentials.password)).status()).toBe(200)
  const newPassword = 'changed-password-' + Date.now()
  expect(
    (
      await secure(user, 'post', '/api/v1/account/password', {
        currentPassword: credentials.password,
        password: newPassword,
      })
    ).status(),
  ).toBe(204)
  expect((await user.get('/api/v1/auth/me')).status()).toBe(200)
  expect((await second.get('/api/v1/auth/me')).status()).toBe(401)
  expect((await signIn(second, credentials.email, credentials.password)).status()).toBe(401)
  expect((await signIn(second, credentials.email, newPassword)).status()).toBe(200)
  expect(
    (await secure(user, 'post', '/api/v1/auth/forgot-password', { email: credentials.email })).status(),
  ).toBe(202)
  const mail = await mails(credentials.email),
    token = mail.text.match(/token=([A-Za-z0-9_-]{43})/)[1]
  expect(
    (
      await secure(user, 'post', '/api/v1/auth/reset-password', {
        token,
        password: 'reset-password-' + Date.now(),
      })
    ).status(),
  ).toBe(204)
  expect((await user.get('/api/v1/auth/me')).status()).toBe(401)
  expect((await second.get('/api/v1/auth/me')).status()).toBe(401)
  await second.dispose()
})
