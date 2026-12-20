#!/usr/bin/env node
// 评测服务扩容基准（微服务拆分阶段 4 验收：经网关调用独立评测服务，对比 1 实例 vs 2 实例的 P95 / 吞吐）
//
// 用法（仓库根目录）：
//   node perf/evaluation-scale-bench.mjs --label=1-instance --requests=800 --concurrency=32
//   # 启动第二个评测服务实例（EVALUATION_SERVICE_PORT=8082，NACOS_ENABLED=true）后：
//   node perf/evaluation-scale-bench.mjs --label=2-instances --requests=800 --concurrency=32
//
// 参数：--base 网关地址（默认 http://127.0.0.1:8089）；--token 评测服务间令牌（默认 ai-trial-eval-token）

const arg = (name, fallback) => {
  const hit = process.argv.find((item) => item.startsWith(`--${name}=`))
  return hit ? hit.slice(name.length + 3) : fallback
}

const REQUESTS = Number(arg('requests', '800'))
const CONCURRENCY = Number(arg('concurrency', '32'))
const BASE = arg('base', 'http://127.0.0.1:8089').replace(/\/$/, '')
const TOKEN = arg('token', 'ai-trial-eval-token')
const LABEL = arg('label', 'run')
const SCRIPT_REPEAT = Math.max(1, Number(arg('script-repeat', '1')))
const WARMUP = 20

const BASE_SCRIPT =
  '[导入]同学们好，今天我们来学习分数的初步认识。[新授]认识分子分母，理解分数的意义。[练习]完成课本练习。[小结]总结本课。[作业]课后练习。'
const scriptText = Array.from({ length: SCRIPT_REPEAT }, () => BASE_SCRIPT).join('\n')

const payload = JSON.stringify({
  taskId: 1,
  scriptText,
  knowledgePoints: ['分数的意义'],
  stageTimes: { 导入: 60, 新授: 120, 练习: 60, 小结: 30, 作业: 30 },
  durationSeconds: 300,
  selfAssessment: { posture: 4, volume: 4 },
})

async function once() {
  const start = performance.now()
  const response = await fetch(`${BASE}/api/v1/evaluations`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Evaluation-Token': TOKEN },
    body: payload,
  })
  const text = await response.text()
  if (response.status !== 200) {
    throw new Error(`HTTP ${response.status}: ${text.slice(0, 120)}`)
  }
  return performance.now() - start
}

for (let i = 0; i < WARMUP; i++) {
  await once()
}

const latencies = new Array(REQUESTS)
let next = 0
const startedAt = performance.now()
await Promise.all(
  Array.from({ length: CONCURRENCY }, async () => {
    for (;;) {
      const index = next++
      if (index >= REQUESTS) return
      latencies[index] = await once()
    }
  }),
)
const elapsedSeconds = (performance.now() - startedAt) / 1000
latencies.sort((a, b) => a - b)
const percentile = (p) => latencies[Math.min(latencies.length - 1, Math.floor(p * latencies.length))]
const avg = latencies.reduce((sum, value) => sum + value, 0) / latencies.length

console.log(
  JSON.stringify(
    {
      label: LABEL,
      base: BASE,
      requests: REQUESTS,
      concurrency: CONCURRENCY,
      elapsedSeconds: Number(elapsedSeconds.toFixed(2)),
      throughputRps: Number((REQUESTS / elapsedSeconds).toFixed(1)),
      avgMs: Number(avg.toFixed(2)),
      p50Ms: Number(percentile(0.5).toFixed(2)),
      p95Ms: Number(percentile(0.95).toFixed(2)),
      p99Ms: Number(percentile(0.99).toFixed(2)),
    },
    null,
    2,
  ),
)
