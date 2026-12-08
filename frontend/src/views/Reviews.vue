<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listTrials, type Trial } from '../api/trial'
import { createReview, listReviews, type Review } from '../api/review'

const auth = useAuthStore()
const canReview = computed(() => auth.hasPermission('review:manage'))

const loading = ref(false)
const rows = ref<Trial[]>([])
const reviews = ref<Review[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)

const dialogVisible = ref(false)
const dialogLoading = ref(false)
const saving = ref(false)
const currentTrial = ref<Trial | null>(null)
const trialReviews = ref<Review[]>([])
const form = reactive({ score: 80, comment: '' })

async function loadData() {
  loading.value = true
  try {
    if (canReview.value) {
      const result = await listTrials({
        pageNum: pageNum.value,
        pageSize: pageSize.value,
      })
      rows.value = result.records
      total.value = result.total
    } else {
      const result = await listReviews({
        pageNum: pageNum.value,
        pageSize: pageSize.value,
      })
      reviews.value = result.records
      total.value = result.total
    }
  } finally {
    loading.value = false
  }
}

function search() {
  pageNum.value = 1
  void loadData()
}

async function openReview(trial: Trial) {
  currentTrial.value = trial
  dialogVisible.value = true
  dialogLoading.value = true
  form.score = trial.latestReviewScore ?? 80
  form.comment = ''
  try {
    const result = await listReviews({ trialId: trial.id, pageNum: 1, pageSize: 100 })
    trialReviews.value = result.records
    const mine = result.records.find((item) => item.teacherId === auth.user?.userId)
    if (mine) {
      form.score = mine.score
      form.comment = mine.comment ?? ''
    }
  } finally {
    dialogLoading.value = false
  }
}

async function submitReview() {
  if (!currentTrial.value) return
  saving.value = true
  try {
    await createReview({
      trialId: currentTrial.value.id,
      score: form.score,
      comment: form.comment.trim() || null,
    })
    ElMessage.success('批阅已保存')
    dialogVisible.value = false
    await loadData()
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadData()
})
</script>

<template>
  <div class="page">
    <AppHeader :subtitle="canReview ? '教师批阅 · 打分与点评' : '我的点评 · 教师反馈'" />

    <main class="page-main">
      <PageHeader
        eyebrow="教学反馈"
        :title="canReview ? '教师批阅' : '我的教师点评'"
        :description="
          canReview
            ? '教师可对自己任务 / 班级下的试讲打分并填写文字点评；同一教师再次提交会覆盖为最新结果。'
            : '这里汇总教师对你试讲的打分与文字点评，可与 AI 规则评测报告对照查看。'
        "
      >
        <template #actions>
          <el-button @click="loadData">刷新</el-button>
        </template>
      </PageHeader>

      <section v-if="canReview" class="panel table-panel">
        <div class="table-scroll">
          <el-table v-loading="loading" :data="rows" row-key="id">
          <el-table-column label="试讲任务" min-width="230">
            <template #default="{ row }">
              <div class="task-cell">
                <strong>{{ row.taskTitle || '—' }}</strong>
                <span>学生：{{ row.studentName || '—' }} · {{ row.createdAt }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="AI 总分" width="100" align="center">
            <template #default="{ row }">
              <strong class="score">{{ row.totalScore != null ? row.totalScore.toFixed(1) : '—' }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="批阅数" width="86" align="center">
            <template #default="{ row }">{{ row.reviewCount }}</template>
          </el-table-column>
          <el-table-column label="教师均分" width="100" align="center">
            <template #default="{ row }">
              {{ row.reviewAvgScore != null ? row.reviewAvgScore.toFixed(1) : '—' }}
            </template>
          </el-table-column>
          <el-table-column label="最近评分" width="100" align="center">
            <template #default="{ row }">
              {{ row.latestReviewScore != null ? row.latestReviewScore.toFixed(1) : '未批阅' }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="110" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="openReview(row)">批阅</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="暂无可批阅的试讲"
              hint="学生提交试讲后会进入批阅列表；批阅结果会出现在学生的报告页。"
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
          @current-change="loadData"
          @size-change="search"
        />
      </section>

      <section v-else class="panel table-panel">
        <div class="table-scroll table-scroll--wide">
          <el-table v-loading="loading" :data="reviews" row-key="id">
          <el-table-column label="试讲任务" min-width="220">
            <template #default="{ row }">
              <strong>{{ row.taskTitle || '—' }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="教师" width="120">
            <template #default="{ row }">{{ row.teacherName || '—' }}</template>
          </el-table-column>
          <el-table-column label="教师评分" width="100" align="center">
            <template #default="{ row }">
              <strong class="score">{{ row.score.toFixed(1) }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="点评" min-width="260">
            <template #default="{ row }">
              <span class="comment">{{ row.comment || '教师未填写文字点评' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="批阅时间" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.createdAt }}</span>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="暂无教师点评"
              hint="教师批阅后会显示在这里，可与 AI 评测报告对照查看。"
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
          @current-change="loadData"
          @size-change="search"
        />
      </section>
    </main>

    <el-dialog v-model="dialogVisible" title="教师批阅" width="640px">
      <div v-loading="dialogLoading" class="dialog-body">
        <div v-if="currentTrial" class="trial-summary">
          <strong>{{ currentTrial.taskTitle }}</strong>
          <span>
            学生：{{ currentTrial.studentName }} · AI 总分：
            {{ currentTrial.totalScore != null ? currentTrial.totalScore.toFixed(1) : '—' }} ·
            已批阅 {{ currentTrial.reviewCount }} 次
          </span>
        </div>

        <el-form label-width="76px">
          <el-form-item label="教师评分">
            <el-input-number v-model="form.score" :min="0" :max="100" :precision="1" />
            <span class="unit">分（0~100）</span>
          </el-form-item>
          <el-form-item label="文字点评">
            <el-input
              v-model="form.comment"
              type="textarea"
              :rows="5"
              maxlength="5000"
              show-word-limit
              placeholder="可从教学内容、表达、互动、板书、时间管理等方面给出具体建议"
            />
          </el-form-item>
        </el-form>

        <section v-if="trialReviews.length" class="existing-reviews">
          <h3>已有批阅</h3>
          <div v-for="item in trialReviews" :key="item.id" class="existing-item">
            <div>
              <strong>{{ item.teacherName }}</strong>
              <span>{{ item.createdAt }}</span>
            </div>
            <el-tag size="small" type="success">{{ item.score.toFixed(1) }} 分</el-tag>
            <p>{{ item.comment || '未填写文字点评' }}</p>
          </div>
        </section>
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitReview">保存批阅</el-button>
      </template>
    </el-dialog>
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

.table-panel {
  padding: 8px 14px 16px;
}

.task-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.task-cell strong {
  color: #1f3a52;
}

.task-cell span {
  font-size: 12px;
  color: #7d93a8;
}

.score {
  color: #14506f;
}

.comment {
  color: #4a647b;
  line-height: 1.6;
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

.dialog-body {
  min-height: 160px;
}

.trial-summary {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  margin-bottom: 16px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.trial-summary strong {
  color: #1f3a52;
}

.trial-summary span {
  font-size: 12px;
  color: #7d93a8;
}

.unit {
  margin-left: 8px;
  font-size: 12px;
  color: #8aa0b3;
}

.existing-reviews {
  padding-top: 12px;
  margin-top: 8px;
  border-top: 1px dashed #e6eef5;
}

.existing-reviews h3 {
  margin: 0 0 10px;
  font-size: 13px;
  color: #1f3a52;
}

.existing-item {
  padding: 10px 0;
}

.existing-item + .existing-item {
  border-top: 1px solid #f0f4f8;
}

.existing-item > div {
  display: flex;
  gap: 10px;
  align-items: baseline;
}

.existing-item strong {
  font-size: 13px;
  color: #35516b;
}

.existing-item span {
  font-size: 11px;
  color: #9aacbc;
}

.existing-item p {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #6a8095;
}

/* md：表格面板留白收紧 */
@media (max-width: 900px) {
  .table-panel {
    padding: 8px 10px 14px;
  }
}

/* sm：列表与批阅弹窗在窄屏可用，分页居中 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .table-panel {
    padding: 6px 8px 12px;
  }

  .pagination {
    justify-content: center;
  }

  .trial-summary {
    padding: 10px 12px;
  }

  .existing-item > div {
    flex-wrap: wrap;
  }
}
</style>
