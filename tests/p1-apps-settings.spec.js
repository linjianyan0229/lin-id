import { test, expect, request } from '@playwright/test'
import fs from 'node:fs/promises'
import * as oidc from 'openid-client'
import pg from 'pg'
import { createServer } from 'node:http'
const origin = process.env.ID_ORIGIN || 'http://127.0.0.1:5174'
const stateDir = process.env.LOCAL_STATE_DIR || '.local/e2e'
let admin, user, userId, application, adminCredentials, baseline
const registration = {
  registrationOpen: true,
  allowUserAppCreation: true,
  maxAppsPerUser: 20,
  confirmed: true,
}
async function secure(ctx, method, url, data, form = false) {
  const csrf = await (await ctx.get('/api/v1/auth/csrf')).json()
  return ctx[method](url, {
    headers: { [csrf.headerName]: csrf.token },
    ...(data ? { [form ? 'form' : 'data']: data } : {}),
  })
}
async function signIn(ctx, credentials) {
  return secure(ctx, 'post', '/api/v1/auth/login', credentials, true)
}
test.describe.configure({ mode: 'serial' })
test.beforeAll(async () => {
  adminCredentials = JSON.parse(await fs.readFile(stateDir + '/dev-admin.json', 'utf8'))
  admin = await request.newContext({ baseURL: origin })
  expect((await signIn(admin, adminCredentials)).status()).toBe(200)
  if (origin === 'http://127.0.0.1:5176') {
    const db = new pg.Client({
      host: '127.0.0.1',
      port: 5432,
      user: 'linyan',
      password: 'local-development-only',
      database: 'linyan_e2e',
    })
    await db.connect()
    try {
      await db.query('delete from rate_limit')
    } finally {
      await db.end()
    }
  }
  baseline = await (await admin.get('/api/v1/admin/settings')).json()
  expect((await secure(admin, 'put', '/api/v1/admin/settings/registration', registration)).status()).toBe(200)
  user = await request.newContext({ baseURL: origin })
  const credentials = { email: 'p1-e2e-' + Date.now() + '@example.test', password: 'p1-regression-password' }
  const created = await secure(user, 'post', '/api/v1/auth/register', {
    ...credentials,
    nickname: 'P1 Developer',
    locale: 'en-US',
  })
  expect(created.status(), await created.text()).toBe(201)
  userId = (await created.json()).id
  const messages = await (await fetch('http://127.0.0.1:8025/api/messages')).json()
  const token = messages
    .find((m) => m.to.includes(credentials.email))
    .text.match(/token=([A-Za-z0-9_-]{43})/)[1]
  expect((await secure(user, 'post', '/api/v1/auth/verify', { token })).status()).toBe(204)
  expect((await signIn(user, credentials)).status()).toBe(200)
  await fs.mkdir('.local/p1-screenshots', { recursive: true })
})
test.afterAll(async () => {
  if (admin && baseline) {
    await secure(admin, 'put', '/api/v1/admin/settings/registration', {
      ...baseline.registration,
      confirmed: true,
    })
    await secure(admin, 'put', '/api/v1/admin/settings/mail', {
      ...baseline.mail,
      password: '',
      clearPassword: true,
      confirmed: true,
    })
    await secure(admin, 'put', '/api/v1/admin/settings/turnstile', {
      ...baseline.turnstile,
      enabled: false,
      clearSecretKey: true,
      confirmed: true,
    })
  }
  await user?.dispose()
  await admin?.dispose()
})

test('developer creates an icon app, copies credentials, completes both OIDC callbacks and resets its secret', async ({
  browser,
}) => {
  const ctx = await browser.newContext({
    locale: 'en-US',
    baseURL: origin,
    storageState: await user.storageState(),
    permissions: ['clipboard-read', 'clipboard-write'],
  })
  const callbackServer = createServer((req, res) => {
    res.writeHead(200, { 'content-type': 'text/plain' })
    res.end('Callback received')
  })
  try {
    await new Promise((resolve, reject) => {
      callbackServer.once('error', reject)
      callbackServer.listen(3998, '127.0.0.1', resolve)
    })
    const page = await ctx.newPage()
    await page.goto('/account/apps')
    await page.getByRole('button', { name: 'Create app', exact: true }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('App name', { exact: true }).fill('P1 Connected Workspace')
    await dialog.getByLabel('App homepage URL', { exact: true }).fill('http://127.0.0.1:3998')
    await expect(dialog.getByLabel('Backend callback URL', { exact: true })).toHaveValue(
      'http://127.0.0.1:3998/api/auth/linyan/callback',
    )
    await expect(dialog.getByLabel('Frontend callback URL', { exact: true })).toHaveValue(
      'http://127.0.0.1:3998/auth/callback',
    )
    const png = await page.evaluate(() => {
      const c = document.createElement('canvas')
      c.width = c.height = 16
      const g = c.getContext('2d')
      g.fillStyle = '#0f9d7a'
      g.fillRect(0, 0, 16, 16)
      return c.toDataURL('image/png').split(',')[1]
    })
    await dialog
      .locator('input[type=file]')
      .setInputFiles({ name: 'icon.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64') })
    await page.screenshot({ path: '.local/p1-screenshots/app-create.png', fullPage: true })
    await page.setViewportSize({ width: 390, height: 844 })
    await page.screenshot({
      path: '.local/p1-screenshots/app-create-mobile.png',
      fullPage: true,
      animations: 'disabled',
    })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(true)
    await page.setViewportSize({ width: 1280, height: 900 })
    const response = page.waitForResponse(
      (r) => r.request().method() === 'POST' && r.url().endsWith('/api/v1/account/apps'),
    )
    await dialog.getByRole('button', { name: 'Create app', exact: true }).click()
    application = await (await response).json()
    expect(application.id).toMatch(/^ly_app_[a-z0-9_-]{16}$/)
    expect(application.secret).toHaveLength(43)
    await expect(
      dialog.getByText('This secret is shown only once. Copy and store it securely.'),
    ).toBeVisible()
    await dialog.getByRole('button', { name: 'Copy Client Secret', exact: true }).click()
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(application.secret)
    await dialog.getByRole('button', { name: 'Copy .env configuration', exact: true }).click()
    expect(await page.evaluate(() => navigator.clipboard.readText())).toContain(
      'LINYAN_CLIENT_ID=' + application.id,
    )
    expect((await page.evaluate(() => navigator.clipboard.readText())).split('\n')).toHaveLength(5)
    await page.screenshot({ path: '.local/p1-screenshots/app-credentials.png', fullPage: true })
    await page.setViewportSize({ width: 390, height: 844 })
    await page.screenshot({
      path: '.local/p1-screenshots/app-credentials-mobile.png',
      fullPage: true,
      animations: 'disabled',
    })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(true)
    await page.setViewportSize({ width: 1280, height: 900 })
    await dialog.getByRole('button', { name: 'Done', exact: true }).click()
    const card = page.locator('[data-app-id="' + application.id + '"]')
    await expect(card.locator('.ly-app-icon img')).toBeVisible()
    await expect.poll(() => card.locator('.ly-app-icon img').evaluate((img) => img.naturalWidth)).toBe(16)
    const api = await oidc.discovery(
      new URL(origin),
      application.id,
      { client_secret: application.secret },
      oidc.ClientSecretBasic(application.secret),
      { execute: [oidc.allowInsecureRequests, oidc.enableNonRepudiationChecks] },
    )
    let tokens
    for (const callback of [application.backendCallbackUrl, application.frontendCallbackUrl]) {
      await secure(user, 'delete', '/api/v1/account/grants/' + application.id)
      const verifier = oidc.randomPKCECodeVerifier(),
        state = oidc.randomState(),
        nonce = oidc.randomNonce()
      const url = oidc.buildAuthorizationUrl(api, {
        redirect_uri: callback,
        scope: 'openid profile email',
        code_challenge: await oidc.calculatePKCECodeChallenge(verifier),
        code_challenge_method: 'S256',
        state,
        nonce,
        prompt: 'consent',
      })
      await page.goto(url.href)
      await expect(page.locator('.ly-consent-party.is-app img')).toBeVisible()
      await page.screenshot({
        path: '.local/p1-screenshots/consent-icon.png',
        fullPage: true,
        animations: 'disabled',
      })
      await page.getByRole('button', { name: 'Approve and continue', exact: true }).click()
      await expect(page).toHaveURL(/3998\/.*[?]code=/)
      tokens = await oidc.authorizationCodeGrant(api, new URL(page.url()), {
        pkceCodeVerifier: verifier,
        expectedState: state,
        expectedNonce: nonce,
      })
      expect((await oidc.fetchUserInfo(api, tokens.access_token, userId)).sub).toBe(userId)
    }
    await page.goto('/account/grants')
    await expect(page.locator('[data-client-id="' + application.id + '"] .ly-app-icon img')).toBeVisible()
    await page.goto('/account/apps')
    await card.getByRole('button', { name: 'Reset secret', exact: true }).click()
    const resetResponse = page.waitForResponse(
      (r) => r.url().endsWith('/secret') && r.request().method() === 'POST',
    )
    await page
      .locator('.linyan-confirm-box')
      .getByRole('button', { name: 'Reset secret', exact: true })
      .click()
    const secret = (await (await resetResponse).json()).secret
    expect(secret).not.toBe(application.secret)
    await expect(page.getByRole('dialog').getByText(secret, { exact: true })).toBeVisible()
    await expect(oidc.fetchUserInfo(api, tokens.access_token, userId)).rejects.toThrow()
    application.secret = secret
    await page.getByRole('dialog').getByRole('button', { name: 'Done', exact: true }).click()
  } finally {
    await ctx.close()
    callbackServer.close()
  }
})

test('administrator changes registration live, saves SMTP and receives a real test email', async ({
  browser,
}) => {
  const ctx = await browser.newContext({
    locale: 'en-US',
    baseURL: origin,
    storageState: await admin.storageState(),
  })
  try {
    const page = await ctx.newPage()
    await page.goto('/admin/settings')
    const policy = page
      .locator('.ly-section-card')
      .filter({ has: page.getByRole('heading', { name: 'Registration and workspace policy', exact: true }) })
    await policy.getByRole('switch', { name: 'Allow public registration', exact: true }).locator('..').click()
    await policy.locator('.ly-confirm-strip .el-checkbox').click()
    await policy.getByRole('button', { name: 'Save changes', exact: true }).click()
    await expect(policy.getByRole('status')).toContainText('System settings saved.')
    expect((await (await admin.get('/api/v1/auth/config')).json()).registrationOpen).toBe(false)
    await policy.getByRole('switch', { name: 'Allow public registration', exact: true }).locator('..').click()
    await policy.locator('.ly-confirm-strip .el-checkbox').click()
    await policy.getByRole('button', { name: 'Save changes', exact: true }).click()
    await expect
      .poll(async () => (await (await admin.get('/api/v1/auth/config')).json()).registrationOpen)
      .toBe(true)
    const mail = page
      .locator('.ly-section-card')
      .filter({ has: page.getByRole('heading', { name: 'Email delivery · SMTP', exact: true }) })
    await mail
      .getByRole('switch', { name: 'Use SMTP settings from the dashboard', exact: true })
      .locator('..')
      .click()
    await mail.getByLabel('SMTP server', { exact: true }).fill('127.0.0.1')
    await mail.getByLabel('Port', { exact: true }).fill('1025')
    await mail.getByRole('combobox', { name: 'Transport encryption', exact: true }).focus()
    await page.keyboard.press('Enter')
    await page.getByRole('option', { name: 'No encryption', exact: true }).click()
    await mail.getByLabel('SMTP password / app password', { exact: true }).fill('p1-encrypted-smtp-password')
    await mail.getByLabel('Default sender email', { exact: true }).fill('identity@example.test')
    await mail.locator('.ly-confirm-strip .el-checkbox').click()
    await mail.getByRole('button', { name: 'Save changes', exact: true }).click()
    await expect(mail.getByRole('status')).toContainText('System settings saved.')
    const to = 'smtp-test-' + Date.now() + '@example.test'
    await mail.getByLabel('Test recipient email', { exact: true }).fill(to)
    await mail.getByRole('button', { name: 'Send test email', exact: true }).click()
    await expect(mail.getByRole('status').filter({ hasText: 'Test email sent.' })).toBeVisible()
    await expect
      .poll(async () =>
        (await (await fetch('http://127.0.0.1:8025/api/messages')).json()).some((m) => m.to.includes(to)),
      )
      .toBe(true)
    await page.reload()
    await expect(page.getByLabel('SMTP password / app password', { exact: true })).toHaveValue('')
    const snapshot = await (await admin.get('/api/v1/admin/settings')).text()
    expect(snapshot).not.toContain('p1-encrypted-smtp-password')
    expect(JSON.parse(snapshot).mail.hasPassword).toBe(true)
    await secure(admin, 'put', '/api/v1/admin/settings/mail', {
      ...baseline.mail,
      clearPassword: true,
      confirmed: true,
    })
  } finally {
    await ctx.close()
  }
})

test('Turnstile secret stays encrypted and never reappears in settings', async ({ browser }) => {
  const ctx = await browser.newContext({
    locale: 'en-US',
    baseURL: origin,
    storageState: await admin.storageState(),
  })
  try {
    const page = await ctx.newPage()
    await page.goto('/admin/settings')
    const card = page
      .locator('.ly-section-card')
      .filter({ has: page.getByRole('heading', { name: 'Cloudflare Turnstile', exact: true }) })
    await card.getByLabel('Site Key', { exact: true }).fill('1x00000000000000000000AA')
    await card.getByLabel('Secret Key', { exact: true }).fill('p1-private-turnstile-secret')
    await card.locator('.ly-confirm-strip .el-checkbox').click()
    await card.getByRole('button', { name: 'Save changes', exact: true }).click()
    await expect(card.getByRole('status')).toContainText('System settings saved.')
    await page.reload()
    await expect(card.getByLabel('Secret Key', { exact: true })).toHaveValue('')
    await expect(card.getByText('Encrypted and saved. Leave empty to keep it.')).toBeVisible()
    if (origin === 'http://127.0.0.1:5176') {
      const db = new pg.Client({
        host: '127.0.0.1',
        port: 5432,
        user: 'linyan',
        password: 'local-development-only',
        database: 'linyan_e2e',
      })
      await db.connect()
      try {
        expect(
          (
            await db.query(
              "select setting_value from system_setting where setting_key='turnstile.secret_key'",
            )
          ).rows[0].setting_value,
        ).toMatch(/^enc:v1:/)
      } finally {
        await db.end()
      }
    }
    const value = await (await admin.get('/api/v1/admin/settings')).text()
    expect(value).not.toContain('p1-private-turnstile-secret')
    expect(JSON.parse(value).turnstile.hasSecretKey).toBe(true)
  } finally {
    await ctx.close()
  }
})

test('new pages support both languages, themes, three viewports and keyboard selects', async ({
  browser,
}) => {
  test.setTimeout(180000)
  for (const locale of ['en-US', 'zh-CN'])
    for (const theme of ['light', 'dark']) {
      const ctx = await browser.newContext({
        locale,
        baseURL: origin,
        storageState: await admin.storageState(),
      })
      await ctx.addInitScript(
        ({ locale, theme }) => {
          localStorage.setItem('linyan-locale', locale)
          localStorage.setItem('linyan-theme', theme)
        },
        { locale, theme },
      )
      try {
        const page = await ctx.newPage()
        const errors = []
        page.on('pageerror', (error) => errors.push(error.message))
        for (const width of [390, 768, 1280]) {
          await page.setViewportSize({ width, height: width === 390 ? 844 : width === 768 ? 1024 : 900 })
          for (const path of ['/account/apps', '/admin/settings']) {
            await ctx.addCookies((await (path.includes('/admin') ? admin : user).storageState()).cookies)
            await page.goto(path)
            await expect(page.getByRole('heading', { level: 1 })).toHaveText(
              locale === 'en-US'
                ? path.includes('/admin')
                  ? 'System settings'
                  : 'App integration'
                : path.includes('/admin')
                  ? '系统配置'
                  : '应用对接',
            )
            await expect(page.locator('.el-skeleton')).toHaveCount(0)
            await expect(page.locator('html')).toHaveAttribute('lang', locale)
            expect(await page.locator('html').evaluate((el) => el.classList.contains('dark'))).toBe(
              theme === 'dark',
            )
            expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(
              true,
            )
            await page.screenshot({
              path:
                '.local/p1-screenshots/' +
                path.split('/').slice(1).join('-') +
                '-' +
                locale +
                '-' +
                theme +
                '-' +
                width +
                '.png',
              fullPage: true,
              animations: 'disabled',
            })
            if (path.includes('/admin')) {
              const select = page.getByRole('combobox', {
                name: locale === 'en-US' ? 'Transport encryption' : '传输加密',
                exact: true,
              })
              await select.focus()
              await page.keyboard.press('Enter')
              await expect(select).toHaveAttribute('aria-expanded', 'true')
              await page.keyboard.press('ArrowDown')
              await page.keyboard.press('Escape')
              await expect(select).toHaveAttribute('aria-expanded', 'false')
            }
          }
        }
        expect(errors).toEqual([])
      } finally {
        await ctx.close()
      }
    }
})

test('Turnstile loads only when protected and follows theme, language, expiry and failed submissions', async ({
  browser,
}) => {
  const ctx = await browser.newContext({ locale: 'en-US', baseURL: origin })
  let scriptRequests = 0,
    loginRequests = 0,
    submittedToken
  try {
    const page = await ctx.newPage()
    await page.route('https://challenges.cloudflare.com/turnstile/v0/api.js*', async (route) => {
      scriptRequests++
      await route.fulfill({
        contentType: 'application/javascript',
        body: String.raw`
        window.testCaptcha = { renders: [], removed: [], resets: [] };
        let latest;
        window.turnstile = {
          render(element, options) {
            latest = options;
            window.testCaptcha.renders.push({ action: options.action, theme: options.theme, language: options.language });
            element.textContent = 'Test verification widget';
            return String(window.testCaptcha.renders.length);
          },
          remove(id) { window.testCaptcha.removed.push(id); },
          reset(id) { window.testCaptcha.resets.push(id); }
        };
        window.testCaptcha.respond = () => latest.callback('browser-test-token');
        window.testCaptcha.expire = () => latest['expired-callback']();
        window.testCaptcha.fail = () => latest['error-callback']();
      `,
      })
    })
    await page.goto('/login')
    await expect(page.getByRole('button', { name: 'Sign in', exact: true })).toBeEnabled()
    await expect(page.locator('.ly-turnstile-shell')).toHaveCount(0)
    expect(scriptRequests).toBe(0)
    await page.route('**/api/v1/auth/config', (route) =>
      route.fulfill({
        json: {
          registrationOpen: true,
          allowUserAppCreation: true,
          turnstile: { enabled: true, siteKey: 'browser-test-site', theme: 'auto', actions: { login: true } },
        },
      }),
    )
    await page.reload()
    await expect.poll(() => page.evaluate(() => window.testCaptcha?.renders.length)).toBe(1)
    expect(scriptRequests).toBe(1)
    await page.getByRole('button', { name: 'Theme', exact: true }).click()
    await page.getByRole('menuitem', { name: 'Dark', exact: true }).click()
    await expect.poll(() => page.evaluate(() => window.testCaptcha.renders.at(-1).theme)).toBe('dark')
    await page.getByRole('button', { name: 'Language', exact: true }).click()
    await page.getByRole('menuitem', { name: '简体中文', exact: true }).click()
    await expect.poll(() => page.evaluate(() => window.testCaptcha.renders.at(-1).language)).toBe('zh-cn')
    await page.getByRole('button', { name: '语言', exact: true }).click()
    await page.getByRole('menuitem', { name: 'English', exact: true }).click()
    await page.getByLabel('Email', { exact: true }).fill(adminCredentials.email)
    await page.getByLabel('Password', { exact: true }).fill(adminCredentials.password)
    await page.route('**/api/v1/auth/login', async (route) => {
      loginRequests++
      submittedToken = new URLSearchParams(route.request().postData()).get('turnstileToken')
      await route.fulfill({ status: 401, json: { code: 'INVALID_CREDENTIALS' } })
    })
    await page.getByRole('button', { name: 'Sign in', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('Complete human verification first.')
    expect(loginRequests).toBe(0)
    await page.evaluate(() => {
      window.testCaptcha.respond()
      window.testCaptcha.expire()
    })
    await page.getByRole('button', { name: 'Sign in', exact: true }).click()
    expect(loginRequests).toBe(0)
    await page.evaluate(() => window.testCaptcha.respond())
    await page.getByRole('button', { name: 'Sign in', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('The email or password is incorrect.')
    expect(submittedToken).toBe('browser-test-token')
    expect(await page.evaluate(() => window.testCaptcha.resets.length)).toBeGreaterThan(0)
    await page.evaluate(() => window.testCaptcha.fail())
    await expect(page.locator('.ly-turnstile-error')).toBeVisible()
    await page.locator('.ly-turnstile-error').getByRole('button', { name: 'Try again', exact: true }).click()
    await expect(page.locator('.ly-turnstile-error')).toHaveCount(0)
    expect(await page.evaluate(() => window.testCaptcha.removed.length)).toBeGreaterThan(0)
    expect(scriptRequests).toBe(1)
    await page.unroute('**/api/v1/auth/login')
    await page.evaluate(() => window.testCaptcha.respond())
    await page.getByRole('button', { name: 'Sign in', exact: true }).click()
    await expect(page).toHaveURL('/account')
    await expect(page.locator('.ly-turnstile-shell')).toHaveCount(0)
  } finally {
    await ctx.close()
  }
})

test('favicon is a real SVG and developer deletes the app with confirmation', async ({ browser }) => {
  const favicon = await user.get('/favicon.svg')
  expect(favicon.status()).toBe(200)
  expect(favicon.headers()['content-type']).toContain('image/svg+xml')
  expect(await favicon.text()).toContain('M7 12 15 4v24h20l-8 8H7V12Z')
  const ctx = await browser.newContext({
    locale: 'en-US',
    baseURL: origin,
    storageState: await user.storageState(),
  })
  try {
    const page = await ctx.newPage()
    await page.goto('/account/apps')
    const card = page.locator('[data-app-id="' + application.id + '"]')
    await card.getByRole('button', { name: 'Delete app', exact: true }).click()
    await page.locator('.linyan-confirm-box').getByRole('button', { name: 'Delete app', exact: true }).click()
    await expect(card).toHaveCount(0)
    expect((await user.get('/api/v1/account/apps/' + application.id)).status()).toBe(404)
  } finally {
    await ctx.close()
  }
})
