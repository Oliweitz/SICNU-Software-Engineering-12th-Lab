<script setup lang="ts">
/* 页面导读（统计与薄弱项）：
 * - 权限：canClass / canGlobal 控制班级与全局统计入口，个人统计走 /stats/student；
 * - 加载：loadClassStats()、loadStudentStats()、loadGlobalStats()；用序号丢弃过期响应；
 * - 图表：renderDimensionChart() 渲染雷达图，renderProgressChart() 渲染进步曲线；
 * - 薄弱项：模板中的 weakDimensions / recommendedQuestions 均来自 StudentStats；
 * - 导出：exportScores() 调用 Blob 下载；后端对应 StatsController / StatsServiceImpl。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import { useAuthStore } from '../stores/auth'
import { listClazzes, type Clazz } from '../api/clazz'
import {
  exportClassScores,
  getClassStats,
  getGlobalStats,
  getStudentStats,
  type ClassStats,
  type GlobalStats,
  type StudentStats,
} from '../api/stats'

const router = useRouter()
const auth = useAuthStore()
const canClass = computed(() => auth.hasPermission('stats:class'))
const canGlobal = computed(() => auth.hasPermission('stats:global'))

const loading = ref(false)
const exporting = ref(false)
const classOptions = ref<Clazz[]>([])
const selectedClazzId = ref<number | null>(null)
const classStats = ref<ClassStats | null>(null)
const studentStats = ref<StudentStats | null>(null)
const globalStats = ref<GlobalStats | null>(null)

const dimensionChartRef = ref<HTMLDivElement | null>(null)
const progressChartRef = ref<HTMLDivElement | null>(null)
let dimensionChart: echarts.ECharts | null = null
let progressChart: echarts.ECharts | null = null

async function loadClassOptions() {
  const result = await listClazzes({ pageNum: 1, pageSize: 100 })
  classOptions.value = result.records
  if (!selectedClazzId.value && result.records.length) {
    selectedClazzId.value = result.records[0].id
  }
}

let classStatsSeq = 0
let studentStatsSeq = 0

async function loadClassStats() {
  if (!selectedClazzId.value) return
  const seq = ++classStatsSeq
  loading.value = true
  try {
    const data = await getClassStats(selectedClazzId.value)
    if (seq !== classStatsSeq) return
    classStats.value = data
    await nextTick()
    if (seq !== classStatsSeq) return
    renderDimensionChart()
  } finally {
    if (seq === classStatsSeq) {
      loading.value = false
    }
  }
}

async function loadStudentStats() {
  if (!auth.user?.userId) return
  const seq = ++studentStatsSeq
  loading.value = true
  try {
    const data = await getStudentStats(auth.user.userId)
    if (seq !== studentStatsSeq) return
    studentStats.value = data
    await nextTick()
    if (seq !== studentStatsSeq) return
    renderDimensionChart()
    renderProgressChart()
  } finally {
    if (seq === studentStatsSeq) {
      loading.value = false
    }
  }
}

async function loadGlobalStats() {
  if (!canGlobal.value) return
  try {
    globalStats.value = await getGlobalStats()
  } catch {
    // 非管理员或权限未刷新时忽略
  }
}

function onClassChange() {
  void loadClassStats()
}

async function exportScores() {
  if (!selectedClazzId.value) return
  exporting.value = true
  try {
    const blob = await exportClassScores(selectedClazzId.value)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `班级成绩_${selectedClazzId.value}_${new Date().toISOString().slice(0, 10)}.xlsx`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('成绩已导出')
  } finally {
    exporting.value = false
  }
}

function renderDimensionChart() {
  const dimensions = classStats.value?.dimensions ?? studentStats.value?.dimensions ?? []
  if (!dimensionChartRef.value) return
  if (!dimensionChart) {
    dimensionChart = echarts.init(dimensionChartRef.value)
  }
  dimensionChart.setOption(
    {
      tooltip: { trigger: 'axis' },
      grid: { left: 44, right: 24, top: 24, bottom: 36 },
      xAxis: {
        type: 'category',
        data: dimensions.map((item) => item.name),
        axisLabel: { color: '#4a647b' },
        axisLine: { lineStyle: { color: '#e3edf5' } },
      },
      yAxis: {
        type: 'value',
        max: 100,
        axisLabel: { color: '#8aa0b3' },
        splitLine: { lineStyle: { color: '#eef3f8' } },
      },
      series: [
        {
          type: 'bar',
          barWidth: 34,
          data: dimensions.map((item) => item.avgScore),
          itemStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: '#2fa5a5' },
              { offset: 1, color: '#14506f' },
            ]),
            borderRadius: [6, 6, 0, 0],
          },
          label: { show: true, position: 'top', color: '#4a647b', fontSize: 11 },
        },
      ],
    },
    true,
  )
}

function renderProgressChart() {
  const points = studentStats.value?.progress ?? []
  if (!progressChartRef.value) return
  if (!progressChart) {
    progressChart = echarts.init(progressChartRef.value)
  }
  progressChart.setOption(
    {
      tooltip: { trigger: 'axis' },
      grid: { left: 44, right: 24, top: 24, bottom: 50 },
      xAxis: {
        type: 'category',
        data: points.map((item) => item.createdAt.slice(5, 16)),
        axisLabel: { color: '#4a647b', rotate: 20 },
        axisLine: { lineStyle: { color: '#e3edf5' } },
      },
      yAxis: {
        type: 'value',
        min: 0,
        max: 100,
        axisLabel: { color: '#8aa0b3' },
        splitLine: { lineStyle: { color: '#eef3f8' } },
      },
      series: [
        {
          type: 'line',
          smooth: true,
          symbolSize: 7,
          data: points.map((item) => item.score),
          lineStyle: { width: 3, color: '#2fa5a5' },
          itemStyle: { color: '#14506f' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(47,165,165,0.28)' },
              { offset: 1, color: 'rgba(47,165,165,0.02)' },
            ]),
          },
        },
      ],
    },
    true,
  )
}

function onResize() {
  dimensionChart?.resize()
  progressChart?.resize()
}

onMounted(async () => {
  // 在首个 await 之前注册，避免初始化期间离开页面时监听器泄漏
  window.addEventListener('resize', onResize)
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadGlobalStats()
  if (canClass.value) {
    await loadClassOptions()
    await loadClassStats()
  } else {
    await loadStudentStats()
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  dimensionChart?.dispose()
  progressChart?.dispose()
  dimensionChart = null
  progressChart = null
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="统计分析 · 看板与进步曲线" />

    <main v-loading="loading" class="page-main">
      <PageHeader
        eyebrow="数据分析"
        title="统计分析"
        description="教师查看班级平均分、及格率、维度均分与排行榜；学生查看个人进步曲线与薄弱维度；管理员可查看全局统计。"
      >
        <template #actions>
          <el-select
            v-if="canClass"
            v-model="selectedClazzId"
            placeholder="选择班级"
            class="class-select"
            @change="onClassChange"
          >
            <el-option
              v-for="item in classOptions"
              :key="item.id"
              :label="item.name"
              :value="item.id"
            />
          </el-select>
          <el-button
            v-if="canClass && selectedClazzId"
            type="primary"
            :loading="exporting"
            @click="exportScores"
          >
            导出成绩
          </el-button>
          <el-button @click="router.push('/tasks')">任务列表</el-button>
        </template>
      </PageHeader>

      <section v-if="globalStats" class="global-strip">
        <div><span>用户</span><strong>{{ globalStats.userCount }}</strong></div>
        <div><span>班级</span><strong>{{ globalStats.clazzCount }}</strong></div>
        <div><span>任务</span><strong>{{ globalStats.taskCount }}</strong></div>
        <div><span>试讲</span><strong>{{ globalStats.trialCount }}</strong></div>
        <div><span>全局平均分</span><strong>{{ globalStats.avgScore.toFixed(1) }}</strong></div>
        <div><span>全局及格率</span><strong>{{ globalStats.passRate.toFixed(1) }}%</strong></div>
      </section>

      <template v-if="canClass && classStats">
        <section class="summary-grid">
          <article class="summary-card">
            <span>学生人数</span><strong>{{ classStats.studentCount }}</strong>
          </article>
          <article class="summary-card">
            <span>试讲任务</span><strong>{{ classStats.taskCount }}</strong>
          </article>
          <article class="summary-card">
            <span>试讲次数</span><strong>{{ classStats.trialCount }}</strong>
          </article>
          <article class="summary-card accent">
            <span>平均分</span><strong>{{ classStats.avgScore.toFixed(1) }}</strong>
          </article>
          <article class="summary-card">
            <span>及格率</span><strong>{{ classStats.passRate.toFixed(1) }}%</strong>
          </article>
          <article class="summary-card">
            <span>优秀率</span><strong>{{ classStats.excellentRate.toFixed(1) }}%</strong>
          </article>
          <article class="summary-card">
            <span>教师批阅</span>
            <strong>{{ classStats.reviewCount }} 次</strong>
            <small>均分 {{ classStats.reviewAvgScore.toFixed(1) }}</small>
          </article>
        </section>

        <div class="chart-grid">
          <section class="panel">
            <div class="panel-head">
              <h2>维度平均分</h2>
              <span>{{ classStats.clazzName }} · {{ classStats.teacherName }}</span>
            </div>
            <div ref="dimensionChartRef" class="chart"></div>
          </section>

          <section class="panel">
            <div class="panel-head">
              <h2>班级排行榜</h2>
              <span>共 {{ classStats.leaderboard.length }} 人参与</span>
            </div>
            <div class="table-scroll table-scroll--compact">
              <el-table :data="classStats.leaderboard" size="small" max-height="330">
              <el-table-column label="排名" width="60" align="center">
                <template #default="{ row }">
                  <span class="rank" :class="{ top: row.rank <= 3 }">{{ row.rank }}</span>
                </template>
              </el-table-column>
              <el-table-column label="学生" min-width="120">
                <template #default="{ row }">
                  <div class="student-cell">
                    <strong>{{ row.studentName }}</strong>
                    <span>{{ row.username }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="次数" width="66" align="center" prop="trialCount" />
              <el-table-column label="平均分" width="86" align="center">
                <template #default="{ row }">
                  <strong class="score">{{ row.avgScore.toFixed(1) }}</strong>
                </template>
              </el-table-column>
              <el-table-column label="最高" width="76" align="center">
                <template #default="{ row }">{{ row.bestScore.toFixed(1) }}</template>
              </el-table-column>
              <el-table-column label="及格率" width="86" align="center">
                <template #default="{ row }">{{ row.passRate.toFixed(1) }}%</template>
              </el-table-column>
              <template #empty>
                <el-empty description="暂无评测数据" :image-size="60" />
              </template>
              </el-table>
            </div>
          </section>
        </div>
      </template>

      <template v-else-if="!canClass && studentStats">
        <section class="summary-grid student-grid">
          <article class="summary-card">
            <span>试讲次数</span><strong>{{ studentStats.trialCount }}</strong>
          </article>
          <article class="summary-card accent">
            <span>平均分</span><strong>{{ studentStats.avgScore.toFixed(1) }}</strong>
          </article>
          <article class="summary-card">
            <span>最高分</span><strong>{{ studentStats.bestScore.toFixed(1) }}</strong>
          </article>
          <article class="summary-card">
            <span>最近一次</span><strong>{{ studentStats.latestScore.toFixed(1) }}</strong>
          </article>
          <article class="summary-card">
            <span>及格率</span><strong>{{ studentStats.passRate.toFixed(1) }}%</strong>
          </article>
        </section>

        <div class="chart-grid">
          <section class="panel">
            <div class="panel-head">
              <h2>进步曲线</h2>
              <span>{{ studentStats.classNames.join('、') || '未加入班级' }}</span>
            </div>
            <div ref="progressChartRef" class="chart"></div>
          </section>
          <section class="panel">
            <div class="panel-head"><h2>维度平均分</h2></div>
            <div ref="dimensionChartRef" class="chart"></div>
          </section>
        </div>

        <section class="panel weakness-panel">
          <div class="panel-head">
            <h2>薄弱项与推荐练习</h2>
            <span>{{ (studentStats.weakDimensions?.length ?? 0) }} 项待提高</span>
          </div>
          <EmptyState
            v-if="!(studentStats.weakDimensions?.length)"
            title="暂无明显薄弱项"
            description="至少完成一次试讲评测后，系统会按维度均分挑出低于 80 分的薄弱项，并推荐对应题库练习。"
          />
          <template v-else>
            <ul class="weakness-list">
              <li v-for="item in studentStats.weakDimensions" :key="item.key">
                <strong>{{ item.name }}</strong>
                <span class="weakness-score">{{ item.avgScore.toFixed(1) }} 分</span>
                <p>{{ item.reason }}</p>
              </li>
            </ul>
            <el-divider content-position="left">推荐题库</el-divider>
            <el-table
              v-if="studentStats.recommendedQuestions?.length"
              :data="studentStats.recommendedQuestions"
              size="small"
            >
              <el-table-column prop="content" label="题目" min-width="320" />
              <el-table-column prop="type" label="类型" width="120" />
              <el-table-column prop="stage" label="学段" width="100" />
              <el-table-column prop="reason" label="推荐理由" min-width="220" />
            </el-table>
            <p v-else class="weakness-empty">题库暂无匹配题目，可联系管理员补充题库。</p>
          </template>
        </section>

        <section class="panel progress-table">
          <div class="panel-head">
            <h2>历史试讲</h2>
            <span>{{ studentStats.progress.length }} 次</span>
          </div>
          <div class="table-scroll table-scroll--compact">
            <el-table :data="[...studentStats.progress].reverse()" size="small">
            <el-table-column label="任务" min-width="240">
              <template #default="{ row }">
                <el-button link type="primary" @click="router.push(`/reports/${row.trialId}`)">
                  {{ row.taskTitle || '—' }}
                </el-button>
              </template>
            </el-table-column>
            <el-table-column label="得分" width="100" align="center">
              <template #default="{ row }">
                <strong class="score">{{ row.score.toFixed(1) }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="提交时间" width="180">
              <template #default="{ row }">
                <span class="mono">{{ row.createdAt }}</span>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty
                description="暂无试讲记录：完成第一次试讲后展示进步曲线"
                :image-size="60"
              />
            </template>
            </el-table>
          </div>
        </section>
      </template>

      <el-empty
        v-else-if="!loading"
        description="暂无可展示的统计数据（请先创建班级、发布任务并提交试讲）"
      />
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

.class-select {
  width: 200px;
}

.global-strip {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
  padding: 14px 18px;
  margin-bottom: 16px;
  color: #fff;
  background: linear-gradient(120deg, #14506f, #2fa5a5);
  border-radius: 14px;
}

.global-strip div {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.global-strip span {
  font-size: 11px;
  opacity: 0.75;
}

.global-strip strong {
  font-size: 18px;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.student-grid {
  grid-template-columns: repeat(5, minmax(0, 1fr));
}

.summary-card {
  padding: 16px 18px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.summary-card span {
  display: block;
  font-size: 12px;
  color: #6a8095;
}

.summary-card strong {
  display: block;
  margin-top: 8px;
  font-size: 24px;
  color: #14506f;
}

.summary-card small {
  font-size: 11px;
  color: #9aacbc;
}

.summary-card.accent strong {
  color: #2fa56a;
}

.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
  margin-bottom: 16px;
}

/* 排行榜表格在窄屏滚动，不能反过来把栅格列撑宽 */
.chart-grid > * {
  min-width: 0;
}

.panel {
  padding: 18px 20px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 10px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  color: #1f3a52;
}

.panel-head span {
  font-size: 12px;
  color: #8aa0b3;
}

.weakness-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 10px;
}

.weakness-list li {
  padding: 10px 12px;
  border: 1px solid #e6eef5;
  border-radius: 8px;
  background: #fafcfe;
}

.weakness-list strong {
  color: #1f3a52;
}

.weakness-score {
  margin-left: 8px;
  font-weight: 600;
  color: #c0392b;
}

.weakness-list p {
  margin: 6px 0 0;
  font-size: 13px;
  color: #5c7386;
  line-height: 1.6;
}

.weakness-empty {
  margin: 0;
  font-size: 13px;
  color: #8aa0b3;
}

.chart {
  height: 330px;
}

.rank {
  display: inline-grid;
  width: 24px;
  height: 24px;
  font-size: 12px;
  color: #6a8095;
  background: #f0f4f8;
  border-radius: 50%;
  place-items: center;
}

.rank.top {
  color: #fff;
  background: linear-gradient(135deg, #2fa5a5, #14506f);
}

.student-cell {
  display: flex;
  flex-direction: column;
}

.student-cell strong {
  font-size: 13px;
  color: #35516b;
}

.student-cell span {
  font-size: 11px;
  color: #9aacbc;
}

.score {
  color: #14506f;
}

.progress-table {
  margin-top: 0;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

/* lg：统计卡片与全局指标减少列数，图表改单列 */
@media (max-width: 1200px) {
  .summary-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }

  .global-strip {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .chart-grid {
    grid-template-columns: 1fr;
  }
}

/* md：弹窗式标题栏与图表区留白收紧 */
@media (max-width: 900px) {
  .panel-head {
    flex-wrap: wrap;
    gap: 6px 10px;
  }

  .chart {
    height: 280px;
  }
}

/* sm：汇总卡与全局指标两列，图表降低到 200px 避免挤压 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .class-select {
    width: 100%;
  }

  .global-strip,
  .summary-grid,
  .student-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
    padding: 12px 14px;
  }

  .summary-grid {
    padding: 0;
  }

  .summary-card {
    padding: 14px;
  }

  .summary-card strong {
    font-size: 20px;
  }

  .panel {
    padding: 16px;
  }

  .chart {
    height: 200px;
  }
}
</style>
