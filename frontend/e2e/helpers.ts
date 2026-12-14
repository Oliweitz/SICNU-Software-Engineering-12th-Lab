import type { Locator, Page } from '@playwright/test'

/** 演示账号（dev profile 的 auth.seed 创建） */
export const ACCOUNTS = {
  student: { username: 'student', password: 'student123' },
  teacher: { username: 'teacher', password: 'teacher123' },
  admin: { username: 'admin', password: 'admin123' },
} as const

/**
 * 账号密码登录页签。
 * 登录页同时渲染「账号密码」与「验证码登录」两个页签（Element Plus 默认非懒加载），
 * 两者都有图形验证码输入框，因此所有定位都必须先收敛到当前页签，避免选择器歧义。
 */
export function passwordPane(page: Page): Locator {
  return page.getByRole('tabpanel', { name: '账号密码' })
}

/**
 * 读取图形验证码明文：dev profile 下 CaptchaField 会渲染 `.dev-hint`。
 * 之所以从 DOM 取而不是调接口，是为了让 E2E 走与真实用户一致的页面交互路径。
 */
export async function readCaptcha(page: Page): Promise<string> {
  const hint = passwordPane(page).locator('.dev-hint b').first()
  await hint.waitFor({ state: 'visible' })
  const code = (await hint.textContent())?.trim()
  if (!code) {
    throw new Error(
      '未取到验证码明文：请确认后端以 dev profile 启动（auth.captcha.expose-in-response=true）',
    )
  }
  return code
}

/** 在登录页完成账号密码登录，并等待跳转到工作台 */
export async function loginAs(page: Page, account: { username: string; password: string }) {
  await page.goto('/login')
  const pane = passwordPane(page)
  await pane.getByPlaceholder('请输入学号或工号').fill(account.username)
  await pane.getByPlaceholder('请输入密码').fill(account.password)
  await pane.getByPlaceholder('图形验证码').fill(await readCaptcha(page))
  await pane.getByRole('button', { name: /登\s*录/ }).click()
  await page.waitForURL((url) => url.pathname === '/', { timeout: 15_000 })
}
