<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import {
  exportLogs as exportLogsApi,
  getLogDetail,
  getLogSummary,
  getSlowApiStats,
  listLogs,
  type LogSummary,
  type SlowApiStats,
  type SystemLog,
} from '../api/log'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'

const router = useRouter()
const auth = useAuthStore()

const allowed = ref(true)
const loading = ref(false)
const exporting = ref(false)
const rows = ref<SystemLog[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const summary = ref<LogSummary>({
  total: 0,
  today: 0,
  error24h: 0,
  loginFail24h: 0,
  operation24h: 0,
})
const slowStats = ref<SlowApiStats>({
  hours: 24,
  totalRequests: 0,
  avgMs: null,
  maxMs: null,
  p50: null,
  p95: null,
  p99: null,
  endpoints: [],
})

const typeDict = ref<DictItem[]>([])
const levelDict = ref<DictItem[]>([])
const moduleDict = ref<DictItem[]>([])
const typeLabels = computed(() => toLabelMap(typeDict.value))
const levelLabels = computed(() => toLabelMap(levelDict.value))
const moduleLabels = computed(() => toLabelMap(moduleDict.value))

const filters = reactive({
  logType: '',
  logLevel: '',
  module: '',
  keyword: '',
  username: '',
  instanceId: '',
  success: '' as '' | 'true' | 'false' | undefined,
})
const timeRange = ref<[string, string] | null>(null)

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<SystemLog | null>(null)

async function loadDicts() {
  try {
    const [types, levels, modules] = await Promise.all([
      listDictItems('log_type'),
      listDictItems('log_level'),
      listDictItems('log_module'),
    ])
    typeDict.value = types
    levelDict.value = levels
    moduleDict.value = modules
  } catch {
    // 字典接口异常时退回展示原始编码，不影响日志查询本身
  }
}

async function loadSummary() {
  summary.value = await getLogSummary()
}

async function loadSlowStats() {
  try {
    slowStats.value = await getSlowApiStats(24, 10)
  } catch {
    // 慢接口统计失败不影响日志查询主流程
  }
}

function formatMs(value: number | null | undefined): string {
  return value === null || value === undefined ? '—' : `${value}`
}

function buildQueryParams() {
  return {
    logType: filters.logType || undefined,
    logLevel: filters.logLevel || undefined,
    module: filters.module || undefined,
    keyword: filters.keyword.trim() || undefined,
    username: filters.username.trim() || undefined,
    instanceId: filters.instanceId.trim() || undefined,
    success:
      filters.success === 'true' ? true : filters.success === 'false' ? false : undefined,
    startTime: timeRange.value?.[0],
    endTime: timeRange.value?.[1],
  }
}

let listSeq = 0
let detailSeq = 0

async function loadRows() {
  const seq = ++listSeq
  loading.value = true
  try {
    const result = await listLogs({
      ...buildQueryParams(),
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    if (seq !== listSeq) return
    rows.value = result.records
    total.value = result.total
  } finally {
    if (seq === listSeq) {
      loading.value = false
    }
  }
}

async function exportFile() {
  if (!auth.hasPermission('log:export')) {
    ElMessage.warning('缺少 log:export 权限，无法导出日志')
    return
  }
  exporting.value = true
  try {
    const blob = await exportLogsApi(buildQueryParams())
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `系统日志_${new Date().toISOString().slice(0, 10)}.xlsx`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('日志已导出')
  } finally {
    exporting.value = false
  }
}

async function refresh() {
  await Promise.all([loadRows(), loadSummary(), loadSlowStats()])
}

function search() {
  pageNum.value = 1
  void refresh()
}

function reset() {
  filters.logType = ''
  filters.logLevel = ''
  filters.module = ''
  filters.keyword = ''
  filters.username = ''
  filters.instanceId = ''
  filters.success = ''
  timeRange.value = null
  search()
}

async function openDetail(row: SystemLog) {
  const seq = ++detailSeq
  drawerVisible.value = true
  detailLoading.value = true
  detail.value = row
  try {
    const loaded = await getLogDetail(row.id)
    if (seq !== detailSeq) return
    detail.value = loaded
  } finally {
    if (seq === detailSeq) {
      detailLoading.value = false
    }
  }
}

function levelTagType(level: string): 'success' | 'warning' | 'danger' | 'info' {
  if (level === 'ERROR') return 'danger'
  if (level === 'WARN') return 'warning'
  return 'success'
}

function typeTagType(type: string): 'success' | 'warning' | 'danger' | 'info' {
  if (type === 'EXCEPTION') return 'danger'
  if (type === 'LOGIN') return 'warning'
  if (type === 'SYSTEM') return 'info'
  return 'success'
}

function formatParams(params: string | null): string {
  if (!params) return '—'
  try {
    return JSON.stringify(JSON.parse(params), null, 2)
  } catch {
    return params
  }
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  if (!auth.hasPermission('log:read')) {
    allowed.value = false
    return
  }
  await loadDicts()
  await refresh()
})
</script>

<template>
  <div class="admin-page">
    <AppHeader subtitle="管理员 · 系统日志中心" :show-log-link="false" />

    <main v-if="allowed" class="admin-main">
      <PageHeader
        eyebrow="审计与排障"
        title="系统日志中心"
        description="记录全项目每一次接口请求：执行时间、级别、所属模块、操作人、IP、请求参数（已脱敏）、响应状态、耗时与异常摘要。登录与统一认证单独归类，便于审计账号安全；多机部署时可通过「实例标识」区分请求命中的节点。"
      >
        <template #actions>
          <el-button
            v-if="auth.hasPermission('log:export')"
            :loading="exporting"
            @click="exportFile"
          >
            导出 Excel
          </el-button>
          <el-button type="primary" :loading="loading" @click="refresh">刷新日志</el-button>
        </template>
      </PageHeader>

      <section class="summary-grid">
        <article class="summary-card">
          <span>日志总量</span>
          <strong>{{ summary.total }}</strong>
          <small>全部历史记录</small>
        </article>
        <article class="summary-card">
          <span>今日日志</span>
          <strong>{{ summary.today }}</strong>
          <small>今日 00:00 起</small>
        </article>
        <article class="summary-card">
          <span>近 24h 操作</span>
          <strong>{{ summary.operation24h }}</strong>
          <small>业务操作日志</small>
        </article>
        <article class="summary-card warning">
          <span>近 24h 登录失败</span>
          <strong>{{ summary.loginFail24h }}</strong>
          <small>含密码 / 验证码 / SSO</small>
        </article>
        <article class="summary-card danger">
          <span>近 24h 错误</span>
          <strong>{{ summary.error24h }}</strong>
          <small>ERROR 级别</small>
        </article>
      </section>

      <section class="panel slow-panel">
        <div class="slow-head">
          <div>
            <h2>慢接口统计（近 {{ slowStats.hours }} 小时）</h2>
            <span class="slow-sub">
              {{ slowStats.totalRequests }} 次带耗时请求 · 平均 {{ formatMs(slowStats.avgMs) }} ms ·
              最大 {{ formatMs(slowStats.maxMs) }} ms
            </span>
          </div>
          <div class="slow-percentiles">
            <div>
              <span>P50</span>
              <strong>{{ formatMs(slowStats.p50) }} ms</strong>
            </div>
            <div>
              <span>P95</span>
              <strong>{{ formatMs(slowStats.p95) }} ms</strong>
            </div>
            <div>
              <span>P99</span>
              <strong>{{ formatMs(slowStats.p99) }} ms</strong>
            </div>
          </div>
        </div>
        <div class="table-scroll">
          <el-table
            :data="slowStats.endpoints"
            size="small"
            empty-text="近 24 小时暂无带耗时的接口请求"
          >
            <el-table-column prop="uri" label="请求路径" min-width="220" show-overflow-tooltip />
            <el-table-column prop="requestCount" label="请求数" width="90" align="right" />
            <el-table-column label="平均(ms)" width="100" align="right">
              <template #default="{ row }">{{ formatMs(row.avgMs) }}</template>
            </el-table-column>
            <el-table-column label="P95(ms)" width="100" align="right">
              <template #default="{ row }">{{ formatMs(row.p95) }}</template>
            </el-table-column>
            <el-table-column label="P99(ms)" width="100" align="right">
              <template #default="{ row }">{{ formatMs(row.p99) }}</template>
            </el-table-column>
            <el-table-column label="最大(ms)" width="100" align="right">
              <template #default="{ row }">{{ formatMs(row.maxMs) }}</template>
            </el-table-column>
          </el-table>
        </div>
      </section>

      <section class="panel filter-panel">
        <div class="filter-row">
          <el-select v-model="filters.logType" placeholder="日志类型" clearable class="filter-item">
            <el-option
              v-for="item in typeDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-select v-model="filters.logLevel" placeholder="日志级别" clearable class="filter-item">
            <el-option
              v-for="item in levelDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-select v-model="filters.module" placeholder="业务模块" clearable class="filter-item">
            <el-option
              v-for="item in moduleDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-select v-model="filters.success" placeholder="执行结果" clearable class="filter-item">
            <el-option label="成功" value="true" />
            <el-option label="失败" value="false" />
          </el-select>
          <el-input
            v-model="filters.keyword"
            placeholder="操作人 / 操作描述 / 请求路径"
            clearable
            class="filter-keyword"
            @keyup.enter="search"
          />
          <el-input
            v-model="filters.username"
            placeholder="操作人账号"
            clearable
            class="filter-short"
            @keyup.enter="search"
          />
          <el-input
            v-model="filters.instanceId"
            placeholder="实例标识"
            clearable
            class="filter-short"
            @keyup.enter="search"
          />
          <el-date-picker
            v-model="timeRange"
            type="datetimerange"
            value-format="YYYY-MM-DD HH:mm:ss"
            range-separator="至"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            class="filter-range"
          />
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </div>
      </section>

      <section class="panel table-panel">
        <div class="table-scroll table-scroll--xwide">
          <el-table
            v-loading="loading"
          :data="rows"
          size="small"
          row-key="id"
          class="log-table"
          @row-click="openDetail"
        >
          <el-table-column label="时间" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.createdAt }}</span>
            </template>
          </el-table-column>
          <el-table-column label="级别" width="86" align="center">
            <template #default="{ row }">
              <el-tag :type="levelTagType(row.logLevel)" size="small" effect="dark">
                {{ levelLabels[row.logLevel] ?? row.logLevel }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="92" align="center">
            <template #default="{ row }">
              <el-tag :type="typeTagType(row.logType)" size="small" effect="plain">
                {{ typeLabels[row.logType] ?? row.logType }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="模块" width="110">
            <template #default="{ row }">
              {{ moduleLabels[row.module] ?? row.module ?? '系统' }}
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">
              <div class="action-cell">
                <strong>{{ row.action || '—' }}</strong>
                <span class="mono">{{ row.method }} {{ row.uri }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作人" width="150">
            <template #default="{ row }">
              <div class="user-cell">
                <strong>{{ row.username || '匿名' }}</strong>
                <small>{{ row.ip || '—' }}</small>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="结果" width="118" align="center">
            <template #default="{ row }">
              <div class="result-cell">
                <span class="result-dot" :class="row.success ? 'ok' : 'fail'"></span>
                <span>{{ row.success ? '成功' : '失败' }}</span>
                <small>{{ row.httpStatus }} / {{ row.resultCode }}</small>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="86" align="right">
            <template #default="{ row }">
              <span class="mono">{{ row.durationMs ?? 0 }} ms</span>
            </template>
          </el-table-column>
          <el-table-column label="TraceId" width="170" show-overflow-tooltip>
            <template #default="{ row }">
              <code class="trace">{{ row.traceId || '—' }}</code>
            </template>
          </el-table-column>
          <el-table-column label="实例" width="150" show-overflow-tooltip>
            <template #default="{ row }">
              <code class="trace">{{ row.instanceId || '—' }}</code>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="76" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openDetail(row)">详情</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="没有匹配的日志"
              hint="试试清空筛选条件、扩大时间范围，或等待新的请求产生。"
              action-label="重置筛选"
              @action="reset"
            />
          </template>
          </el-table>
        </div>

        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          class="pagination"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadRows"
          @size-change="search"
        />
      </section>
    </main>

    <main v-else class="admin-main">
      <el-result
        icon="warning"
        title="无权限访问"
        sub-title="仅拥有 log:read 权限的管理员可以进入系统日志中心。"
      >
        <template #extra>
          <el-button type="primary" @click="router.replace('/')">返回工作台</el-button>
        </template>
      </el-result>
    </main>

    <el-drawer v-model="drawerVisible" title="日志详情" size="600px">
      <div v-loading="detailLoading" class="drawer-body">
        <template v-if="detail">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="日志 ID">{{ detail.id }}</el-descriptions-item>
            <el-descriptions-item label="记录时间">{{ detail.createdAt }}</el-descriptions-item>
            <el-descriptions-item label="类型">
              {{ typeLabels[detail.logType] ?? detail.logType }}
            </el-descriptions-item>
            <el-descriptions-item label="级别">
              <el-tag :type="levelTagType(detail.logLevel)" size="small">
                {{ levelLabels[detail.logLevel] ?? detail.logLevel }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="模块">
              {{ moduleLabels[detail.module ?? ''] ?? detail.module ?? '系统' }}
            </el-descriptions-item>
            <el-descriptions-item label="操作">{{ detail.action || '—' }}</el-descriptions-item>
            <el-descriptions-item label="操作人">
              {{ detail.username || '匿名' }}
              <span v-if="detail.userId" class="muted">（#{{ detail.userId }}）</span>
            </el-descriptions-item>
            <el-descriptions-item label="客户端 IP">{{ detail.ip || '—' }}</el-descriptions-item>
            <el-descriptions-item label="请求">
              <code>{{ detail.method }} {{ detail.uri }}</code>
            </el-descriptions-item>
            <el-descriptions-item label="耗时">{{ detail.durationMs ?? 0 }} ms</el-descriptions-item>
            <el-descriptions-item label="HTTP / 业务码">
              {{ detail.httpStatus }} / {{ detail.resultCode }}
            </el-descriptions-item>
            <el-descriptions-item label="结果">
              <el-tag :type="detail.success ? 'success' : 'danger'" size="small">
                {{ detail.success ? '成功' : '失败' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="TraceId" :span="2">
              <code>{{ detail.traceId || '—' }}</code>
            </el-descriptions-item>
            <el-descriptions-item label="实例标识" :span="2">
              <code>{{ detail.instanceId || '—' }}</code>
            </el-descriptions-item>
            <el-descriptions-item label="User-Agent" :span="2">
              {{ detail.userAgent || '—' }}
            </el-descriptions-item>
          </el-descriptions>

          <section class="detail-block">
            <h3>请求参数（敏感字段已脱敏）</h3>
            <pre>{{ formatParams(detail.params) }}</pre>
          </section>

          <section v-if="detail.errorMessage" class="detail-block">
            <h3>异常摘要</h3>
            <el-alert type="error" :closable="false" :title="detail.errorMessage" show-icon />
          </section>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.admin-page {
  min-height: 100vh;
  background: #f4f7fa;
}

.admin-main {
  width: min(var(--page-admin), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 18px;
}

.summary-card {
  padding: 18px 20px;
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
  margin: 8px 0 4px;
  font-size: 26px;
  color: #14506f;
}

.summary-card small {
  font-size: 11px;
  color: #9aacbc;
}

.summary-card.warning strong {
  color: #b7791f;
}

.summary-card.danger strong {
  color: #c0392b;
}

.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.slow-panel {
  padding: 16px 18px;
  margin-bottom: 16px;
}

.slow-head {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.slow-head h2 {
  margin: 0;
  font-size: 15px;
  color: #1f3a52;
}

.slow-sub {
  font-size: 12px;
  color: #8aa0b3;
}

.slow-percentiles {
  display: flex;
  gap: 10px;
}

.slow-percentiles div {
  display: flex;
  flex-direction: column;
  gap: 2px;
  align-items: flex-end;
  min-width: 78px;
  padding: 6px 10px;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 10px;
}

.slow-percentiles span {
  font-size: 11px;
  color: #8aa0b3;
}

.slow-percentiles strong {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 14px;
  color: #14506f;
}

.filter-panel {
  padding: 16px 18px;
  margin-bottom: 16px;
}

.filter-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.filter-item {
  width: 132px;
}

.filter-keyword {
  width: 240px;
}

.filter-short {
  width: 150px;
}

.filter-range {
  width: 360px;
}

.table-panel {
  padding: 8px 14px 16px;
}

.log-table {
  --el-table-header-bg-color: #f7fafc;
  cursor: pointer;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.action-cell,
.user-cell,
.result-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.action-cell strong {
  color: #1f3a52;
}

.action-cell span,
.user-cell small,
.result-cell small {
  font-size: 11px;
  color: #8aa0b3;
}

.user-cell strong {
  font-size: 13px;
  color: #35516b;
}

.result-cell {
  align-items: center;
}

.result-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.result-dot.ok {
  background: #2fa56a;
}

.result-dot.fail {
  background: #d9534f;
}

.trace {
  font-size: 11px;
  color: #6a8095;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

.drawer-body {
  min-height: 200px;
}

.detail-block {
  margin-top: 18px;
}

.detail-block h3 {
  margin: 0 0 8px;
  font-size: 14px;
  color: #1f3a52;
}

.detail-block pre {
  max-height: 320px;
  padding: 14px;
  overflow: auto;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  color: #35516b;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
  white-space: pre-wrap;
  word-break: break-all;
}

.muted {
  color: #8aa0b3;
}

/* lg：汇总卡 5 → 3 列，时间范围占满筛选行 */
@media (max-width: 1200px) {
  .summary-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .filter-range {
    width: 100%;
  }
}

/* md：表格面板留白收紧，筛选关键字占满 */
@media (max-width: 900px) {
  .table-panel {
    padding: 8px 10px 14px;
  }

  .filter-keyword {
    flex: 1 1 220px;
    width: auto;
  }
}

/* sm：汇总卡两列、筛选项整行、抽屉描述可横向滚动 */
@media (max-width: 640px) {
  .admin-main {
    padding: 20px 0 40px;
  }

  .summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .summary-card {
    padding: 14px;
  }

  .summary-card strong {
    font-size: 22px;
  }

  .filter-panel {
    padding: 14px;
  }

  .filter-item,
  .filter-short,
  .filter-keyword,
  .filter-range {
    width: 100%;
    flex: 1 1 100%;
  }

  .table-panel {
    padding: 6px 8px 12px;
  }

  .pagination {
    justify-content: center;
  }

  .drawer-body :deep(.el-descriptions__body) {
    overflow-x: auto;
  }

  .drawer-body :deep(.el-descriptions__table) {
    min-width: 520px;
  }
}
</style>
