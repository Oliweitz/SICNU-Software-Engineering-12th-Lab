<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import {
  getRealtimeStats,
  simulateDistract,
  type RealtimeAlert,
  type RealtimeSessionStat,
  type RealtimeStats,
} from '../api/demo'

const POLL_INTERVAL_MS = 2000

const stats = ref<RealtimeStats>({ sessions: [], alerts: [], updatedAt: null })
const loading = ref(false)
const available = ref(true)
const simulating = ref<number | null>(null)
let timer: number | null = null
let inFlight = false

async function load() {
  if (inFlight) return
  inFlight = true
  loading.value = true
  try {
    stats.value = await getRealtimeStats()
    available.value = true
  } catch {
    // 后端未启用 demo-kafka profile 或暂时不可达：不弹全局错误，页面展示提示
    available.value = false
  } finally {
    inFlight = false
    loading.value = false
  }
}

async function simulate(sessionId: number) {
  simulating.value = sessionId
  try {
    await simulateDistract(sessionId, 1, 3)
    ElMessage.success('已向 Kafka 注入 3 条走神事件，等待 Flink 告警')
  } catch {
    // 错误提示由 http 拦截器统一处理
  } finally {
    simulating.value = null
  }
}

function focusPercent(stat: RealtimeSessionStat): number {
  return Math.max(0, Math.min(100, Number(stat.focusRate ?? 0)))
}

function alertTypeLabel(alert: RealtimeAlert): string {
  if (alert.type === 'CONSECUTIVE_DISTRACT') return '连续走神'
  return alert.type
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => {
    void load()
  }, POLL_INTERVAL_MS)
})

onBeforeUnmount(() => {
  if (timer !== null) {
    window.clearInterval(timer)
    timer = null
  }
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="Kafka + Flink · 实时学情演示" />

    <main class="page-main">
      <PageHeader
        eyebrow="流式计算演示"
        title="实时学情演示"
        description="虚拟课堂行为事件经 Kafka（classroom-behavior）采集，由 Flink 按 10 秒事件时间窗口聚合出专注率/互动次数/走神次数；某学生连续 3 次走神时产生实时告警。数据每 2 秒自动刷新。"
      >
        <template #actions>
          <el-tag :type="available ? 'success' : 'warning'" effect="plain">
            {{ available ? '实时数据连接中' : '等待 demo-kafka 后端 / Flink 数据' }}
          </el-tag>
          <el-button :loading="loading" @click="load">立即刷新</el-button>
        </template>
      </PageHeader>

      <el-alert
        v-if="!available"
        type="warning"
        :closable="false"
        show-icon
        class="demo-alert"
        title="尚未收到演示后端数据"
        description="请确认后端以 --spring.profiles.active=dev,demo-kafka 启动，并已启动 Kafka、Flink 作业；本页会持续自动重试。"
      />

      <section v-if="stats.sessions.length" class="session-grid">
        <article v-for="item in stats.sessions" :key="item.sessionId" class="session-card panel">
          <header class="card-head">
            <div>
              <h2>课堂 #{{ item.sessionId }}</h2>
              <span class="window">
                {{ item.windowStart ?? '—' }} ~ {{ item.windowEnd ?? '—' }}
              </span>
            </div>
            <el-button
              type="warning"
              plain
              size="small"
              :loading="simulating === item.sessionId"
              @click="simulate(item.sessionId)"
            >
              模拟连续走神
            </el-button>
          </header>

          <div class="metric-grid">
            <div class="metric">
              <span>事件数</span>
              <strong>{{ item.eventCount }}</strong>
            </div>
            <div class="metric">
              <span>互动次数</span>
              <strong>{{ item.interactionCount }}</strong>
            </div>
            <div class="metric">
              <span>走神次数</span>
              <strong class="warn">{{ item.distractCount }}</strong>
            </div>
            <div class="metric">
              <span>专注率</span>
              <strong>{{ item.focusRate ?? 0 }}%</strong>
            </div>
          </div>
          <el-progress
            :percentage="focusPercent(item)"
            :stroke-width="10"
            :status="focusPercent(item) >= 70 ? 'success' : 'warning'"
            class="focus-bar"
          />
        </article>
      </section>

      <el-empty
        v-else
        class="panel empty-panel"
        :description="
          available
            ? '等待 Flink 统计结果…请先在「虚拟课堂」页面开始一次课堂，并确认 Flink 作业已提交'
            : '暂无实时统计数据'
        "
      />

      <section class="panel alerts-panel">
        <div class="alerts-head">
          <h2>实时告警</h2>
          <span>
            最近 {{ stats.alerts.length }} 条
            <template v-if="stats.updatedAt"> · 更新于 {{ stats.updatedAt }}</template>
          </span>
        </div>
        <el-table :data="stats.alerts" size="small" empty-text="暂无告警">
          <el-table-column prop="time" label="时间" width="180" />
          <el-table-column prop="sessionId" label="课堂" width="90" />
          <el-table-column prop="studentNo" label="学生号" width="90" />
          <el-table-column label="类型" width="140">
            <template #default="{ row }">
              <el-tag type="danger" size="small" effect="plain">
                {{ alertTypeLabel(row) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="count" label="连续次数" width="100" align="right" />
          <el-table-column prop="type" label="原始类型" show-overflow-tooltip />
        </el-table>
      </section>
    </main>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f7fa;
}

.page-main {
  width: min(var(--page-wide), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.demo-alert {
  margin-bottom: 16px;
}

.session-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}

.session-card {
  padding: 18px 20px;
}

.card-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 14px;
}

.card-head h2 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #14506f;
}

.window {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
  color: #8aa0b3;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 12px;
}

.metric {
  padding: 8px 10px;
  text-align: center;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 10px;
}

.metric span {
  display: block;
  font-size: 11px;
  color: #8aa0b3;
}

.metric strong {
  display: block;
  margin-top: 4px;
  font-size: 18px;
  color: #14506f;
}

.metric strong.warn {
  color: #c07020;
}

.focus-bar {
  margin-top: 4px;
}

.empty-panel {
  padding: 30px 16px;
  margin-bottom: 16px;
}

.alerts-panel {
  padding: 18px 20px;
}

.alerts-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
}

.alerts-head h2 {
  margin: 0;
  font-size: 16px;
  color: #14506f;
}

.alerts-head span {
  font-size: 12px;
  color: #8aa0b3;
}

@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
