<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import {
  exportLogs as exportLogsApi,
  getLogDetail,
  getLogSummary,
  listLogs,
  type LogSummary,
  type SystemLog,
} from '../api/log'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'

const router = useRouter()
const auth = useAuthStore()

const roleLabels: Record<string, string> = {
  ADMIN: '管理员',
  TEACHER: '教师',
  STUDENT: '师范生',
}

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
  success: '' as '' | 'true' | 'false',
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

function buildQueryParams() {
  return {
    logType: filters.logType || undefined,
    logLevel: filters.logLevel || undefined,
    module: filters.module || undefined,
    keyword: filters.keyword.trim() || undefined,
    username: filters.username.trim() || undefined,
    success: filters.success === '' ? undefined : filters.success === 'true',
    startTime: timeRange.value?.[0],
    endTime: timeRange.value?.[1],
  }
}

async function loadRows() {
  loading.value = true
  try {
    const result = await listLogs({
      ...buildQueryParams(),
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = result.records
    total.value = result.total
  } finally {
    loading.value = false
  }
}

async function exportFile() {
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
  await Promise.all([loadRows(), loadSummary()])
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
  filters.success = ''
  timeRange.value = null
  search()
}

async function openDetail(row: SystemLog) {
  drawerVisible.value = true
  detailLoading.value = true
  detail.value = row
  try {
    detail.value = await getLogDetail(row.id)
  } finally {
    detailLoading.value = false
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

function logout() {
  auth.logout()
  router.replace('/login')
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
    <header class="app-header">
      <div class="brand-mini">
        <div class="logo">AI</div>
        <div class="brand-copy">
          <strong>师范专业 AI 试讲台</strong>
          <span>管理员 · 系统日志中心</span>
        </div>
      </div>

      <div class="user-menu">
        <el-button text type="primary" @click="router.push('/')">返回工作台</el-button>
        <el-tag v-for="role in auth.roles" :key="role" effect="plain" round>
          {{ roleLabels[role] ?? role }}
        </el-tag>
        <span class="user-name">{{ auth.user?.realName }}</span>
        <el-button text @click="logout">退出登录</el-button>
      </div>
    </header>

    <main v-if="allowed" class="admin-main">
      <section class="page-head">
        <div>
          <p class="eyebrow">审计与排障</p>
          <h1>系统日志中心</h1>
          <p class="page-desc">
            记录全项目每一次接口请求：执行时间、级别、所属模块、操作人、IP、请求参数（已脱敏）、
            响应状态、耗时与异常摘要。登录与统一认证单独归类，便于审计账号安全。
          </p>
        </div>
        <div class="head-actions">
          <el-button :loading="exporting" @click="exportFile">导出 Excel</el-button>
          <el-button type="primary" :loading="loading" @click="refresh">刷新日志</el-button>
        </div>
      </section>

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
          <el-table-column label="操作" width="76" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openDetail(row)">详情</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="没有匹配的日志" :image-size="70" />
          </template>
        </el-table>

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

.app-header {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 68px;
  padding: 0 42px;
  background: rgba(255, 255, 255, 0.92);
  border-bottom: 1px solid #e8eef4;
  backdrop-filter: blur(10px);
}

.brand-mini {
  display: flex;
  gap: 12px;
  align-items: center;
}

.brand-mini .logo {
  display: grid;
  width: 38px;
  height: 38px;
  font-size: 14px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, #14506f, #2fa5a5);
  border-radius: 10px;
  place-items: center;
}

.brand-copy {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.brand-copy strong {
  font-size: 15px;
  color: #16324a;
}

.brand-copy span {
  font-size: 12px;
  color: #7d93a8;
}

.user-menu {
  display: flex;
  gap: 10px;
  align-items: center;
}

.user-name {
  font-size: 14px;
  color: #35516b;
}

.admin-main {
  width: min(1480px, calc(100% - 64px));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 20px;
}

.eyebrow {
  margin: 0 0 6px;
  font-size: 12px;
  font-weight: 600;
  color: #2fa5a5;
  letter-spacing: 0.16em;
  text-transform: uppercase;
}

.page-head h1 {
  margin: 0 0 8px;
  font-size: 28px;
  color: #142d43;
}

.head-actions {
  display: flex;
  gap: 8px;
}

.page-desc {
  max-width: 880px;
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #6a8095;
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

@media (max-width: 1200px) {
  .summary-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .filter-range {
    width: 100%;
  }
}
</style>
