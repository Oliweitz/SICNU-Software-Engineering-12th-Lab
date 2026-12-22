<script setup lang="ts">
/* 页面导读（试讲列表与音视频维护）：
 * - 列表：loadRows()；
 * - 音视频抽屉：openMedia() → loadMediaDetail()（试讲详情 + 当前 ASR 任务）→ loadMediaBlob()；
 * - 上传：uploadMedia() 调 /trials/{id}/media；
 * - 重评：有音频走 startAsrTask() + pollCurrentAsr() 异步链路；只有视频才走同步 reEvaluateTrial()；
 * - 轮询用 AbortController 在关闭抽屉/切换试讲/卸载时取消；Blob URL 在关闭或更换时 revoke。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type UploadFile } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import {
  fetchTrialMediaBlob,
  getAsrTask,
  getReport,
  getTrial,
  listTrials,
  reEvaluateTrial,
  startAsrTask,
  uploadTrialMedia,
  type AsrTask,
  type Trial,
  type TrialMedia,
  type TrialMediaKind,
} from '../api/trial'
import {
  asrTaskStatusText,
  isAsrTaskActive,
  pollAsrTask as waitForAsrTask,
} from '../utils/asrTask'

const router = useRouter()
const auth = useAuthStore()
const isStudent = computed(() => (auth.user?.roles ?? []).includes('STUDENT'))

const loading = ref(false)
const rows = ref<Trial[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const status = ref('')

const mediaDrawerVisible = ref(false)
const mediaTrial = ref<Trial | null>(null)
const mediaLoading = ref(false)
const mediaError = ref('')
const audioAvailable = ref(false)
const videoAvailable = ref(false)
const audioMedia = ref<TrialMedia | null>(null)
const videoMedia = ref<TrialMedia | null>(null)
const audioUrl = ref('')
const videoUrl = ref('')
const audioPlayerError = ref(false)
const videoPlayerError = ref(false)
const selectedAudio = ref<File | null>(null)
const selectedVideo = ref<File | null>(null)
const audioUploading = ref(false)
const videoUploading = ref(false)
const reEvaluating = ref(false)
const reEvaluatedScore = ref<number | null>(null)
const asrTask = ref<AsrTask | null>(null)
const asrActive = computed(() => isAsrTaskActive(asrTask.value))
let asrAbort: AbortController | null = null

const AUDIO_EXTENSIONS = ['wav', 'mp3', 'm4a', 'aac', 'ogg']
const VIDEO_EXTENSIONS = ['mp4', 'webm', 'mov', 'mkv']
const AUDIO_MAX_BYTES = 20 * 1024 * 1024
const VIDEO_MAX_BYTES = 200 * 1024 * 1024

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

/** 仅学生本人可维护音视频：列表沿用角色 + 权限 + 本人校验 */
function isOwnTrial(row: Trial) {
  return (
    isStudent.value &&
    auth.hasPermission('trial:submit') &&
    row.studentId === auth.user?.userId
  )
}

function formatSize(bytes: number) {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${bytes} B`
}

function fileExtension(name: string) {
  const index = name.lastIndexOf('.')
  return index >= 0 ? name.slice(index + 1).toLowerCase() : ''
}

function validateMediaFile(file: File, kind: TrialMediaKind): string | null {
  const extensions = kind === 'audio' ? AUDIO_EXTENSIONS : VIDEO_EXTENSIONS
  const maxBytes = kind === 'audio' ? AUDIO_MAX_BYTES : VIDEO_MAX_BYTES
  const label = kind === 'audio' ? '音频' : '视频'
  if (!extensions.includes(fileExtension(file.name))) {
    return `${label}仅支持 ${extensions.join(' / ')} 格式`
  }
  if (file.size > maxBytes) {
    return `${label}不能超过 ${formatSize(maxBytes)}`
  }
  return null
}

function errorText(error: unknown, fallback: string): string {
  const data = (error as { response?: { data?: { message?: unknown } } })?.response?.data
  const responseMessage = data?.message
  if (typeof responseMessage === 'string' && responseMessage.trim()) return responseMessage
  // 拦截器对 HTTP 200 + code≠0 的业务错误会以 Error(message) 抛出
  const message = error instanceof Error ? error.message : ''
  if (message && message !== '请求失败' && message !== 'Network Error') return message
  return fallback
}

function onSelectAudio(file: UploadFile) {
  const raw = file.raw
  if (!raw) return
  const error = validateMediaFile(raw, 'audio')
  if (error) {
    selectedAudio.value = null
    ElMessage.warning(error)
    return
  }
  selectedAudio.value = raw
}

function onSelectVideo(file: UploadFile) {
  const raw = file.raw
  if (!raw) return
  const error = validateMediaFile(raw, 'video')
  if (error) {
    selectedVideo.value = null
    ElMessage.warning(error)
    return
  }
  selectedVideo.value = raw
}

function releaseMediaUrls() {
  if (audioUrl.value) {
    URL.revokeObjectURL(audioUrl.value)
    audioUrl.value = ''
  }
  if (videoUrl.value) {
    URL.revokeObjectURL(videoUrl.value)
    videoUrl.value = ''
  }
}

function stopAsrPolling() {
  asrAbort?.abort()
  asrAbort = null
}

function resetMediaState() {
  stopAsrPolling()
  releaseMediaUrls()
  audioAvailable.value = false
  videoAvailable.value = false
  audioMedia.value = null
  videoMedia.value = null
  audioPlayerError.value = false
  videoPlayerError.value = false
  selectedAudio.value = null
  selectedVideo.value = null
  mediaError.value = ''
  reEvaluatedScore.value = null
  asrTask.value = null
}

function openMedia(row: Trial) {
  resetMediaState()
  mediaTrial.value = row
  mediaDrawerVisible.value = true
  void loadMediaDetail()
}

async function loadMediaDetail() {
  const trial = mediaTrial.value
  if (!trial) return
  mediaLoading.value = true
  mediaError.value = ''
  try {
    const [detail, latestAsrTask] = await Promise.all([
      getTrial(trial.id),
      // ASR 是增强能力；老库未执行 V22 时不影响已有媒体详情与上传。
      getAsrTask(trial.id).catch(() => null),
    ])
    if (mediaTrial.value?.id !== trial.id) return
    // 兼容后端将字段放在 data 顶层或 trial 内的两种返回形态
    audioAvailable.value = detail.audioAvailable === true || detail.trial.audioAvailable === true
    videoAvailable.value = detail.videoAvailable === true || detail.trial.videoAvailable === true
    asrTask.value = latestAsrTask
    if (isAsrTaskActive(latestAsrTask)) void pollCurrentAsr(latestAsrTask, false)
    if (audioAvailable.value) void loadMediaBlob('audio')
    if (videoAvailable.value) void loadMediaBlob('video')
  } catch (error) {
    mediaError.value = errorText(error, '试讲详情加载失败，可直接选择文件上传')
  } finally {
    mediaLoading.value = false
  }
}

async function loadMediaBlob(kind: TrialMediaKind) {
  const trial = mediaTrial.value
  if (!trial) return
  try {
    const blob = await fetchTrialMediaBlob(trial.id, kind)
    if (mediaTrial.value?.id !== trial.id) return
    const url = URL.createObjectURL(blob)
    if (kind === 'audio') {
      if (audioUrl.value) URL.revokeObjectURL(audioUrl.value)
      audioUrl.value = url
      audioPlayerError.value = false
    } else {
      if (videoUrl.value) URL.revokeObjectURL(videoUrl.value)
      videoUrl.value = url
      videoPlayerError.value = false
    }
  } catch {
    if (kind === 'audio') audioPlayerError.value = true
    else videoPlayerError.value = true
  }
}

async function uploadMedia(kind: TrialMediaKind) {
  const trial = mediaTrial.value
  const file = kind === 'audio' ? selectedAudio.value : selectedVideo.value
  if (!trial || !file) return
  if (kind === 'audio') audioUploading.value = true
  else videoUploading.value = true
  mediaError.value = ''
  try {
    const media = await uploadTrialMedia(trial.id, kind, file)
    if (kind === 'audio') {
      stopAsrPolling()
      asrTask.value = null
      reEvaluatedScore.value = null
      audioMedia.value = media
      audioAvailable.value = true
      audioPlayerError.value = false
      selectedAudio.value = null
    } else {
      videoMedia.value = media
      videoAvailable.value = true
      videoPlayerError.value = false
      selectedVideo.value = null
    }
    ElMessage.success(kind === 'audio' ? '音频上传成功' : '视频上传成功')
    await loadMediaBlob(kind)
  } catch (error) {
    mediaError.value = errorText(
      error,
      kind === 'audio' ? '音频上传失败，请稍后重试' : '视频上传失败，请稍后重试',
    )
  } finally {
    if (kind === 'audio') audioUploading.value = false
    else videoUploading.value = false
  }
}

/** 抽屉内观察任务；explicit=true 表示用户本次点击触发，结束后给出明确反馈。 */
async function pollCurrentAsr(initialTask: AsrTask, explicit: boolean) {
  const trialId = initialTask.trialId
  stopAsrPolling()
  const controller = new AbortController()
  asrAbort = controller
  try {
    const finished = await waitForAsrTask(
      initialTask,
      (task) => {
        if (mediaTrial.value?.id === trialId) asrTask.value = task
      },
      controller.signal,
    )
    if (controller.signal.aborted || mediaTrial.value?.id !== trialId) return
    if (finished.status === 'FAILED') {
      mediaError.value = finished.errorMessage || '语音识别失败，请重试'
      if (explicit) ElMessage.warning('语音识别失败，可修改音频后重试')
      return
    }
    const latestReport = await getReport(trialId)
    if (mediaTrial.value?.id !== trialId) return
    reEvaluatedScore.value = latestReport.totalScore
    mediaError.value = ''
    if (explicit) {
      ElMessage.success(`语音识别与重新评测完成，总分 ${latestReport.totalScore.toFixed(1)}`)
    }
    await loadRows().catch(() => undefined)
  } catch (error) {
    if (controller.signal.aborted || mediaTrial.value?.id !== trialId) return
    mediaError.value = errorText(error, '语音识别状态查询失败，请稍后重试')
  }
}

async function reEvaluate() {
  const trial = mediaTrial.value
  if (!trial) return
  reEvaluating.value = true
  mediaError.value = ''
  try {
    if (audioAvailable.value) {
      stopAsrPolling()
      const task = await startAsrTask(trial.id)
      asrTask.value = task
      if (isAsrTaskActive(task)) ElMessage.info('语音识别已转入后台，正在等待处理结果')
      await pollCurrentAsr(task, true)
    } else {
      const report = await reEvaluateTrial(trial.id)
      reEvaluatedScore.value = report.totalScore
      ElMessage.success(`已按视频重新评测，总分 ${report.totalScore.toFixed(1)}`)
      await loadRows().catch(() => undefined)
    }
  } catch (error) {
    mediaError.value = errorText(error, '操作失败，请确认语音识别服务已启动')
  } finally {
    reEvaluating.value = false
  }
}

function viewMediaReport() {
  if (!mediaTrial.value) return
  const trialId = mediaTrial.value.id
  mediaDrawerVisible.value = false
  router.push(`/reports/${trialId}`)
}

function onMediaDrawerClosed() {
  // 关闭动画结束前又打开了另一个试讲时，不要清掉新状态
  if (mediaDrawerVisible.value) return
  resetMediaState()
  mediaTrial.value = null
  mediaLoading.value = false
}

onBeforeUnmount(() => {
  stopAsrPolling()
  releaseMediaUrls()
})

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
          <el-table-column label="操作" width="240" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="goReport(row)">查看报告</el-button>
              <el-button link type="success" @click="goClassroom(row)">虚拟课堂</el-button>
              <el-button v-if="isOwnTrial(row)" link type="warning" @click="openMedia(row)">
                音视频
              </el-button>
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

    <el-drawer
      v-model="mediaDrawerVisible"
      title="音视频上传与重新评测"
      size="640px"
      :close-on-click-modal="false"
      @closed="onMediaDrawerClosed"
    >
      <div v-loading="mediaLoading" class="media-drawer">
        <template v-if="mediaTrial">
          <div class="media-trial">
            <strong>{{ mediaTrial.taskTitle || '试讲记录' }}</strong>
            <span class="mono">{{ mediaTrial.createdAt }}</span>
          </div>

          <el-alert
            v-if="mediaError"
            type="error"
            :closable="false"
            show-icon
            class="media-alert"
            :title="mediaError"
          />

          <section class="media-section">
            <div class="media-section-head">
              <h3>音频</h3>
              <el-tag :type="audioAvailable ? 'success' : 'info'" size="small" effect="plain">
                {{ audioAvailable ? '已上传' : '未上传' }}
              </el-tag>
            </div>
            <p class="media-hint">支持 wav / mp3 / m4a / aac / ogg，单个不超过 20 MB。</p>
            <div class="media-picker">
              <el-upload
                :auto-upload="false"
                :show-file-list="false"
                :disabled="audioUploading"
                accept=".wav,.mp3,.m4a,.aac,.ogg"
                :on-change="onSelectAudio"
              >
                <el-button :disabled="audioUploading">选择音频</el-button>
              </el-upload>
              <span class="picked-file">
                {{
                  selectedAudio
                    ? `${selectedAudio.name}（${formatSize(selectedAudio.size)}）`
                    : '未选择文件'
                }}
              </span>
              <el-button
                type="primary"
                :loading="audioUploading"
                :disabled="!selectedAudio || audioUploading"
                @click="uploadMedia('audio')"
              >
                上传
              </el-button>
            </div>
            <div v-if="audioAvailable" class="media-player">
              <audio
                v-if="audioUrl"
                :src="audioUrl"
                aria-label="试讲音频"
                controls
                preload="metadata"
              ></audio>
              <p v-else class="media-hint">
                {{
                  audioPlayerError
                    ? '音频播放器加载失败，请重新上传或稍后重试。'
                    : '正在加载音频…'
                }}
              </p>
              <p class="media-meta">
                {{
                  audioMedia
                    ? `${audioMedia.fileName} · ${formatSize(audioMedia.sizeBytes)}`
                    : '已有音频'
                }}
              </p>
            </div>
          </section>

          <section class="media-section">
            <div class="media-section-head">
              <h3>视频</h3>
              <el-tag :type="videoAvailable ? 'success' : 'info'" size="small" effect="plain">
                {{ videoAvailable ? '已上传' : '未上传' }}
              </el-tag>
            </div>
            <p class="media-hint">支持 mp4 / webm / mov / mkv，单个不超过 200 MB。</p>
            <div class="media-picker">
              <el-upload
                :auto-upload="false"
                :show-file-list="false"
                :disabled="videoUploading"
                accept=".mp4,.webm,.mov,.mkv"
                :on-change="onSelectVideo"
              >
                <el-button :disabled="videoUploading">选择视频</el-button>
              </el-upload>
              <span class="picked-file">
                {{
                  selectedVideo
                    ? `${selectedVideo.name}（${formatSize(selectedVideo.size)}）`
                    : '未选择文件'
                }}
              </span>
              <el-button
                type="primary"
                :loading="videoUploading"
                :disabled="!selectedVideo || videoUploading"
                @click="uploadMedia('video')"
              >
                上传
              </el-button>
            </div>
            <div v-if="videoAvailable" class="media-player">
              <video
                v-if="videoUrl"
                :src="videoUrl"
                aria-label="试讲视频"
                controls
                preload="metadata"
              ></video>
              <p v-else class="media-hint">
                {{
                  videoPlayerError
                    ? '视频播放器加载失败，请重新上传或稍后重试。'
                    : '正在加载视频…'
                }}
              </p>
              <p class="media-meta">
                {{
                  videoMedia
                    ? `${videoMedia.fileName} · ${formatSize(videoMedia.sizeBytes)}`
                    : '已有视频'
                }}
              </p>
            </div>
          </section>

          <el-divider />

          <section class="media-section">
            <div class="media-section-head">
              <h3>重新评测</h3>
              <el-tag type="warning" size="small" effect="plain">ASR</el-tag>
            </div>
            <p class="media-hint">
              有音频时先异步完成语音识别，再由后端自动刷新完整报告；仅上传视频时直接重评测。非 WAV 音频会等待 FFmpeg 转码。
            </p>
            <el-alert
              v-if="asrTask"
              :type="asrTask.status === 'FAILED' ? 'error' : asrTask.status === 'SUCCEEDED' ? 'success' : 'info'"
              :closable="false"
              show-icon
              class="media-alert"
              :title="`语音识别：${asrTaskStatusText(asrTask)}${asrTask.errorMessage ? ` · ${asrTask.errorMessage}` : ''}`"
            />
            <el-alert
              v-if="reEvaluatedScore != null"
              type="success"
              :closable="false"
              show-icon
              class="media-alert"
            >
              <template #title>重新评测完成，总分 {{ reEvaluatedScore.toFixed(1) }}</template>
              <el-button link type="primary" @click="viewMediaReport">查看最新报告</el-button>
            </el-alert>
            <el-button
              type="primary"
              :loading="reEvaluating"
              :disabled="asrActive"
              @click="reEvaluate"
            >
              {{
                audioAvailable
                  ? asrTask?.status === 'FAILED'
                    ? '重试语音识别并重评测'
                    : asrActive
                      ? '语音识别处理中'
                      : '开始语音识别并重评测'
                  : '重新评测视频'
              }}
            </el-button>
          </section>
        </template>
      </div>
    </el-drawer>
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

.media-drawer {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 160px;
}

.media-trial {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
  justify-content: space-between;
}

.media-trial strong {
  font-size: 14px;
  color: #1f3a52;
}

.media-alert {
  margin-bottom: 10px;
}

.media-section {
  padding: 16px;
  background: #fbfdff;
  border: 1px solid #e6eef5;
  border-radius: 12px;
}

.media-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.media-section-head h3 {
  margin: 0;
  font-size: 15px;
  color: #1f3a52;
}

.media-hint {
  margin: 0 0 10px;
  font-size: 12px;
  line-height: 1.7;
  color: #8aa0b3;
}

.media-picker {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.picked-file {
  flex: 1;
  min-width: 160px;
  overflow-wrap: anywhere;
  font-size: 12px;
  color: #4a647b;
}

.media-player {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 12px;
}

.media-player audio,
.media-player video {
  width: 100%;
  border-radius: 8px;
}

.media-player video {
  max-height: 280px;
  object-fit: contain;
  background: #000;
}

.media-meta {
  margin: 0;
  font-size: 12px;
  color: #4a647b;
  overflow-wrap: anywhere;
}
</style>
