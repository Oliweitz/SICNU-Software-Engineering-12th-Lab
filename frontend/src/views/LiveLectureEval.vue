<script setup lang="ts">
import { onMounted, ref } from 'vue'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import LiveLecturePanel from '../components/LiveLecturePanel.vue'
import { listLiveEvalRecords, type LiveEvalRecord } from '../api/liveEval'

const records = ref<LiveEvalRecord[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const loading = ref(false)
const loadError = ref('')

async function loadRecords() {
  loading.value = true
  loadError.value = ''
  try {
    const result = await listLiveEvalRecords(pageNum.value, pageSize.value)
    records.value = result.records
    total.value = result.total
  } catch (error) {
    loadError.value = error instanceof Error ? error.message : '加载历史评测记录失败'
  } finally {
    loading.value = false
  }
}

function onFinished() {
  pageNum.value = 1
  void loadRecords()
}

function cerText(cer: number | null) {
  return cer == null ? '—' : `${(cer * 100).toFixed(1)}%`
}

function scoreText(score: number | null | undefined) {
  return score == null ? '—' : String(score)
}

onMounted(() => {
  void loadRecords()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="课堂讲解评测 · 实时语音 + 姿态识别" />

    <main class="page-main">
      <PageHeader
        eyebrow="师范生技能实训"
        title="课堂讲解评测"
        description="打开摄像头与麦克风开始讲解：浏览器分段采集语音并调用现有 SenseVoice 语音识别服务，实时显示转写文本、语速、口头禅与字错率；同时通过 MediaPipe Pose 抽帧提取人体关键点，复用项目 PostureMetrics 实时计算直立度 / 走动 / 手势 / 朝向，结束后生成综合评分与改进建议。评测结果自动保存为历史记录，在虚拟课堂中完成时还会写回对应试讲的正式报告。"
      />
      <LiveLecturePanel @finished="onFinished" />

      <section class="panel records-panel">
        <div class="panel-head">
          <div>
            <h2>历史评测记录</h2>
            <p>每次结束讲解评测都会保存转写、各项得分与改进建议，刷新页面或重启后仍可查看。</p>
          </div>
          <el-button :loading="loading" size="small" @click="loadRecords">刷新</el-button>
        </div>
        <el-alert
          v-if="loadError"
          type="warning"
          :closable="false"
          show-icon
          :title="loadError"
          class="records-alert"
        />
        <el-table
          v-loading="loading"
          :data="records"
          row-key="id"
          class="records-table"
          empty-text="还没有评测记录，完成一次讲解评测后会显示在这里"
        >
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="record-detail">
                <div class="record-block">
                  <h4>完整转写</h4>
                  <p>{{ row.transcript || '（未识别到有效语音）' }}</p>
                </div>
                <div v-if="row.issues?.length" class="record-block">
                  <h4>改进建议</h4>
                  <ul>
                    <li v-for="(issue, index) in row.issues" :key="index">{{ issue }}</li>
                  </ul>
                </div>
                <div v-if="row.posture?.evaluated" class="record-block">
                  <h4>姿态指标</h4>
                  <p>
                    直立度 {{ scoreText(row.posture.upright) }} · 走动幅度
                    {{ scoreText(row.posture.walking) }} · 手势活跃度
                    {{ scoreText(row.posture.gesture) }} · 朝向
                    {{ scoreText(row.posture.facing) }} · 帧数 {{ row.posture.frameCount }}
                  </p>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="完成时间" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.finishedAt }}</span>
            </template>
          </el-table-column>
          <el-table-column label="关联试讲" width="100">
            <template #default="{ row }">
              {{ row.trialId ? `#${row.trialId}` : '—' }}
            </template>
          </el-table-column>
          <el-table-column label="语音分" width="90">
            <template #default="{ row }">{{ scoreText(row.speechScore) }}</template>
          </el-table-column>
          <el-table-column label="姿态分" width="90">
            <template #default="{ row }">{{ scoreText(row.postureScore) }}</template>
          </el-table-column>
          <el-table-column label="综合分" width="90">
            <template #default="{ row }">{{ scoreText(row.totalScore) }}</template>
          </el-table-column>
          <el-table-column label="字错率" width="90">
            <template #default="{ row }">{{ cerText(row.cer) }}</template>
          </el-table-column>
          <el-table-column label="语速(字/分)" width="110">
            <template #default="{ row }">{{ Math.round(row.charsPerMinute) }}</template>
          </el-table-column>
          <el-table-column label="口头禅" width="80">
            <template #default="{ row }">{{ row.fillerCount }}</template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-if="total > pageSize"
          v-model:current-page="pageNum"
          class="pagination"
          :total="total"
          :page-size="pageSize"
          layout="total, prev, pager, next"
          background
          @current-change="loadRecords"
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
  width: min(var(--page-wide), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.records-panel {
  padding: 18px 20px;
  margin-top: 16px;
}

.panel-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 12px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  color: #14506f;
}

.panel-head p {
  margin: 4px 0 0;
  font-size: 12px;
  color: #8aa0b3;
}

.records-alert {
  margin-bottom: 12px;
}

.records-table {
  width: 100%;
}

.record-detail {
  display: grid;
  gap: 10px;
  padding: 4px 12px 8px;
}

.record-block h4 {
  margin: 0 0 4px;
  font-size: 13px;
  color: #14506f;
}

.record-block p,
.record-block ul {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #1f3a52;
  word-break: break-word;
}

.record-block ul {
  padding-left: 18px;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
}

.pagination {
  margin-top: 12px;
  justify-content: flex-end;
}

@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }
}
</style>
