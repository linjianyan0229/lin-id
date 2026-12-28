import { test, expect, request } from '@playwright/test'
import { createServer } from 'node:http'
import { randomUUID } from 'node:crypto'
import fs from 'node:fs/promises'
import { createGame } from '../examples/game-demo/server.js'
import { zhCN } from '../src/locales/zh-CN.js'
import { enUS } from '../src/locales/en-US.js'

const origin = process.env.ID_ORIGIN || 'http://127.0.0.1:5174'
const state = process.env.LOCAL_STATE_DIR || '.local/e2e'
const adminPath = '/api/v1/admin/games'
const prefix = '/api/v1/auth/'
const sizes = [
  [390, 844],
  [768, 1024],
  [1280, 900],
]
const nickname = 'P4 · ' + randomUUID().slice(0, 8)
let admin, player

async function secure(api, method, path, data, form = false) {
  const csrf = await (await api.get(prefix + 'csrf')).json()
  const response = await api[method](path, {
    headers: { [csrf.headerName]: csrf.token },
    ...(data ? { [form ? 'form' : 'data']: data } : {}),
  })
  expect(response.ok(), path + ' returned ' + response.status()).toBeTruthy()
  return response.status() === 204 ? null : response.json()
}

test.beforeAll(async () => {
  admin = await request.newContext({ baseURL: origin })
  player = await request.newContext({ baseURL: origin })
  await secure(
    admin,
    'post',
    prefix + 'login',
    JSON.parse(await fs.readFile(state + '/dev-admin.json', 'utf8')),
    true,
  )
  const account = { email: 'p4-' + randomUUID() + '@example.test', password: 'game-platform-testing-4' }
  await secure(player, 'post', prefix + 'register', { ...account, nickname, locale: 'zh-CN' })
  const mails = await (await fetch('http://127.0.0.1:8025/api/messages')).json()
  const token = mails.find((m) => m.to.includes(account.email)).text.match(/token=([A-Za-z0-9_-]{43})/)[1]
  await secure(player, 'post', prefix + 'verify', { token })
  await secure(player, 'post', prefix + 'login', account, true)
})
test.afterAll(async () => {
  await admin?.dispose()
  await player?.dispose()
})

async function open(browser, api, language = 'zh-CN', theme = 'light') {
  const ctx = await browser.newContext({
    baseURL: origin,
    storageState: await api.storageState(),
    locale: language,
    reducedMotion: 'reduce',
    permissions: ['clipboard-read', 'clipboard-write'],
  })
  await ctx.addInitScript(
    ({ language, theme }) => {
      if (window.top !== window || !location.protocol.startsWith('http')) return
      localStorage.setItem('linyan-locale', language)
      localStorage.setItem('linyan-theme', theme)
    },
    { language, theme },
  )
  return ctx.newPage()
}

async function demo() {
  let handler
  const server = createServer((req, res) => (handler ? handler(req, res) : res.writeHead(503).end()))
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve))
  const port = server.address().port
  const base = 'http://127.0.0.1:' + port
  const slug = 'jade-' + randomUUID().slice(0, 12)
  const key = randomUUID()
  let id
  return {
    base,
    slug,
    key,
    async start(result) {
      id = result.game.id
      handler = createGame({
        GAME_PORT: port,
        PLATFORM_ORIGIN: origin,
        PROVIDER_KEY: key,
        PLATFORM_GAME_ID: result.game.platformGameId,
        PLATFORM_SECRET: result.platformSecret,
        TICKET_PARAM: result.game.ticketParam,
      })
      const verify = await fetch(base + '/api/linyan/verify-platform', { method: 'POST' })
      expect(verify.status).toBe(200)
    },
    async stop() {
      server.closeAllConnections()
      server.close()
      if (id) {
        await secure(admin, 'patch', adminPath + '/' + id + '/status', {
          confirmed: true,
          status: 'DISABLED',
        })
        await secure(admin, 'delete', adminPath + '/' + id + '?confirmed=true')
      }
    },
  }
}

function keys(obj, prefix = '') {
  return Object.entries(obj)
    .flatMap(([k, v]) => (typeof v === 'object' ? keys(v, prefix + k + '.') : [prefix + k]))
    .sort()
}
test('P4 · locale keys are symmetric', () => {
  expect(keys(zhCN)).toEqual(keys(enUS))
})

test('P4 · icon and cover accept independent links, file replacements and removal', async ({ browser }) => {
  const game = await demo()
  const page = await open(browser, admin)
  const hub = await open(browser, player, 'en-US', 'dark')
  const images = game.base.replace('http:', 'https:') + '/art/'
  const icon = images + 'icon.png?size=64&v=2'
  const cover = images + 'cover.png'
  const dialog = page.locator('.game-dialog')
  const iconInput = dialog.getByLabel('图标 URL')
  const coverInput = dialog.getByLabel('封面 URL')
  const button = (scope, name) => scope.getByRole('button', { name, exact: true })
  const save = () => button(dialog, '保存更改').click()
  try {
    const png = await page.screenshot({ clip: { x: 0, y: 0, width: 64, height: 64 } })
    for (const p of [page, hub]) {
      await p.route(images + '**', (route) => {
        expect(route.request().headers().referer).toBeUndefined()
        return route.request().url().endsWith('broken')
          ? route.fulfill({ status: 404 })
          : route.fulfill({ contentType: 'image/png', body: png })
      })
    }
    await page.goto('/admin/games')
    await button(page, '接入游戏').click()
    await dialog.getByLabel('中文名称', { exact: true }).fill('图片测试')
    await dialog.getByLabel('英文名称', { exact: true }).fill('Image test')
    await dialog.getByLabel('Slug', { exact: true }).fill(game.slug)
    await iconInput.fill('javascript:alert(1)')
    await save()
    await expect(dialog.locator('.media-icon [role=alert]')).toBeVisible()
    await iconInput.fill(icon)
    await coverInput.fill(images + 'broken')
    await expect(dialog.locator('.media-cover [role=status]')).toBeVisible()
    await coverInput.fill(cover)
    await expect(dialog.locator('.preview img')).toHaveCount(2)
    await dialog.getByRole('tab', { name: '接入与安全' }).click()
    await dialog.getByLabel(/launchUrl/).fill(game.base + '/game')
    await dialog.getByLabel(/providerKey/).fill(game.key)
    const created = page.waitForResponse(
      (r) => r.url().endsWith(adminPath) && r.request().method() === 'POST',
    )
    await save()
    const result = await (await created).json()
    await game.start(result)
    expect(result.game).toMatchObject({ iconUrl: icon, coverUrl: cover })
    await button(dialog, '完成').click()
    const path = adminPath + '/' + result.game.id
    await secure(admin, 'post', path + '/verify', { confirmed: true })
    await secure(admin, 'patch', path + '/status', { confirmed: true, status: 'ACTIVE' })
    await hub.goto('/games')
    const card = hub.locator('.game-card[href="/games/' + game.slug + '"]')
    await expect(card.locator('.ly-app-icon img')).toHaveAttribute('src', icon)
    await expect(card.locator('.game-cover img')).toHaveAttribute('src', cover)
    await card.click()
    await expect(hub.locator('.detail .game-cover img')).toHaveAttribute('src', cover)
    await hub.route(cover, (route) => route.fulfill({ status: 404 }))
    await hub.reload()
    await expect(hub.locator('.detail .game-cover svg')).toBeVisible()
    await hub.unroute(cover)

    await page.reload()
    const row = page.locator('.game-table tr').filter({ hasText: game.slug })
    await button(row, '编辑配置').click()
    await expect(iconInput).toHaveValue(icon)
    await expect(coverInput).toHaveValue(cover)
    await page.setViewportSize({ width: 390, height: 844 })
    await expect(dialog.locator('.media-cover')).toBeVisible()
    expect(await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true)
    await dialog.locator('.media-icon input[type=file]').setInputFiles({
      name: 'icon.png',
      mimeType: 'image/png',
      buffer: png,
    })
    await expect(iconInput).toHaveValue('')
    await expect(dialog.locator('.media-icon img')).toHaveAttribute('src', /^blob:/)
    await save()
    await expect(dialog).toHaveCount(0)
    await expect(row.locator('img')).toHaveAttribute('src', /\/media\/icon\?v=/)
    await button(row, '编辑配置').click()
    await expect(iconInput).toHaveValue('')
    await expect(coverInput).toHaveValue(cover)
    await iconInput.fill(icon)
    await button(dialog.locator('.media-cover'), '移除').click()
    await save()
    await expect(dialog).toHaveCount(0)
    await expect(row.locator('img')).toHaveAttribute('src', icon)
    await hub.reload()
    await expect(hub.locator('.detail .game-cover svg')).toBeVisible()
  } finally {
    await page.context().close()
    await hub.context().close()
    await game.stop()
  }
})

test('P4 · game confirmations name the action and reserve the permanent warning for deletion', async ({
  browser,
}) => {
  const game = await demo()
  try {
    const result = await secure(admin, 'post', adminPath, {
      confirmed: true,
      slug: game.slug,
      nameZh: '青瓷星轨',
      nameEn: 'Jade Orbit',
      launchUrl: game.base + '/game',
      providerKey: game.key,
    })
    await game.start(result)
    for (const [locale, ui, name] of [
      ['zh-CN', zhCN.admin.gamesUi, result.game.nameZh],
      ['en-US', enUS.admin.gamesUi, result.game.nameEn],
    ]) {
      const page = await open(browser, admin, locale)
      try {
        await page.goto('/admin/games')
        const row = page.locator('.game-table tr').filter({ hasText: game.slug })
        const button = (scope, action) => scope.getByRole('button', { name: action, exact: true })
        for (const key of ['ACTIVE', 'DISABLED', 'MAINTENANCE', 'DRAFT', 'delete', 'rotate']) {
          if (key === 'rotate') await button(row, ui.credentials).click()
          const action = ui[key]
          await button(key === 'rotate' ? page.locator('.game-dialog') : row, action).click()
          const dialog = page.getByRole('dialog', { name: action, exact: true })
          await expect(dialog.locator('.el-message-box__title')).toHaveText(action)
          await expect(dialog.locator('.ly-confirm-ok')).toHaveText(action)
          const message = dialog.locator('.el-message-box__message')
          if (key === 'rotate') await expect(message).toHaveText(ui.rotateHint)
          else {
            await expect(message).toContainText(name)
            await expect(message).toContainText(action)
          }
          if (key === 'delete')
            await expect(message).toContainText(/永久清除绑定和游玩记录|permanently removes .*play history/)
          else await expect(message).not.toContainText(/删除|永久|delet|permanent/i)
          await dialog.locator('.ly-confirm-cancel').click()
          await expect(dialog).toBeHidden()
        }
      } finally {
        await page.context().close()
      }
    }
  } finally {
    await game.stop()
  }
})

test('P4 · onboard a signed provider, export instructions, launch, drag and exit', async ({ browser }) => {
  test.setTimeout(90000)
  const game = await demo()
  const page = await open(browser, admin)
  const hub = await open(browser, player)
  const button = (scope, name) => scope.getByRole('button', { name, exact: true })
  try {
    await page.goto('/admin/games')
    await button(page, '接入游戏').click()
    const dialog = page.locator('.game-dialog')
    await dialog.getByLabel('中文名称', { exact: true }).fill('青瓷星轨')
    await dialog.getByLabel('英文名称', { exact: true }).fill('Jade Orbit')
    await dialog.getByLabel('Slug', { exact: true }).fill(game.slug)
    await dialog.getByRole('tab', { name: '接入与安全' }).click()
    await dialog.getByLabel(/launchUrl/).fill(game.base + '/game')
    await dialog.getByLabel(/authEndpointUrl/).fill(game.base + '/api/linyan/handshake')
    await dialog.getByLabel(/providerKey/).fill(game.key)
    const created = page.waitForResponse(
      (r) => r.url().endsWith(adminPath) && r.request().method() === 'POST',
    )
    await button(dialog, '保存更改').click()
    const response = await created
    expect(response.status()).toBe(201)
    const result = await response.json()
    await game.start(result)
    const { id, platformGameId } = result.game
    await expect(dialog.locator('.is-secret code')).toHaveText(result.platformSecret)
    await dialog.getByRole('link', { name: /打开该游戏接入文档/ }).click()
    await expect(page).toHaveURL(origin + '/admin/games/docs?game=' + id)
    await expect(page.locator('.ly-nav-link.is-active')).toHaveText('游戏管理')
    const guide = page.locator('.docs')
    await expect(guide).toContainText(platformGameId)
    await expect(guide).toContainText(game.base + '/game')
    await expect(guide).not.toContainText(result.platformSecret)
    await expect(guide).not.toContainText(game.key)
    await guide.locator('.ly-copy-field').filter({ hasText: 'provider/verify' }).getByRole('button').click()
    await expect
      .poll(() => page.evaluate(() => navigator.clipboard.readText()))
      .toBe(origin + '/api/v1/games/provider/verify')
    for (const [lang, token] of [
      ['Java', 'MessageDigest.isEqual'],
      ['Python', 'hmac.compare_digest'],
      ['Go', 'hmac.Equal'],
      ['Node.js', 'timingSafeEqual'],
    ]) {
      await page.getByRole('tab', { name: lang, exact: true }).click()
      await expect(guide).toContainText(token)
    }
    await page.getByRole('tab', { name: /Mode B/ }).click()
    await expect(guide).toContainText('ly_ticket=gt_')
    await page.getByRole('tab', { name: /Mode A/ }).click()
    await expect(guide).toContainText('PLAYER_LAUNCH')
    await button(page, '复制给游戏方（Markdown）').click()
    await expect.poll(() => page.evaluate(() => navigator.clipboard.readText())).toContain('HANDSHAKE')
    const markdown = await page.evaluate(() => navigator.clipboard.readText())
    for (const text of [
      platformGameId,
      '<YOUR_PROVIDER_KEY>',
      '<YOUR_PLATFORM_SECRET>',
      'players/ack',
      'frame-ancestors',
      'hmac.Equal',
      'GAME_TICKET_INVALID',
    ])
      expect(markdown).toContain(text)
    expect(markdown).not.toContain(game.key)
    expect(markdown).not.toContain(result.platformSecret)
    const download = page.waitForEvent('download')
    await button(page, '下载 .md 接入包').click()
    // Windows exposes clipboard text with CRLF line endings.
    expect(await fs.readFile(await (await download).path(), 'utf8')).toBe(markdown.replaceAll('\r\n', '\n'))
    await page.goto('/admin/games')
    const row = page.locator('.game-table tr').filter({ hasText: game.slug })
    await button(row, '检测接入').click()
    await expect(dialog).toContainText('ALLOWED')
    await expect(dialog).toContainText('READY')
    await dialog.locator('.el-dialog__headerbtn').click()
    await expect(dialog).toHaveCount(0)
    await button(row, '上架').click()
    await page.locator('.ly-confirm-ok').click()
    await expect(row).toContainText('已上架')

    await hub.goto('/games')
    const card = hub.locator('.game-card').filter({ hasText: '青瓷星轨' }).first()
    await hub.locator('.game-card[href="/games/' + game.slug + '"]').click()
    await expect(hub.locator('h1')).toHaveText('青瓷星轨')
    await expect(hub.locator('main')).toContainText('无需在游戏内再次注册')
    await hub.getByRole('link', { name: '开始游戏' }).click()
    await expect(hub).toHaveURL(origin + '/play/' + game.slug)
    const frame = hub.frameLocator('.ly-game-frame')
    await expect(frame.locator('strong')).toHaveText(nickname)
    await expect(frame.locator('header small')).toHaveText('自动注册成功')
    await expect(frame.locator('form,input')).toHaveCount(0)
    await expect(hub.locator('header,aside,footer,.ly-workspace-layout,.ly-announcement-bar')).toHaveCount(0)
    await expect(hub.locator('button')).toHaveCount(1)
    await expect(hub.locator('.ly-game-frame')).not.toHaveAttribute('sandbox', /allow-top-navigation/)
    const bubble = hub.locator('.ly-game-exit-bubble')
    const box = await bubble.boundingBox()
    await hub.mouse.move(box.x + 18, box.y + 18)
    await hub.mouse.down()
    await hub.mouse.move(60, 410, { steps: 12 })
    await hub.mouse.up()
    await expect.poll(async () => (await bubble.boundingBox()).x).toBeLessThan(22)
    await expect(hub.locator('.ly-confirm-ok')).toHaveCount(0)
    await bubble.click()
    const ended = hub.waitForResponse((r) => r.url().endsWith('/end'))
    await hub.locator('.ly-confirm-ok').click()
    const end = await ended
    expect(end.status()).toBe(204)
    expect(end.request().headers()['x-csrf-token']).toBeTruthy()
    await expect(hub).toHaveURL(origin + '/games')
    await expect(card).toContainText('已游玩 1 次')
    await hub.goto('/play/' + game.slug)
    await expect(frame.locator('header small')).toHaveText('欢迎回来')
    await expect.poll(async () => (await bubble.boundingBox()).x).toBeLessThan(22)
    await bubble.press('Enter')
    await hub.locator('.ly-confirm-ok').click()
    await expect(hub).toHaveURL(origin + '/games')
  } finally {
    await page.context().close()
    await hub.context().close()
    await game.stop()
  }
})

test('P4 · ticket game and all five routes fit 3 sizes × 2 languages × 2 themes', async ({ browser }) => {
  test.setTimeout(150000)
  const game = await demo()
  try {
    const result = await secure(admin, 'post', adminPath, {
      confirmed: true,
      slug: game.slug,
      nameZh: '票据星轨',
      nameEn: 'Ticket Orbit',
      launchUrl: game.base + '/game',
      providerKey: game.key,
      ticketParam: 'custom_ticket',
      featured: true,
      confirmExit: false,
    })
    await game.start(result)
    const id = result.game.id
    await secure(admin, 'post', adminPath + '/' + id + '/verify', { confirmed: true })
    await secure(admin, 'patch', adminPath + '/' + id + '/status', { confirmed: true, status: 'ACTIVE' })
    for (const language of ['zh-CN', 'en-US'])
      for (const theme of ['light', 'dark']) {
        const page = await open(browser, admin, language, theme)
        const errors = []
        page.on('pageerror', (e) => errors.push(e.message))
        page.on('console', (msg) => {
          if (msg.text().includes('[intlify]')) errors.push(msg.text())
        })
        try {
          for (const [path, selector] of [
            ['/admin/games', '.game-table'],
            ['/admin/games/docs?game=' + id, '.snippet'],
            ['/games', '.game-card'],
            ['/games/' + game.slug, '.detail .game-cover'],
            ['/play/' + game.slug, '.ly-game-frame.ready'],
          ]) {
            await page.goto(path)
            await expect(page.locator(selector).first()).toBeVisible()
            await expect(page.locator('h1')).toHaveCount(1)
            await expect(page.locator('html')).toHaveAttribute('lang', language)
            expect(await page.locator('html').evaluate((el) => el.classList.contains('dark'))).toBe(
              theme === 'dark',
            )
            if (path.startsWith('/play/'))
              await expect(page.frameLocator('iframe').locator('canvas')).toBeVisible()
            for (const [width, height] of sizes) {
              await page.setViewportSize({ width, height })
              await page.evaluate(
                () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))),
              )
              const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)
              expect(overflow, path + ' ' + language + ' ' + theme + ' ' + width).toBeLessThanOrEqual(0)
              if (width === 1280 && path === '/admin/games')
                expect(
                  await page.locator('.ly-table-scroll').evaluate((el) => el.scrollWidth - el.clientWidth),
                ).toBe(0)
              if (path.startsWith('/play/')) {
                await expect(page.locator('button')).toHaveCount(1)
                const bounds = await page.locator('iframe').boundingBox()
                expect(bounds.width).toBe(width)
                expect(bounds.height).toBe(height)
              }
            }
          }
          await page.locator('.ly-game-exit-bubble').click()
          await expect(page).toHaveURL(origin + '/games')
          expect(errors).toEqual([])
        } finally {
          await page.context().close()
        }
      }
  } finally {
    await game.stop()
  }
})
