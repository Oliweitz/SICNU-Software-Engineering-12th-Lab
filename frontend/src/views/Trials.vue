<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listTrials, type Trial } from '../api/trial'

const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const rows = ref<Trial[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const status = ref('')

async function loadRows() {
  loading.value = true
  try {
    const result = await listTrials({
      status: status.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = result.records
    total.value = result.total
  } finally {
    loading.value = false
  }
}

function search() {
  pageNum.value = 1
  void loadRows()
}

function goReport(row: Trial) {
  router.push(`/reports/${row.id}`)
}

function goClassroom(row: Trial) {
  router.push({ path: '/classroom', query: { trialId: row.id } })
}

function scoreClass(score: number | null) {
  if (score == null) return 'muted'
  if (score >= 85) return 'excellent'
  if (score >= 70) return 'good'
  if (score >= 60) return 'pass'
  return 'weak'
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadRows()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="试讲记录 · 评测成绩" />

    <main class="page-main">
      <PageHeader
        eyebrow="试讲记录"
        title="试讲与评测记录"
        description="师范生可查看自己的全部试讲与报告；教师可查看自己任务与班级下的试讲；管理员可查看全量记录。"
      >
        <template #actions>
          <el-button @click="router.push('/tasks')">去任务列表</el-button>
        </template>
      </PageHeader>

      <section class="panel filter-panel">
        <el-select v-model="status" placeholder="试讲状态" clearable class="filter-select">
          <el-option label="已提交" value="SUBMITTED" />
          <el-option label="已评测" value="EVALUATED" />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button
          @click="
            status = '';
            search()
          "
        >
          重置
        </el-button>
      </section>

      <section class="panel table-panel">
        <div class="table-scroll table-scroll--xwide">
          <el-table v-loading="loading" :data="rows" row-key="id">
          <el-table-column label="任务" min-width="240">
            <template #default="{ row }">
              <strong>{{ row.taskTitle || '—' }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="学生" width="120">
            <template #default="{ row }">{{ row.studentName || '—' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="96" align="center">
            <template #default="{ row }">
              <el-tag
                size="small"
                effect="plain"
                :type="row.status === 'EVALUATED' ? 'success' : 'warning'"
              >
                {{ row.status === 'EVALUATED' ? '已评测' : '已提交' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="实际时长" width="96" align="center">
            <template #default="{ row }">
              {{ row.durationActual != null ? `${row.durationActual} 分钟` : '—' }}
            </template>
          </el-table-column>
          <el-table-column label="AI 总分" width="100" align="center">
            <template #default="{ row }">
              <strong class="score" :class="scoreClass(row.totalScore)">
                {{ row.totalScore != null ? row.totalScore.toFixed(1) : '—' }}
              </strong>
            </template>
          </el-table-column>
          <el-table-column label="批阅" width="80" align="center">
            <template #default="{ row }">{{ row.reviewCount }}</template>
          </el-table-column>
          <el-table-column label="教师均分" width="100" align="center">
            <template #default="{ row }">
              {{ row.reviewAvgScore != null ? row.reviewAvgScore.toFixed(1) : '—' }}
            </template>
          </el-table-column>
          <el-table-column label="提交时间" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.createdAt }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="170" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="goReport(row)">查看报告</el-button>
              <el-button link type="success" @click="goClassroom(row)">虚拟课堂</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="暂无试讲记录"
              hint="完成一次试讲后，成绩、报告与教师批阅都会显示在这里。"
              action-label="去任务列表"
              @action="router.push('/tasks')"
            />
          </template>
          </el-table>
        </div>

        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          class="pagination"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="loadRows"
          @size-change="search"
        />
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
  width: min(var(--page-standard), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.filter-panel {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  padding: 16px 18px;
  margin-bottom: 16px;
}

.filter-select {
  width: 150px;
}

.table-panel {
  padding: 8px 14px 16px;
}

.score {
  font-size: 15px;
}

.excellent {
  color: #2fa56a;
}

.good {
  color: #2f7d7d;
}

.pass {
  color: #e6a23c;
}

.weak {
  color: #c0392b;
}

.muted {
  color: #8aa0b3;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

/* md：表格面板留白收紧 */
@media (max-width: 900px) {
  .table-panel {
    padding: 8px 10px 14px;
  }
}

/* sm：筛选换行、分页居中，表格横向滚动 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .filter-panel {
    padding: 14px;
  }

  .filter-select {
    width: 100%;
  }

  .table-panel {
    padding: 6px 8px 12px;
  }

  .pagination {
    justify-content: center;
  }
}
</style>
