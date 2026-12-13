import { test, expect, request } from '@playwright/test'
import fs from 'node:fs/promises'
import crypto from 'node:crypto'
import { createServer } from 'node:http'
import * as oidc from 'openid-client'

const origin = process.env.ID_ORIGIN || 'http://127.0.0.1:5174'
const stateDir = process.env.LOCAL_STATE_DIR || '.local/e2e'
const usagePath = '/api/v1/account/grants/usage'
const heatmapPath = '/api/v1/admin/analytics/user-heatmap'
const viewports = [
  { width: 390, height: 844 },
  { width: 768, height: 1024 },
  { width: 1280, height: 900 },
]
let admin, user, userId, clientId, config

async function secure(ctx, method, path, data, form = false) {
  const csrf = await (await ctx.get('/api/v1/auth/csrf')).json()
  return ctx[method](path, {
    headers: { [csrf.headerName]: csrf.token },
    ...(data === undefined ? {} : { [form ? 'form' : 'data']: data }),
  })
}

test.beforeAll(async () => {
  admin = await request.newContext({ baseURL: origin })
  const credentials = JSON.parse(await fs.readFile(stateDir + '/dev-admin.json', 'utf8'))
  expect((await secure(admin, 'post', '/api/v1/auth/login', credentials, true)).status()).toBe(200)
  user = await request.newContext({ baseURL: origin })
  const suffix = crypto.randomUUID()
  const account = { email: 'p3-' + suffix + '@example.test', password: 'p3-analytics-password' }
  const registered = await secure(user, 'post', '/api/v1/auth/register', {
    ...account,
    nickname: 'P3 Analytics',
    locale: 'en-US',
  })
  expect(registered.status(), await registered.text()).toBe(201)
  userId = (await registered.json()).id
  const messages = await (await fetch('http://127.0.0.1:8025/api/messages')).json()
  const token = messages
    .find((mail) => mail.to.includes(account.email))
    .text.match(/token=([A-Za-z0-9_-]{43})/)[1]
  expect((await secure(user, 'post', '/api/v1/auth/verify', { token })).status()).toBe(204)
  expect((await secure(user, 'post', '/api/v1/auth/login', account, true)).status()).toBe(200)
  clientId = 'p3-' + suffix
  const created = await secure(admin, 'post', '/api/v1/admin/applications', {
    id: clientId,
    name: 'P3 Analytics app',
    type: 'CONFIDENTIAL',
    redirectUris: ['http://127.0.0.1:3999/callback'],
    scopes: ['openid', 'profile', 'email'],
    confirmed: true,
  })
  expect(created.status(), await created.text()).toBe(201)
  const { secret } = await created.json()
  config = await oidc.discovery(
    new URL(origin),
    clientId,
    { client_secret: secret },
    oidc.ClientSecretBasic(secret),
    { execute: [oidc.allowInsecureRequests] },
  )
})
test.afterAll(async () => {
  await user?.dispose()
  await admin?.dispose()
})

async function contextFor(browser, api, language = 'en-US', theme = 'light') {
  const context = await browser.newContext({
    baseURL: origin,
    storageState: await api.storageState(),
    locale: language,
    timezoneId: 'Asia/Shanghai',
  })
  await context.addInitScript(
    ({ language, theme }) => {
      localStorage.setItem('linyan-locale', language)
      localStorage.setItem('linyan-theme', theme)
    },
    { language, theme },
  )
  return context
}

async function fits(page, card) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(await card.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
}
async function changed(page, path, action) {
  const response = page.waitForResponse((r) => r.url().includes(path) && r.request().method() === 'GET')
  await action()
  const result = await response
  expect(result.status(), await result.text()).toBe(200)
  return result.json()
}

test('real OIDC accesses render continuous bars, filter grant cards and retain revoked history', async ({
  browser,
}) => {
  const context = await contextFor(browser, user)
  const page = await context.newPage()
  const callbackServer = createServer((req, res) => {
    res.writeHead(200, { 'content-type': 'text/plain' })
    res.end('OIDC callback')
  })
  try {
    await new Promise((resolve, reject) => {
      callbackServer.once('error', reject)
      callbackServer.listen(3999, '127.0.0.1', resolve)
    })
    await page.goto('/account/grants')
    const chart = page.locator('.ly-grant-usage')
    await expect(chart.getByText('No accesses in this period', { exact: true })).toBeVisible()
    await expect(chart.locator('svg.ly-usage-chart')).toHaveCount(0)
    const verifier = oidc.randomPKCECodeVerifier(),
      state = oidc.randomState(),
      nonce = oidc.randomNonce()
    const flow = oidc.buildAuthorizationUrl(config, {
      redirect_uri: 'http://127.0.0.1:3999/callback',
      scope: 'openid profile email',
      state,
      nonce,
      code_challenge: await oidc.calculatePKCECodeChallenge(verifier),
      code_challenge_method: 'S256',
      prompt: 'consent',
    })
    await page.goto(flow.href)
    await page.getByRole('button', { name: 'Approve and continue' }).click()
    await page.waitForURL('http://127.0.0.1:3999/callback**')
    const callback = new URL(page.url())
    await page.goto('/account/grants')
    const grant = page.locator('.ly-grant-card').filter({ hasText: 'P3 Analytics app' })
    const count = grant.locator('.ly-grant-usage-summary > span')
    await expect(count).toHaveText('0 accesses in the last 30 days')
    const tokens = await oidc.authorizationCodeGrant(config, callback, {
      pkceCodeVerifier: verifier,
      expectedState: state,
      expectedNonce: nonce,
    })
    await page.reload()
    await expect(count).toHaveText('1 access in the last 30 days')
    await expect(chart.locator('.ly-usage-day').last()).toHaveAttribute('aria-label', /1 access \(/)
    await oidc.fetchUserInfo(config, tokens.access_token, userId)
    await page.reload()
    await expect(page.locator('h1')).toHaveCount(1)
    await expect(page.locator('h1')).toHaveText('Authorized apps')
    await expect(chart.getByTestId('usage-total')).toHaveText('2')
    await expect(count).toHaveText('2 accesses in the last 30 days')
    for (const viewport of viewports) {
      await page.setViewportSize(viewport)
      const summary = await count.boundingBox()
      const link = await grant.locator('.ly-grant-focus').boundingBox()
      const label = await grant.locator('.ly-grant-focus > span').boundingBox()
      expect(Math.abs(label.x - summary.x)).toBeLessThanOrEqual(1)
      expect(link.width).toBeLessThan(summary.width)
      for (const days of [7, 90, 30]) {
        const data = await changed(page, usagePath, () =>
          chart.getByRole('button', { name: days + ' days', exact: true }).click(),
        )
        expect(data.daily).toHaveLength(days)
        expect(data.summary).toMatchObject({ totalAccesses: 2, tokenIssued: 1, userInfoReads: 1 })
        await expect(chart.locator('.ly-usage-day')).toHaveCount(days)
        expect(
          await chart
            .locator('.ly-usage-day')
            .evaluateAll((bars) => bars.reduce((sum, bar) => sum + Number(bar.dataset.total), 0)),
        ).toBe(2)
        await fits(page, chart)
      }
    }
    const bars = chart.locator('.ly-usage-day')
    await bars.first().focus()
    await page.keyboard.press('ArrowRight')
    await expect(bars.nth(1)).toBeFocused()
    await expect(chart.locator('output')).toContainText('0 accesses')
    await bars.last().hover()
    await expect(chart.locator('output')).toContainText('2 accesses')
    const selected = await changed(page, usagePath, () => chart.locator('.ly-usage-ranking button').click())
    expect(selected.selectedClientId).toBe(clientId)
    await expect(grant).toHaveClass(/is-focused/)
    await expect(chart.getByText('Last accessed', { exact: true })).toBeVisible()
    await changed(page, usagePath, () => grant.getByRole('button', { name: 'View frequency' }).click())
    await expect(grant).not.toHaveClass(/is-focused/)
    await changed(page, usagePath, () => grant.getByRole('button', { name: 'View frequency' }).click())
    await grant.getByRole('button', { name: 'Revoke access', exact: true }).click()
    await changed(page, usagePath, () =>
      page.getByRole('dialog').getByRole('button', { name: 'Revoke access', exact: true }).click(),
    )
    await expect(grant).toHaveCount(0)
    await expect(chart.locator('.ly-usage-ranking')).toContainText('Revoked')
    await expect(chart.getByTestId('usage-total')).toHaveText('2')
    await expect(chart.locator('.ly-usage-ranking button')).toHaveAttribute('aria-pressed', 'false')
  } finally {
    await context.close()
    await new Promise((resolve) => callbackServer.close(resolve))
  }
})

test('admin heatmap switches every metric and range, exposes readings and avoids list refetch coupling', async ({
  browser,
}) => {
  const context = await contextFor(browser, admin)
  const page = await context.newPage()
  try {
    await page.goto('/admin/users')
    const card = page.locator('.ly-user-heatmap')
    await expect(card.locator('.ly-heatmap-cell').first()).toBeVisible()
    for (const metric of ['New registrations', 'Sign-ins and authorizations', 'Daily active users']) {
      await changed(page, heatmapPath, () => card.getByRole('button', { name: metric, exact: true }).click())
      for (const weeks of [12, 52, 26]) {
        const data = await changed(page, heatmapPath, () =>
          card.getByRole('button', { name: weeks + ' weeks', exact: true }).click(),
        )
        await expect(card.locator('.ly-heatmap-cell')).toHaveCount(data.calendar.length)
        expect(data.weekly).toEqual([])
        expect(
          data.calendar.every(
            (cell) => cell.level >= 0 && cell.level <= 4 && (cell.value === 0) === (cell.level === 0),
          ),
        ).toBe(true)
        expect(JSON.stringify(data)).not.toMatch(/password|email|nickname|user_id|@/)
      }
    }
    await card.locator('.ly-heatmap-cell').first().focus()
    await page.keyboard.press('ArrowRight')
    await expect(card.locator('.ly-heatmap-cell').nth(7)).toBeFocused()
    await expect(card.locator('output')).toContainText('Daily active users')
    await changed(page, heatmapPath, () => card.getByRole('button', { name: '52 weeks' }).click())
    for (const viewport of viewports) {
      await page.setViewportSize(viewport)
      await fits(page, card)
      if (viewport.width === 390)
        expect(
          await card.locator('.ly-heatmap-scroll').evaluate((el) => el.scrollWidth > el.clientWidth),
        ).toBe(true)
    }
    await changed(page, heatmapPath, () => card.getByRole('button', { name: 'Weekly heatmap' }).click())
    for (const metric of ['New registrations', 'Sign-ins and authorizations', 'Daily active users']) {
      await changed(page, heatmapPath, () => card.getByRole('button', { name: metric, exact: true }).click())
      for (const days of [90, 30]) {
        const data = await changed(page, heatmapPath, () =>
          card.getByRole('button', { name: 'Last ' + days + ' days' }).click(),
        )
        expect(data.weekly).toHaveLength(168)
        expect(data.calendar).toEqual([])
        await expect(card.locator('.ly-heatmap-cell')).toHaveCount(168)
      }
    }
    await card.locator('.ly-heatmap-cell').first().focus()
    await page.keyboard.press('ArrowDown')
    await expect(card.locator('.ly-heatmap-cell').nth(24)).toBeFocused()
    await expect(card.locator('output')).toContainText('Tue 00:00–00:59')
    await card.locator('.ly-heatmap-cell').nth(10).hover()
    await expect(card.locator('output')).toContainText('Mon 10:00–10:59')
    let calls = 0
    page.on('request', (req) => {
      if (req.url().includes(heatmapPath)) calls++
    })
    const directory = page.locator('.ly-admin-panel > .ly-section-card').last()
    await directory.getByRole('textbox').fill('P3 Analytics')
    await changed(page, '/api/v1/admin/users?', () => directory.getByRole('textbox').press('Enter'))
    await expect(page.locator('.ly-admin-user').first()).toContainText('P3 Analytics')
    expect(calls).toBe(0)
    const refreshed = page.waitForRequest(
      (req) => req.url().includes(heatmapPath) && req.url().includes('refresh=true'),
    )
    await card.getByRole('button', { name: 'Refresh heatmap' }).click()
    await refreshed
    await expect(card.locator('.ly-heatmap-cell')).toHaveCount(168)
    for (const viewport of viewports) {
      await page.setViewportSize(viewport)
      await fits(page, card)
    }
  } finally {
    await context.close()
  }
})

for (const language of ['zh-CN', 'en-US'])
  for (const theme of ['light', 'dark']) {
    test(
      'analytics theme, locale and responsive layout · ' + language + ' · ' + theme,
      async ({ browser }) => {
        const userContext = await contextFor(browser, user, language, theme)
        try {
          const userPage = await userContext.newPage()
          await userPage.goto('/account/grants')
          const chart = userPage.locator('.ly-grant-usage')
          await expect(chart.locator('.ly-usage-day')).toHaveCount(30)
          await expect(chart.getByTestId('usage-total')).toHaveText('2')
          for (const viewport of viewports) {
            await userPage.setViewportSize(viewport)
            await fits(userPage, chart)
          }
          await userPage
            .getByRole('button', { name: language === 'zh-CN' ? '语言' : 'Language', exact: true })
            .click()
          await userPage
            .getByRole('menuitem', { name: language === 'zh-CN' ? 'English' : '简体中文', exact: true })
            .click()
          await expect(chart.locator('.ly-usage-day').first()).toHaveAttribute(
            'aria-label',
            language === 'zh-CN' ? /accesses/ : /总计/,
          )
          await userPage
            .getByRole('button', { name: language === 'zh-CN' ? 'Theme' : '主题', exact: true })
            .click()
          const nextTheme = theme === 'dark' ? 'light' : 'dark'
          await userPage
            .getByRole('menuitem', {
              name:
                language === 'zh-CN'
                  ? nextTheme === 'dark'
                    ? 'Dark'
                    : 'Light'
                  : nextTheme === 'dark'
                    ? '深色'
                    : '浅色',
              exact: true,
            })
            .click()
          await expect(userPage.locator('html')).toHaveClass(nextTheme === 'dark' ? /dark/ : /^(?!.*dark)/)
          const fill = await chart
            .locator('.ly-usage-token')
            .first()
            .evaluate((el) => getComputedStyle(el).fill)
          expect(fill).toBe(nextTheme === 'dark' ? 'rgb(45, 212, 191)' : 'rgb(15, 157, 122)')
        } finally {
          await userContext.close()
        }
        const context = await contextFor(browser, admin, language, theme)
        const page = await context.newPage()
        try {
          for (const [path, selector] of [
            ['/account/grants', '.ly-grant-usage'],
            ['/admin/users', '.ly-user-heatmap'],
          ]) {
            await page.goto(path)
            const card = page.locator(selector)
            await expect(card.locator('.el-skeleton')).toHaveCount(0)
            await expect(card).toBeVisible()
            await expect(page.locator('html')).toHaveAttribute('lang', language)
            await expect(page.locator('html')).toHaveClass(theme === 'dark' ? /dark/ : /^(?!.*dark)/)
            await expect(card).not.toContainText(/grantsUsage.|admin.heatmap./)
            await expect(card.locator('select, option')).toHaveCount(0)
            for (const viewport of viewports) {
              await page.setViewportSize(viewport)
              await fits(page, card)
            }
          }
          await page
            .getByRole('button', { name: language === 'zh-CN' ? '语言' : 'Language', exact: true })
            .click()
          await page
            .getByRole('menuitem', { name: language === 'zh-CN' ? 'English' : '简体中文', exact: true })
            .click()
          await expect(page.locator('.ly-user-heatmap h2')).toHaveText(
            language === 'zh-CN' ? 'User activity heatmap' : '用户量热力图',
          )
          await expect(page.locator('.ly-user-heatmap .ly-heatmap-cell').first()).toHaveAttribute(
            'aria-label',
            language === 'zh-CN' ? /Daily active users/ : /日活用户/,
          )
          await page.emulateMedia({ reducedMotion: 'reduce' })
          await fits(page, page.locator('.ly-user-heatmap'))
        } finally {
          await context.close()
        }
      },
    )
  }

test('analytics retry recovers from failed requests with real responses', async ({ browser }) => {
  const context = await contextFor(browser, admin)
  const page = await context.newPage()
  try {
    for (const [path, endpoint, selector] of [
      ['/account/grants', usagePath, '.ly-grant-usage'],
      ['/admin/users', heatmapPath, '.ly-user-heatmap'],
    ]) {
      await page.route('**' + endpoint + '**', (route) => route.abort(), { times: 1 })
      await page.goto(path)
      const card = page.locator(selector)
      await expect(card.getByRole('alert')).toBeVisible()
      await changed(page, endpoint, () => card.getByRole('button', { name: 'Try again' }).click())
      await expect(card.getByRole('alert')).toHaveCount(0)
      await expect(card.locator('.ly-analytics-kpis')).toBeVisible()
    }
  } finally {
    await context.close()
  }
})
