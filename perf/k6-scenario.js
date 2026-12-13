import http from 'k6/http'
import { check, sleep } from 'k6'
import { Rate, Trend } from 'k6/metrics'

/**
 * 登录 + 试讲列表 压测场景（见 docs/功能测试报告.md 第六章）
 *
 * 单次迭代 = 取图形验证码 → 账号密码登录 → 带令牌查试讲列表，
 * 还原真实用户打开系统时的首屏链路（含验证码签发与 JWT 校验）。
 *
 * 运行：k6 run perf/k6-scenario.js
 * 覆盖目标：k6 run -e BASE_URL=http://localhost:8080 -e VUS=20 -e DURATION=30s perf/k6-scenario.js
 */
// 注意：不要用 USERNAME / PASSWORD 作为变量名——Windows 自带同名环境变量会被 k6 读进 __ENV
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080'
const USERNAME = __ENV.K6_USERNAME || 'student'
const PASSWORD = __ENV.K6_PASSWORD || 'student123'
const VUS = Number(__ENV.VUS || 20)
const DURATION = __ENV.DURATION || '30s'

const loginDuration = new Trend('login_duration', true)
const listDuration = new Trend('list_duration', true)
const iterationFailed = new Rate('biz_iteration_failed')

export const options = {
  scenarios: {
    login_and_list: {
      executor: 'constant-vus',
      vus: VUS,
      duration: DURATION,
    },
  },
  thresholds: {
    // 内网单机环境下的验收线：登录 P95 < 800ms、列表 P95 < 500ms、业务失败率 < 1%
    login_duration: ['p(95)<800'],
    list_duration: ['p(95)<500'],
    biz_iteration_failed: ['rate<0.01'],
    http_req_failed: ['rate<0.05'],
  },
}

export default function () {
  const captcha = http.get(`${BASE_URL}/api/v1/auth/captcha`, { tags: { name: 'captcha' } })
  const captchaOk = check(captcha, {
    'captcha 200': (r) => r.status === 200,
    'captcha 有 id': (r) => Boolean(r.json('data.captchaId')),
  })
  if (!captchaOk) {
    iterationFailed.add(1)
    sleep(1)
    return
  }

  const payload = JSON.stringify({
    username: USERNAME,
    password: PASSWORD,
    captchaId: captcha.json('data.captchaId'),
    captchaCode: captcha.json('data.debugCode'),
  })
  const login = http.post(`${BASE_URL}/api/v1/auth/login`, payload, {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'login' },
  })
  loginDuration.add(login.timings.duration)
  const loginOk = check(login, {
    'login 200': (r) => r.status === 200,
    'login 返回令牌': (r) => Boolean(r.json('data.token')),
  })
  if (!loginOk) {
    iterationFailed.add(1)
    sleep(1)
    return
  }

  const token = login.json('data.token')
  const list = http.get(`${BASE_URL}/api/v1/trials?pageNum=1&pageSize=10`, {
    headers: { Authorization: `Bearer ${token}` },
    tags: { name: 'trial_list' },
  })
  listDuration.add(list.timings.duration)
  const listOk = check(list, {
    'list 200': (r) => r.status === 200,
    'list 业务码 0': (r) => r.json('code') === 0,
    'list 分页结构完整': (r) => r.json('data.records') !== undefined,
  })
  iterationFailed.add(!(loginOk && listOk) ? 1 : 0)

  sleep(0.5)
}
