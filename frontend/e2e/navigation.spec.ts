import { expect, test } from '@playwright/test'
import { ACCOUNTS, loginAs } from './helpers'

/** 路由守卫与权限可见性（TC-UI05 ~ TC-UI08，见 docs/功能测试报告.md 第五章） */
test.describe('路由守卫与权限', () => {
  test('TC-UI05 未登录访问试讲记录：跳转登录页并携带 redirect', async ({ page }) => {
    await page.goto('/trials')

    await page.waitForURL(/\/login\?.*redirect=/)
    expect(new URL(page.url()).searchParams.get('redirect')).toBe('/trials')
  })

  test('TC-UI06 学生查看试讲记录：页面正常渲染且为空态', async ({ page }) => {
    await loginAs(page, ACCOUNTS.student)

    await page.goto('/trials')

    await expect(page.getByRole('heading', { name: '试讲与评测记录' })).toBeVisible()
    await expect(page.getByText('暂无试讲记录')).toBeVisible()
  })

  test('TC-UI07 学生访问系统日志：无 log:read 被权限守卫挡回工作台', async ({ page }) => {
    await loginAs(page, ACCOUNTS.student)

    await page.goto('/admin/logs')

    await page.waitForURL((url) => url.pathname === '/')
    await expect(page.getByRole('heading', { name: '系统日志中心' })).toHaveCount(0)
  })

  test('TC-UI08 管理员访问系统日志：正常进入日志中心', async ({ page }) => {
    await loginAs(page, ACCOUNTS.admin)

    await page.goto('/admin/logs')

    await expect(page.getByRole('heading', { name: '系统日志中心' })).toBeVisible()
    await expect(page.getByText('无权限访问')).toHaveCount(0)
  })
})
