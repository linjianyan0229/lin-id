import { test, expect } from '@playwright/test'
import fs from 'node:fs/promises'

async function secure(request, method, path, options = {}) {
  const csrf = await (await request.get('/api/v1/auth/csrf')).json()
  return request[method]('/api/v1' + path, { ...options, headers: { [csrf.headerName]: csrf.token } })
}
async function login(page) {
  const form = JSON.parse(
    await fs.readFile((process.env.LOCAL_STATE_DIR || '.local/e2e') + '/dev-admin.json', 'utf8'),
  )
  expect((await secure(page.request, 'post', '/auth/login', { form })).status()).toBe(200)
}
async function confirmDialog(page, action) {
  const dialog = page.getByRole('dialog', { name: action, exact: true })
  await expect(dialog.locator('.el-message-box__title')).toHaveText(action)
  await dialog.getByRole('button', { name: action, exact: true }).click()
}
async function fits(page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
}
test.use({ locale: 'en-US' })
test('avatar preview crops a real PNG, syncs across account views and restores SVG', async ({ page }) => {
  const form = { email: 'avatar-' + Date.now() + '@example.test', password: 'avatar-test-password' }
  expect(
    (
      await secure(page.request, 'post', '/auth/register', {
        data: { ...form, nickname: 'Avatar test', locale: 'en-US' },
      })
    ).status(),
  ).toBe(201)
  expect((await secure(page.request, 'post', '/auth/login', { form })).status()).toBe(200)
  await page.goto('/account/profile')
  const photo = page.locator('.ly-profile-preview img'),
    sidebar = page.locator('.ly-sidebar-user img')
  await expect(photo).toBeVisible()
  const original = await photo.getAttribute('src')
  const base64 = await page.evaluate(() => {
    const canvas = document.createElement('canvas')
    canvas.width = 800
    canvas.height = 600
    const ctx = canvas.getContext('2d')
    ctx.fillStyle = 'teal'
    ctx.fillRect(100, 0, 600, 600)
    return canvas.toDataURL().split(',')[1]
  })
  await page
    .locator('input[type=file]')
    .setInputFiles({ name: 'avatar.png', mimeType: 'image/png', buffer: Buffer.from(base64, 'base64') })
  await expect(photo).toHaveAttribute('src', /^blob:/)
  await expect(photo).toHaveCSS('object-fit', 'cover')
  await expect(sidebar).toHaveAttribute('src', original)
  await page.getByRole('button', { name: 'Confirm upload' }).click()
  await expect(photo).toHaveAttribute('src', /\?v=\d+$/)
  const updated = await photo.getAttribute('src')
  await expect(sidebar).toHaveAttribute('src', updated)
  await expect.poll(() => photo.evaluate((img) => [img.naturalWidth, img.naturalHeight])).toEqual([512, 512])
  await page.goto('/account')
  await expect(page.locator('.ly-account-identity img')).toHaveAttribute('src', updated)
  await page.goto('/account/profile')
  await page.getByRole('button', { name: 'Restore default avatar' }).click()
  await confirmDialog(page, 'Restore default avatar')
  await expect(sidebar).toHaveAttribute('src', original)
  await expect(photo).toHaveAttribute('src', original)
  expect((await page.request.get(original)).headers()['content-type']).toContain('image/svg+xml')
})
for (const locale of ['zh-CN', 'en-US'])
  for (const theme of ['light', 'dark']) {
    test('public status history · ' + locale + ' · ' + theme, async ({ page }) => {
      await page.addInitScript(
        ({ locale, theme }) => {
          localStorage.setItem('linyan-locale', locale)
          localStorage.setItem('linyan-theme', theme)
        },
        { locale, theme },
      )
      await page.goto('/status')
      await expect(page.locator('h1')).toHaveText(locale === 'zh-CN' ? '服务状态' : 'Service status')
      await expect(page.locator('html')).toHaveClass(theme === 'dark' ? /dark/ : /^(?!.*dark)/)
      await expect(page.locator('.component-row')).toHaveCount(5)
      await expect(page.locator('.latency-chart svg circle').first()).toBeAttached()
      await expect(page.locator('.controls .primary-button')).toHaveCount(0)
      for (const width of [1280, 390]) {
        await page.setViewportSize({ width, height: 900 })
        for (const [i, n] of [
          [1, 28],
          [0, 48],
        ]) {
          await page.locator('.ranges button').nth(i).click()
          const bars = page.locator('.uptime-bars').first().getByRole('button')
          await expect(bars).toHaveCount(n)
          await bars.first().focus()
          await page.keyboard.press('ArrowRight')
          await expect(bars.nth(1)).toBeFocused()
          await expect(page.getByRole('tooltip')).toBeVisible()
          await fits(page)
          expect(await page.locator('.ly-status').evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(
            true,
          )
        }
      }
    })
  }
test('publish, dismiss, edit, disable and delete announcements across layouts', async ({ page }) => {
  await login(page)
  const title = 'Notice ' + Date.now(),
    content = 'Maintenance <b>plain text</b>'
  const admin = '/admin/announcements'
  await page.goto(admin)
  await page.getByRole('button', { name: 'Publish announcement' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.locator('#notice-title').fill(title)
  await dialog.locator('#notice-body').fill(content)
  await dialog.locator('.ly-confirm-strip .el-checkbox').click()
  const created = page.waitForResponse(
    (r) => r.url().endsWith('/api/v1' + admin) && r.request().method() === 'POST',
  )
  await dialog.getByRole('button', { name: 'Save changes' }).click()
  const response = await created
  expect(response.status()).toBe(201)
  const { id } = await response.json()
  let deleted = false
  try {
    const row = page.locator('.el-table__body tr').filter({ hasText: title })
    await expect(row).toBeVisible()
    for (const width of [390, 1280]) {
      await page.setViewportSize({ width, height: 900 })
      await fits(page)
      if (width === 1280)
        await expect
          .poll(() => page.locator('.ly-table-scroll').evaluate((el) => el.scrollWidth - el.clientWidth))
          .toBe(0)
    }
    const notice = page.locator('.ly-announcement').filter({ hasText: title })
    await page.goto('/account')
    await expect(notice).toBeVisible()
    await notice.getByText('Details').click()
    await expect(dialog).toContainText(content)
    await page.keyboard.press('Escape')
    await page.goto('/status')
    await expect(notice).toContainText(content)
    await notice.getByRole('button', { name: /Dismiss/ }).click()
    await page.goto('/account')
    await expect(page.locator('.ly-account-identity')).toBeVisible()
    await expect(notice).toHaveCount(0)
    const announcements = page.getByRole('button', { name: 'Announcements', exact: true })
    const inbox = page.getByRole('dialog', { name: 'Announcements', exact: true })
    await announcements.focus()
    await page.keyboard.press('Tab')
    await expect(page.getByRole('button', { name: 'Language', exact: true })).toBeFocused()
    await announcements.press('Enter')
    await expect(inbox).toContainText(content)
    await expect(inbox.getByRole('button', { name: /Dismiss/ })).toHaveCount(0)
    await page.keyboard.press('Escape')
    await expect(inbox).toBeHidden()
    await expect(announcements).toBeFocused()
    await expect(notice).toHaveCount(0)
    await page.goto(admin)
    await row.getByText('Edit', { exact: true }).click()
    await dialog.locator('#notice-body').fill(content + ' updated')
    await dialog.locator('.ly-confirm-strip .el-checkbox').click()
    await dialog.getByRole('button', { name: 'Save changes' }).click()
    await expect(dialog).toBeHidden()
    await page.goto('/status')
    await expect(notice).toContainText('updated')
    await page.goto(admin)
    await row.getByText('Disable', { exact: true }).click()
    await confirmDialog(page, 'Disable')
    await expect(row).toContainText('Offline')
    const fetched = page.waitForResponse((r) => r.url().includes('/api/v1/announcements?placement=STATUS'))
    await page.goto('/status')
    await fetched
    await expect(notice).toHaveCount(0)
    await page.goto('/account/profile')
    await announcements.click()
    await expect(inbox).toBeVisible()
    await expect(inbox.getByRole('status').filter({ hasText: 'Loading' })).toHaveCount(0)
    await expect(inbox).not.toContainText(title)
    await page.goto(admin)
    await row.getByText('Delete', { exact: true }).click()
    await confirmDialog(page, 'Delete')
    await expect(row).toHaveCount(0)
    deleted = true
  } finally {
    if (!deleted) await secure(page.request, 'delete', admin + '/' + id + '?confirmed=true')
  }
})
