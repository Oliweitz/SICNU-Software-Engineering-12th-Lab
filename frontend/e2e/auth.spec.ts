import { expect, test } from '@playwright/test'
import { ACCOUNTS, loginAs, passwordPane, readCaptcha } from './helpers'

/** 登录与工作台（TC-UI01 ~ TC-UI04，见 docs/功能测试报告.md 第五章） */
test.describe('登录与工作台', () => {
  test('TC-UI01 登录页渲染：账号密码表单、图形验证码、统一认证入口', async ({ page }) => {
    await page.goto('/login')
    const pane = passwordPane(page)

    await expect(page).toHaveTitle(/登录/)
    await expect(page.getByRole('heading', { name: '欢迎回来' })).toBeVisible()
    await expect(pane.getByPlaceholder('请输入学号或工号')).toBeVisible()
    await expect(pane.getByPlaceholder('请输入密码')).toBeVisible()
    await expect(pane.getByPlaceholder('图形验证码')).toBeVisible()
    await expect(pane.locator('.captcha-image img')).toBeVisible()
    await expect(page.getByRole('button', { name: '使用学校统一身份认证登录' })).toBeVisible()
    await expect(page.getByRole('link', { name: '立即注册' })).toBeVisible()
  })

  test('TC-UI02 密码错误：提示"用户名或密码错误"并自动换一张验证码', async ({ page }) => {
    await page.goto('/login')
    const pane = passwordPane(page)
    await pane.getByPlaceholder('请输入学号或工号').fill(ACCOUNTS.student.username)
    await pane.getByPlaceholder('请输入密码').fill('wrong-password')
    await pane.getByPlaceholder('图形验证码').fill(await readCaptcha(page))
    const imageBefore = await pane.locator('.captcha-image img').getAttribute('src')

    await pane.getByRole('button', { name: /登\s*录/ }).click()

    await expect(page.locator('.el-message')).toContainText('用户名或密码错误')
    await expect(pane.locator('.captcha-image img')).not.toHaveAttribute('src', imageBefore!)
    await expect(page).toHaveURL(/\/login/)
  })

  test('TC-UI03 学生登录成功：跳转工作台并展示称呼与功能入口', async ({ page }) => {
    await loginAs(page, ACCOUNTS.student)

    await expect(page.locator('h1')).toContainText('，')
    await expect(page.locator('.user-name')).not.toBeEmpty()
    await expect(page.getByRole('heading', { name: '功能入口' })).toBeVisible()
    const token = await page.evaluate(() => localStorage.getItem('auth_token'))
    expect(token).toBeTruthy()
  })

  test('TC-UI04 已登录访问登录页：路由守卫重定向到工作台', async ({ page }) => {
    await loginAs(page, ACCOUNTS.student)

    await page.goto('/login')

    await page.waitForURL((url) => url.pathname === '/')
    await expect(page.getByRole('heading', { name: '功能入口' })).toBeVisible()
  })
})
