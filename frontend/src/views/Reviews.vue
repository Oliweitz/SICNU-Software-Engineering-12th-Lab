<script setup lang="ts">
/* 页面导读（教师语音点评）：
 * - 教师视角：loadData() 拉待批阅试讲；openReview() 拉当前试讲已有批阅；
 * - 文字批阅：submitReview() → createReview()；语音上传：submitAudio() → uploadReviewAudio()；
 * - 语音播放：loadAudio() 先取 Blob 再生成 object URL，并保留错误重试状态；
 * - 学生视角只读展示自己的点评；关闭弹窗、切换试讲或卸载时释放 Blob URL，并用序号丢弃过期响应。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, type UploadFile } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listTrials, type Trial } from '../api/trial'
import {
  createReview,
  fetchReviewAudioBlob,
  listReviews,
  uploadReviewAudio,
  type Review,
} from '../api/review'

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
const form = reactive<{
  score: number
  comment: string
  boardScore: number | null
  boardComment: string
}>({ score: 80, comment: '', boardScore: null, boardComment: '' })

const AUDIO_ACCEPT = '.wav,.mp3,.m4a,.aac,.ogg,audio/wav,audio/mpeg,audio/mp4,audio/aac,audio/ogg'
const AUDIO_EXTENSIONS = ['wav', 'mp3', 'm4a', 'aac', 'ogg']
const AUDIO_MAX_BYTES = 20 * 1024 * 1024

interface AudioPlayback {
  url: string
  loading: boolean
  error: string
  /** 请求序号：刷新 / 关闭后用于丢弃过期的异步结果，避免泄漏 blob URL */
  seq: number
}

/** 学生列表中的语音点评状态（按 review.id） */
const listAudio = reactive<Record<number, AudioPlayback>>({})
/** 批阅弹窗「已有批阅」中的语音点评状态（按 review.id） */
const dialogAudio = reactive<Record<number, AudioPlayback>>({})
/** 已选择但尚未上传的音频（按 review.id） */
const audioPicks = reactive<Record<number, File>>({})
const audioUploadingId = ref<number | null>(null)
let audioRequestSeq = 0

/** 释放并清空一组 blob 播放地址 */
function clearAudio(map: Record<number, AudioPlayback>) {
  for (const key of Object.keys(map)) {
    const item = map[Number(key)]
    if (item?.url) URL.revokeObjectURL(item.url)
    delete map[Number(key)]
  }
}

function clearAudioPicks() {
  for (const key of Object.keys(audioPicks)) {
    delete audioPicks[Number(key)]
  }
}

/** 用 axios 取回音频 blob 后再生成播放地址；失败时保留可重试的行内提示 */
function loadAudio(map: Record<number, AudioPlayback>, review: Review) {
  if (!review.hasAudio) return
  const existing = map[review.id]
  if (existing && (existing.loading || existing.url)) return

  const seq = ++audioRequestSeq
  map[review.id] = { url: '', loading: true, error: '', seq }
  fetchReviewAudioBlob(review.id)
    .then((blob) => {
      if (!blob || blob.size === 0) {
        throw new Error('empty audio')
      }
      const url = URL.createObjectURL(blob)
      const current = map[review.id]
      // 列表已刷新或弹窗已关闭：结果已过期，立即释放刚创建的 URL
      if (!current || current.seq !== seq) {
        URL.revokeObjectURL(url)
        return
      }
      current.url = url
      current.loading = false
      current.error = ''
    })
    .catch(() => {
      const current = map[review.id]
      if (!current || current.seq !== seq) return
      current.loading = false
      current.error = '语音点评加载失败，请稍后重试'
    })
}

function loadAudioForReviews(map: Record<number, AudioPlayback>, records: Review[]) {
  clearAudio(map)
  for (const review of records) {
    loadAudio(map, review)
  }
}

function retryAudio(map: Record<number, AudioPlayback>, review: Review) {
  const current = map[review.id]
  if (current?.url) URL.revokeObjectURL(current.url)
  delete map[review.id]
  loadAudio(map, review)
}

function onPlaybackError(map: Record<number, AudioPlayback>, reviewId: number) {
  const current = map[reviewId]
  if (!current || !current.url) return
  URL.revokeObjectURL(current.url)
  current.url = ''
  current.loading = false
  current.error = '音频无法播放，文件可能已损坏或格式不受浏览器支持'
}

/** 仅「可批阅」且是本人批阅的记录允许上传语音（后端同样会校验） */
function isOwnReview(review: Review) {
  return canReview.value && auth.user?.userId === review.teacherId
}

function audioExtensionOf(name: string) {
  const dot = name.lastIndexOf('.')
  return dot >= 0 ? name.slice(dot + 1).toLowerCase() : ''
}

function validateAudio(file: File): string | null {
  if (!AUDIO_EXTENSIONS.includes(audioExtensionOf(file.name))) {
    return '仅支持 WAV / MP3 / M4A / AAC / OGG 格式的音频文件'
  }
  if (file.size === 0) return '音频文件为空，请重新选择'
  if (file.size > AUDIO_MAX_BYTES) return '音频文件不能超过 20MB'
  return null
}

function handleAudioPick(review: Review, uploadFile: UploadFile) {
  const file = uploadFile.raw
  if (!file) return
  const invalid = validateAudio(file)
  if (invalid) {
    delete audioPicks[review.id]
    ElMessage.warning(invalid)
    return
  }
  audioPicks[review.id] = file
}

async function submitAudio(review: Review) {
  const file = audioPicks[review.id]
  if (!file) {
    ElMessage.warning('请先选择音频文件')
    return
  }
  const invalid = validateAudio(file)
  if (invalid) {
    ElMessage.warning(invalid)
    return
  }
  if (audioUploadingId.value !== null) return

  audioUploadingId.value = review.id
  try {
    await uploadReviewAudio(review.id, file)
    ElMessage.success('语音点评已上传')
    if (audioPicks[review.id] === file) {
      delete audioPicks[review.id]
    }
    await fetchTrialReviews()
  } catch {
    // 失败提示已由 http 拦截器统一给出，这里保留已选文件方便重试
  } finally {
    audioUploadingId.value = null
  }
}

let loadSeq = 0

async function loadData() {
  const seq = ++loadSeq
  loading.value = true
  try {
    if (canReview.value) {
      const result = await listTrials({
        pageNum: pageNum.value,
        pageSize: pageSize.value,
      })
      if (seq !== loadSeq) return
      rows.value = result.records
      total.value = result.total
    } else {
      const result = await listReviews({
        pageNum: pageNum.value,
        pageSize: pageSize.value,
      })
      if (seq !== loadSeq) return
      reviews.value = result.records
      total.value = result.total
      loadAudioForReviews(listAudio, result.records)
    }
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function search() {
  pageNum.value = 1
  void loadData()
}

async function fetchTrialReviews(): Promise<Review[]> {
  if (!currentTrial.value) return []
  const trialId = currentTrial.value.id
  const result = await listReviews({
    trialId,
    pageNum: 1,
    pageSize: 100,
  })
  // 请求期间弹窗已关闭或切换到其他试讲：只返回数据，不再写入播放状态
  if (!dialogVisible.value || currentTrial.value?.id !== trialId) {
    return result.records
  }
  trialReviews.value = result.records
  loadAudioForReviews(dialogAudio, result.records)
  return result.records
}

async function openReview(trial: Trial) {
  currentTrial.value = trial
  dialogVisible.value = true
  dialogLoading.value = true
  trialReviews.value = []
  clearAudio(dialogAudio)
  clearAudioPicks()
  form.score = trial.latestReviewScore ?? 80
  form.comment = ''
  form.boardScore = null
  form.boardComment = ''
  try {
    const records = await fetchTrialReviews()
    if (currentTrial.value?.id !== trial.id) return
    const mine = records.find((item) => item.teacherId === auth.user?.userId)
    if (mine) {
      form.score = mine.score
      form.comment = mine.comment ?? ''
      form.boardScore = mine.boardScore ?? null
      form.boardComment = mine.boardComment ?? ''
    }
  } finally {
    if (currentTrial.value?.id === trial.id) {
      dialogLoading.value = false
    }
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
      boardScore: form.boardScore,
      boardComment: form.boardComment.trim() || null,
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

// 关闭弹窗即释放语音 blob URL，避免内存泄漏
watch(dialogVisible, (visible) => {
  if (!visible) {
    clearAudio(dialogAudio)
    clearAudioPicks()
  }
})

onBeforeUnmount(() => {
  clearAudio(listAudio)
  clearAudio(dialogAudio)
  clearAudioPicks()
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
          <el-table-column label="点评" min-width="300">
            <template #default="{ row }">
              <div class="comment-cell">
                <span class="comment">{{ row.comment || '教师未填写文字点评' }}</span>
                <div v-if="row.boardScore != null" class="board-line">
                  <el-tag size="small" effect="plain">
                    板书字迹 {{ row.boardScore.toFixed(1) }} 分
                  </el-tag>
                  <span v-if="row.boardComment" class="board-comment">{{ row.boardComment }}</span>
                </div>
                <div v-if="row.hasAudio" class="audio-box">
                  <span class="audio-label">语音点评</span>
                  <div v-if="listAudio[row.id]?.loading" class="audio-status">加载中…</div>
                  <div v-else-if="listAudio[row.id]?.error" class="audio-status error">
                    {{ listAudio[row.id]?.error }}
                    <el-button link type="primary" size="small" @click="retryAudio(listAudio, row)">
                      重试
                    </el-button>
                  </div>
                  <audio
                    v-else-if="listAudio[row.id]?.url"
                    :src="listAudio[row.id]?.url"
                    class="audio-player"
                    controls
                    preload="metadata"
                    @error="onPlaybackError(listAudio, row.id)"
                  />
                  <div v-else class="audio-status">加载中…</div>
                </div>
              </div>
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
          <el-form-item label="板书字迹">
            <el-input-number v-model="form.boardScore" :min="0" :max="100" :precision="1" />
            <el-button v-if="form.boardScore != null" link type="primary" @click="form.boardScore = null">
              不评
            </el-button>
            <span class="unit">分（0~100，可留空：板书字迹工整度只能由教师判定）</span>
          </el-form-item>
          <el-form-item label="板书评语">
            <el-input
              v-model="form.boardComment"
              type="textarea"
              :rows="2"
              maxlength="500"
              show-word-limit
              placeholder="板书结构是否清晰、字迹是否工整（可留空）"
            />
          </el-form-item>
        </el-form>

        <section v-if="trialReviews.length" class="existing-reviews">
          <h3>已有批阅</h3>
          <div v-for="item in trialReviews" :key="item.id" class="existing-item">
            <div class="existing-head">
              <strong>{{ item.teacherName }}</strong>
              <span>{{ item.createdAt }}</span>
              <el-tag size="small" type="success">{{ item.score.toFixed(1) }} 分</el-tag>
            </div>
            <p>{{ item.comment || '未填写文字点评' }}</p>
            <div v-if="item.boardScore != null" class="board-line">
              <el-tag size="small" effect="plain">
                板书字迹 {{ item.boardScore.toFixed(1) }} 分
              </el-tag>
              <span v-if="item.boardComment" class="board-comment">{{ item.boardComment }}</span>
            </div>

            <div v-if="item.hasAudio" class="audio-box">
              <span class="audio-label">语音点评</span>
              <div v-if="dialogAudio[item.id]?.loading" class="audio-status">加载中…</div>
              <div v-else-if="dialogAudio[item.id]?.error" class="audio-status error">
                {{ dialogAudio[item.id]?.error }}
                <el-button link type="primary" size="small" @click="retryAudio(dialogAudio, item)">
                  重试
                </el-button>
              </div>
              <audio
                v-else-if="dialogAudio[item.id]?.url"
                :src="dialogAudio[item.id]?.url"
                class="audio-player"
                controls
                preload="metadata"
                @error="onPlaybackError(dialogAudio, item.id)"
              />
              <div v-else class="audio-status">加载中…</div>
            </div>

            <div v-if="isOwnReview(item)" class="audio-upload">
              <el-upload
                :auto-upload="false"
                :show-file-list="false"
                :accept="AUDIO_ACCEPT"
                :disabled="audioUploadingId === item.id"
                :on-change="(file) => handleAudioPick(item, file)"
              >
                <el-button size="small">
                  {{ audioPicks[item.id] ? '重新选择' : '选择音频' }}
                </el-button>
              </el-upload>
              <span class="picked-name">{{ audioPicks[item.id]?.name || '未选择音频文件' }}</span>
              <el-button
                size="small"
                type="primary"
                :loading="audioUploadingId === item.id"
                :disabled="
                  !audioPicks[item.id] ||
                  (audioUploadingId !== null && audioUploadingId !== item.id)
                "
                @click="submitAudio(item)"
              >
                上传语音点评
              </el-button>
            </div>
            <p v-if="isOwnReview(item)" class="audio-hint">
              支持 WAV / MP3 / M4A / AAC / OGG，单个文件不超过 20MB；重新上传会覆盖该条已有语音。
            </p>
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

.comment-cell {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.board-line {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.board-comment {
  font-size: 12px;
  line-height: 1.6;
  color: #6a8095;
}

.audio-box {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px 8px;
  background: #f7fafc;
  border: 1px solid #eef3f8;
  border-radius: 8px;
}

.audio-box .audio-label {
  font-size: 11px;
  font-weight: 600;
  color: #2f7d7d;
}

.audio-player {
  width: 100%;
  height: 36px;
}

.audio-status {
  display: flex;
  gap: 6px;
  align-items: center;
  font-size: 12px;
  color: #8aa0b3;
}

.audio-status.error {
  color: #c45656;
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

.existing-head {
  display: flex;
  gap: 10px;
  align-items: center;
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

.existing-item .audio-box {
  margin-top: 8px;
}

.audio-upload {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 8px;
}

.existing-item .picked-name {
  max-width: 180px;
  overflow: hidden;
  font-size: 12px;
  color: #7d93a8;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.existing-item .audio-hint {
  margin: 6px 0 0;
  font-size: 11px;
  line-height: 1.6;
  color: #9aacbc;
}
</style>
