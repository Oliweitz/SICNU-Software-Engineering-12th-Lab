import { defineConfig, devices } from '@playwright/test'

/**
 * Playwright E2E 配置（见 docs/功能测试报告.md 第五章）
 *
 * 运行前提：后端 8080 已启动（dev profile，用于回显图形验证码明文），
 * 前端由 webServer 自动拉起 5173（已运行则复用）。
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [['list'], ['html', { outputFolder: 'playwright-report', open: 'never' }]],
  use: {
    baseURL: 'http://localhost:5173',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: {
    command: 'npm run dev',
    url: 'http://localhost:5173',
    reuseExistingServer: true,
    timeout: 120_000,
  },
})
