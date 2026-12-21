<script setup lang="ts">
/* 页面导读（评测报告）：
 * - 初次加载：loadReport() 取报告 → loadLive() 可选直播 → 批阅与语音 → 渲染雷达图 → 加载媒体 Blob；
 * - ASR 异步：loadAsrState() 恢复当前任务，observeAsrTask() 轮询，成功后 refreshReportAfterAsr() 刷新；
 *   轮询条件、超时和 AbortSignal 处理在 src/utils/asrTask.ts；
 * - 教姿教态：analyzePosture() 用浏览器 MediaPipe 抽帧并提交，后端重评后刷新报告；
 *   浏览器抽帧模型与关键点口径在 src/utils/poseVideo.ts；
 * - 直播：loadLive() → setupLivePlayer()；Safari 原生 HLS，其他浏览器用 hls.js；失败时提示并回放；
 * - 语音点评和媒体需要 Authorization，因此都以 Blob URL 播放；卸载时统一 revoke，并中止 ASR 轮询。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type InputInstance } from 'element-plus'
import * as echarts from 'echarts'
import Hls from 'hls.js'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import {
  fetchLiveRecordingBlob,
  fetchTrialMediaBlob,
  getAsrTask,
  getReport,
  getTrialLive,
  reEvaluateTrial,
  startAsrTask,
  submitPostureFrames,
  uploadTrialMedia,
  type AsrTask,
  type IssueItem,
  type LiveStream,
  type Report,
  type SentenceFeedback,
} from '../api/trial'
import {
  asrTaskStatusText,
  isAsrTaskActive,
  pollAsrTask as waitForAsrTask,
} from '../utils/asrTask'
import { listReviews, fetchReviewAudioBlob, type Review } from '../api/review'
import { extractPoseFramesFromVideo } from '../utils/poseVideo'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const report = ref<Report | null>(null)
const reviews = ref<Review[]>([])
const reviewAudioUrls = ref<Record<number, string>>({})
const loading = ref(false)
const mediaLoading = ref(false)
const audioSrc = ref('')
const videoSrc = ref('')
const boardSrc = ref('')
const boardUploading = ref(false)
const boardInputRef = ref<HTMLInputElement | null>(null)
const asrTask = ref<AsrTask | null>(null)
const asrActionLoading = ref(false)
const asrPollError = ref('')
const asrActive = computed(() => isAsrTaskActive(asrTask.value))
let asrAbort: AbortController | null = null
const chartRef = ref<HTMLDivElement | null>(null)
let chart: echarts.ECharts | null = null

const live = ref<LiveStream | null>(null)
const liveFailed = ref(false)
const liveRefreshing = ref(false)
const livePlayError = ref('')
const liveVideoRef = ref<HTMLVideoElement | null>(null)
const liveRecordingSrc = ref('')
const hlsInputRef = ref<InputInstance>()
const rtmpInputRef = ref<InputInstance>()
const copyHints = reactive<Record<'hls' | 'rtmp', string>>({ hls: '', rtmp: '' })
let hlsInstance: Hls | null = null

/** 浏览器是否支持原生 HLS（Safari/iOS 返回 maybe/probably，Chrome 返回空串） */
const nativeHlsSupported = (() => {
  if (typeof document === 'undefined') return false
  try {
    return document.createElement('video').canPlayType('application/vnd.apple.mpegurl') !== ''
  } catch {
    return false
  }
})()

/** 非 Safari 浏览器用 hls.js 播放 HLS（Chrome / Edge / Firefox） */
const hlsJsSupported = typeof Hls !== 'undefined' && Hls.isSupported()

/** 视频姿态关键点分析（教姿教态客观分析，需求 4.3）状态 */
const postureAnalyzing = ref(false)
const postureProgress = reactive({ done: 0, total: 0 })

const dimensionLabels: Record<string, string> = {
  content: '教学内容',
  expression: '教学表达',
  posture: '教姿教态',
  interaction: '课堂互动',
  board: '板书呈现',
  time: '时间管理',
}

const evaluatorLabels: Record<string, string> = {
  RULE: '规则评测',
  ASR: '语音识别',
  POSTURE: '姿态识别',
  LLM: '大模型',
  HYBRID: '混合评测',
}

function evaluatorLabel(type?: string) {
  return type ? (evaluatorLabels[type] ?? type) : '—'
}

const groupedIssues = computed(() => {
  const groups = new Map<string, IssueItem[]>()
  for (const issue of report.value?.issues ?? []) {
    const list = groups.get(issue.dimension)
    if (list) list.push(issue)
    else groups.set(issue.dimension, [issue])
  }
  return Array.from(groups, ([dimension, items]) => ({
    dimension,
    label: dimensionLabels[dimension] ?? dimension,
    items,
  }))
})

const scoreLevel = computed(() => {
  const score = report.value?.totalScore ?? 0
  if (score >= 85) return { label: '优秀', type: 'success' as const }
  if (score >= 70) return { label: '良好', type: 'primary' as const }
  if (score >= 60) return { label: '合格', type: 'warning' as const }
  return { label: '待提升', type: 'danger' as const }
})

async function loadReport() {
  loading.value = true
  try {
    report.value = await getReport(Number(route.params.trialId))
    // 直播是可选增强：独立加载，不阻塞报告主体，失败时静默降级
    void loadLive()
    const result = await listReviews({
      trialId: Number(route.params.trialId),
      pageNum: 1,
      pageSize: 100,
    })
    reviews.value = result.records
    void loadReviewAudios(result.records)
    await nextTick()
    renderChart()
    await loadMedia()
  } finally {
    loading.value = false
  }
}

function stopAsrPolling() {
  asrAbort?.abort()
  asrAbort = null
}

/** 报告页进入时恢复当前音频任务；进行中的任务继续在后台轮询。 */
async function loadAsrState() {
  const trialId = Number(route.params.trialId)
  try {
    const latest = await getAsrTask(trialId)
    if (Number(route.params.trialId) !== trialId) return
    asrTask.value = latest
    asrPollError.value = ''
    if (isAsrTaskActive(latest)) void observeAsrTask(latest)
  } catch (error) {
    asrPollError.value = error instanceof Error ? error.message : '语音识别状态加载失败'
  }
}

async function refreshReportAfterAsr(trialId: number) {
  report.value = await getReport(trialId)
  await nextTick()
  renderChart()
  await loadMedia()
}

async function observeAsrTask(initialTask: AsrTask) {
  const trialId = initialTask.trialId
  stopAsrPolling()
  const controller = new AbortController()
  asrAbort = controller
  try {
    const finished = await waitForAsrTask(
      initialTask,
      (task) => {
        if (Number(route.params.trialId) === trialId) asrTask.value = task
      },
      controller.signal,
    )
    if (controller.signal.aborted || Number(route.params.trialId) !== trialId) return
    asrPollError.value = ''
    if (finished.status === 'SUCCEEDED') {
      await refreshReportAfterAsr(trialId)
      ElMessage.success('语音识别完成，评测报告已更新')
    }
  } catch (error) {
    if (controller.signal.aborted || Number(route.params.trialId) !== trialId) return
    asrPollError.value = error instanceof Error ? error.message : '语音识别状态查询失败'
  }
}

async function startOrRetryAsr() {
  const current = report.value
  if (!current || !canEditMedia.value) return
  asrActionLoading.value = true
  asrPollError.value = ''
  try {
    const task = await startAsrTask(current.trialId)
    asrTask.value = task
    if (isAsrTaskActive(task)) ElMessage.info('语音识别正在后台处理，完成后报告会自动更新')
    await observeAsrTask(task)
  } catch (error) {
    if (error instanceof Error && error.name === 'AbortError') return
    ElMessage.error(error instanceof Error ? error.message : '语音识别启动失败')
  } finally {
    asrActionLoading.value = false
  }
}

/** 教师语音点评需要带令牌取回 blob 再播放 */
async function loadReviewAudios(list: Review[]) {
  for (const review of list) {
    if (!review.hasAudio || reviewAudioUrls.value[review.id]) continue
    try {
      const blob = await fetchReviewAudioBlob(review.id)
      if (blob.size > 0) {
        reviewAudioUrls.value[review.id] = URL.createObjectURL(blob)
      }
    } catch {
      // 单条语音点评加载失败不影响报告主体
    }
  }
}

function revokeReviewAudios() {
  for (const url of Object.values(reviewAudioUrls.value)) {
    URL.revokeObjectURL(url)
  }
  reviewAudioUrls.value = {}
}

async function loadLive(refresh = false) {
  liveRefreshing.value = refresh
  if (!refresh) liveFailed.value = false
  try {
    live.value = await getTrialLive(Number(route.params.trialId))
    liveFailed.value = false
    await setupLivePlayer()
    await loadLiveRecording()
  } catch {
    if (refresh) {
      ElMessage.warning('刷新直播状态失败，请稍后重试')
    } else {
      // 接口 404/403 或网络异常：不报错、不影响报告主体，只显示一行灰色提示
      live.value = null
      liveFailed.value = true
      teardownLivePlayer()
    }
  } finally {
    liveRefreshing.value = false
  }
}

/** 接入 HLS 播放器：Safari 原生 HLS；Chrome/Edge/Firefox 用 hls.js */
async function setupLivePlayer() {
  teardownLivePlayer()
  const current = live.value
  if (!current?.available || !current.hlsUrl) return
  await nextTick()
  const video = liveVideoRef.value
  if (!video) return
  if (nativeHlsSupported) {
    video.src = current.hlsUrl
    return
  }
  if (Hls.isSupported()) {
    const hls = new Hls({ lowLatencyMode: true, liveSyncDurationCount: 2 })
    hls.on(Hls.Events.ERROR, (_event, data) => {
      if (data.fatal) {
        livePlayError.value =
          '直播流连接失败：可能尚未开播或学生已下播。推流后点击「刷新状态」，或改用回放与文字点评。'
        hls.destroy()
        if (hlsInstance === hls) hlsInstance = null
      }
    })
    hls.loadSource(current.hlsUrl)
    hls.attachMedia(video)
    hlsInstance = hls
    return
  }
  livePlayError.value =
    '当前浏览器不支持 HLS 播放，请复制观看地址用 Safari / VLC 打开，或改用回放与文字点评。'
}

function teardownLivePlayer() {
  if (hlsInstance) {
    hlsInstance.destroy()
    hlsInstance = null
  }
  const video = liveVideoRef.value
  if (video) {
    video.removeAttribute('src')
    try {
      video.load()
    } catch {
      // 忽略卸载时的解码器异常
    }
  }
  if (liveRecordingSrc.value) {
    URL.revokeObjectURL(liveRecordingSrc.value)
    liveRecordingSrc.value = ''
  }
  livePlayError.value = ''
}

/** 拉取直播录制回放（SRS DVR 归档），需要 Authorization 头所以转 blob URL */
async function loadLiveRecording() {
  if (!live.value?.recordingUrl) return
  try {
    const blob = await fetchLiveRecordingBlob(Number(route.params.trialId))
    if (blob.size > 0) {
      if (liveRecordingSrc.value) URL.revokeObjectURL(liveRecordingSrc.value)
      liveRecordingSrc.value = URL.createObjectURL(blob)
    }
  } catch {
    // 直播回放加载失败不影响直播观摩与报告主体
  }
}

async function copyLiveUrl(target: 'hls' | 'rtmp', url: string | null) {
  if (!url) return
  copyHints[target] = ''
  try {
    if (!navigator.clipboard?.writeText) {
      throw new Error('clipboard unavailable')
    }
    await navigator.clipboard.writeText(url)
    ElMessage.success(target === 'hls' ? '观看地址已复制' : '推流地址已复制')
  } catch {
    // 非安全上下文或用户拒绝授权时，降级为选中文本并提示手动复制
    const input = target === 'hls' ? hlsInputRef.value : rtmpInputRef.value
    input?.select()
    copyHints[target] = '复制失败，已选中地址，请按 Ctrl+C 手动复制'
  }
}

async function loadMedia() {
  const current = report.value
  if (!current) return
  revokeMedia()
  mediaLoading.value = true
  try {
    if (current.audioUrl) {
      try {
        audioSrc.value = URL.createObjectURL(
          await fetchTrialMediaBlob(current.trialId, 'audio'),
        )
      } catch {
        // 文件缺失或权限不足时静默降级，不阻塞报告展示
      }
    }
    if (current.videoUrl) {
      try {
        videoSrc.value = URL.createObjectURL(
          await fetchTrialMediaBlob(current.trialId, 'video'),
        )
      } catch {
        // 同上
      }
    }
    if (current.boardUrl) {
      try {
        boardSrc.value = URL.createObjectURL(
          await fetchTrialMediaBlob(current.trialId, 'board'),
        )
      } catch {
        // 板书截图读取失败不影响其它内容
      }
    }
  } finally {
    mediaLoading.value = false
  }
}

function revokeMedia() {
  if (audioSrc.value) URL.revokeObjectURL(audioSrc.value)
  if (videoSrc.value) URL.revokeObjectURL(videoSrc.value)
  if (boardSrc.value) URL.revokeObjectURL(boardSrc.value)
  audioSrc.value = ''
  videoSrc.value = ''
  boardSrc.value = ''
}

/** 只有试讲本人或管理员可以补传板书并触发重评测 */
const canEditMedia = computed(() => {
  const current = report.value
  if (!current || !auth.user) return false
  return (
    auth.user.userId === current.studentId ||
    (auth.user.roles ?? []).includes('ADMIN')
  )
})

const boardMetricsText = computed(() => {
  const analysis = report.value?.boardAnalysis
  if (!analysis?.score) return ''
  const ink = analysis.inkRatio != null ? (analysis.inkRatio * 100).toFixed(1) : '—'
  return `整洁度 ${analysis.score} 分 · 清晰度 ${analysis.sharpScore ?? '—'} · 墨迹 ${ink}% · 行整齐度 ${analysis.alignScore ?? '—'}`
})

async function uploadBoard(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  const current = report.value
  if (!file || !current) return
  if (!/\.(png|jpe?g)$/i.test(file.name)) {
    ElMessage.warning('板书截图仅支持 PNG / JPG')
    return
  }
  boardUploading.value = true
  try {
    await uploadTrialMedia(current.trialId, 'board', file)
    ElMessage.success('板书截图已上传，正在重新评测…')
    report.value = await reEvaluateTrial(current.trialId)
    await nextTick()
    renderChart()
    await loadMedia()
    ElMessage.success('板书整洁度已纳入板书呈现维度')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '板书截图上传或重评测失败')
  } finally {
    boardUploading.value = false
  }
}

/**
 * 用浏览器 MediaPipe Pose 对已上传的试讲视频抽帧提取关键点，上报后端并重新评测。
 * 后端把帧序列存入 trial.pose_frames_json，由 PostureEvaluator 计算教姿教态维度（需求 4.3）。
 */
async function analyzePosture() {
  const current = report.value
  if (!current) return
  if (!videoSrc.value) {
    ElMessage.warning('请先上传试讲视频后再分析教姿教态')
    return
  }
  postureAnalyzing.value = true
  postureProgress.done = 0
  postureProgress.total = 0
  try {
    const frames = await extractPoseFramesFromVideo(videoSrc.value, (done, total) => {
      postureProgress.done = done
      postureProgress.total = total
    })
    if (frames.length < 2) {
      ElMessage.warning('视频中未检测到足够的人体姿态，请确保全身入镜后重试')
      return
    }
    ElMessage.info(`已提取 ${frames.length} 帧姿态关键点，正在重新评测…`)
    report.value = await submitPostureFrames(current.trialId, frames)
    await nextTick()
    renderChart()
    await loadMedia()
    ElMessage.success(`教姿教态已按视频姿态分析更新（${frames.length} 帧）`)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '视频姿态分析失败')
  } finally {
    postureAnalyzing.value = false
  }
}

/** 用浏览器语音合成朗读示范话术（5.4 示范片段的音频落点） */
function speakDemo(item: SentenceFeedback) {
  if (!('speechSynthesis' in window)) {
    ElMessage.warning('当前浏览器不支持语音合成，请阅读示范话术')
    return
  }
  window.speechSynthesis.cancel()
  const utterance = new SpeechSynthesisUtterance(item.demoText)
  utterance.lang = 'zh-CN'
  utterance.rate = 0.95
  window.speechSynthesis.speak(utterance)
}

const cerLabel = computed(() =>
  report.value?.asrCer != null ? `${(report.value.asrCer * 100).toFixed(1)}%` : '—',
)

const behaviorLabels: Record<string, string> = {
  FOCUS: '专注',
  DISTRACT: '走神',
  RAISE_HAND: '举手',
  ASK: '提问',
  WHISPER: '小声说话',
}

function behaviorLabel(key: string) {
  return behaviorLabels[key] ?? key
}

const behaviorEntries = computed(() =>
  Object.entries(report.value?.classroomBehavior?.behaviorCounts ?? {}),
)

function numText(value: number | null | undefined, digits = 1) {
  return value == null ? '—' : value.toFixed(digits)
}

function percentText(value: number | null | undefined) {
  return value == null ? '—' : `${(value * 100).toFixed(1)}%`
}

function renderChart() {
  if (!chartRef.value || !report.value) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
  }
  const dimensions = report.value.dimensions.length
    ? report.value.dimensions
    : Object.entries(dimensionLabels).map(([key, name]) => ({
        key,
        name,
        score: 0,
        weight: 0,
      }))
  chart.setOption({
    tooltip: { trigger: 'item' },
    radar: {
      indicator: dimensions.map((item) => ({ name: item.name, max: 100 })),
      radius: '68%',
      splitNumber: 4,
      axisName: { color: '#4a647b', fontSize: 13 },
      splitLine: { lineStyle: { color: '#e3edf5' } },
      splitArea: {
        areaStyle: { color: ['#ffffff', '#f7fafc'] },
      },
      axisLine: { lineStyle: { color: '#e3edf5' } },
    },
    series: [
      {
        type: 'radar',
        symbolSize: 7,
        lineStyle: { width: 2, color: '#2fa5a5' },
        itemStyle: { color: '#14506f' },
        areaStyle: { color: 'rgba(47, 165, 165, 0.22)' },
        data: [
          {
            value: dimensions.map((item) => item.score),
            name: '本次得分',
          },
        ],
      },
    ],
  })
}

function issueTagType(level: string): 'success' | 'warning' | 'danger' | 'info' {
  if (level === 'ERROR') return 'danger'
  if (level === 'WARN') return 'warning'
  return 'info'
}

function issueLevelLabel(level: string) {
  if (level === 'ERROR') return '严重'
  if (level === 'WARN') return '警告'
  return '提示'
}

function onResize() {
  chart?.resize()
}

onMounted(async () => {
  // 在首个 await 之前注册，避免初始化期间离开页面时监听器泄漏
  window.addEventListener('resize', onResize)
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadReport()
  await loadAsrState()
})

onBeforeUnmount(() => {
  stopAsrPolling()
  window.removeEventListener('resize', onResize)
  window.speechSynthesis?.cancel()
  revokeReviewAudios()
  teardownLivePlayer()
  revokeMedia()
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="评测报告 · 能力雷达图" />

    <main v-loading="loading" class="page-main">
      <PageHeader
        eyebrow="评测反馈"
        :title="report?.taskTitle || '评测报告'"
        description="提交试讲后自动生成：总分、维度雷达图、问题定位与逐条改进建议；教师批阅后，评分与文字点评会补充在下方。"
      >
        <template #actions>
          <el-button @click="router.push('/tasks')">任务列表</el-button>
          <el-button @click="router.push('/trials')">试讲记录</el-button>
          <el-button v-if="auth.hasPermission('cert:read')" @click="router.push('/certs')">
            达标证书
          </el-button>
        </template>
      </PageHeader>

      <template v-if="report">
        <section class="score-banner">
          <div class="score-main">
            <span class="score-label">总分</span>
            <strong>{{ report.totalScore.toFixed(1) }}</strong>
            <el-tag :type="scoreLevel.type" effect="dark">{{ scoreLevel.label }}</el-tag>
          </div>
          <div class="score-meta">
            <div>
              <span>学生</span>
              <strong>{{ report.studentName }}</strong>
            </div>
            <div>
              <span>评测引擎</span>
              <strong class="evaluator-tag">
                <el-tag v-if="report.evaluatorType" size="small" effect="plain">
                  {{ evaluatorLabel(report.evaluatorType) }}
                </el-tag>
                <span v-else>—</span>
              </strong>
            </div>
            <div>
              <span>评测时间</span>
              <strong>{{ report.createdAt }}</strong>
            </div>
          </div>
        </section>

        <div class="report-grid">
          <section class="panel chart-panel">
            <div class="panel-head">
              <h2>能力维度雷达</h2>
              <span>{{ report.dimensions.length }} 个维度</span>
            </div>
            <div ref="chartRef" class="chart"></div>
          </section>

          <section class="panel dimensions-panel">
            <div class="panel-head"><h2>维度得分</h2></div>
            <div class="dimension-list">
              <div v-for="item in report.dimensions" :key="item.key" class="dimension-row">
                <div class="dimension-info">
                  <strong>{{ item.name }}</strong>
                  <small>权重 {{ item.weight }}</small>
                </div>
                <el-progress
                  :percentage="Math.round(item.score)"
                  :stroke-width="10"
                  :color="item.score >= 80 ? '#2fa56a' : item.score >= 60 ? '#e6a23c' : '#d9534f'"
                />
                <span class="dimension-score">{{ item.score.toFixed(1) }}</span>
              </div>
            </div>
          </section>
        </div>

        <section v-loading="mediaLoading" class="panel media-panel">
          <div class="panel-head">
            <h2>试讲音视频回放</h2>
            <span v-if="asrActive">语音识别{{ asrTaskStatusText(asrTask) }}</span>
            <span v-else-if="asrTask?.status === 'FAILED'">语音识别失败</span>
            <span v-else-if="report.asrTranscript">语音识别字错率 {{ cerLabel }}</span>
            <span v-else-if="report.asrNote">未做语音识别</span>
            <span v-else>未上传音频</span>
          </div>

          <el-empty
            v-if="!report.audioUrl && !report.videoUrl && !report.boardUrl"
            description="本次提交未上传音视频与板书截图，可在提交试讲时录音录像，或在本页补传板书截图"
          />
          <div v-else class="media-body">
            <video v-if="videoSrc" :src="videoSrc" class="media-player" controls />
            <audio v-if="audioSrc" :src="audioSrc" class="media-player audio-player" controls />
            <el-alert
              v-if="asrActive"
              type="info"
              :closable="false"
              show-icon
              title="语音识别正在后台处理，完成后会自动更新普通话分与识别文本；你可以留在本页等待，也可以稍后回来查看"
            />
            <el-alert
              v-else-if="asrTask?.status === 'FAILED'"
              type="error"
              :closable="false"
              show-icon
              :title="asrTask.errorMessage || '语音识别失败，请重试'"
            />
            <el-alert
              v-if="asrPollError"
              type="warning"
              :closable="false"
              show-icon
              :title="`${asrPollError}；识别任务本身仍可能在后台继续执行`"
            />
            <el-alert
              v-if="report.asrNote && !asrActive && asrTask?.status !== 'FAILED'"
              type="info"
              :closable="false"
              show-icon
              :title="report.asrNote"
            />
            <div v-if="report.asrTranscript" class="transcript">
              <header>
                <strong>语音识别文本</strong>
                <span>字错率 {{ cerLabel }}</span>
              </header>
              <p>{{ report.asrTranscript }}</p>
            </div>
            <div v-if="boardSrc" class="board-block">
              <header>
                <strong>板书截图</strong>
                <span>{{ boardMetricsText || '已上传，等待评测' }}</span>
              </header>
              <img :src="boardSrc" class="board-image" alt="板书截图" />
            </div>
            <div v-if="report.volume" class="volume-metrics">
              <span>平均响度 <strong>{{ numText(report.volume.averageDb, 1) }}</strong> dBFS</span>
              <span>音量起伏 <strong>{{ numText(report.volume.stabilityDb, 1) }}</strong> dB</span>
              <span>停顿占比 <strong>{{ percentText(report.volume.silenceRatio) }}</strong></span>
              <span v-if="(report.volume.clippingRatio ?? 0) > 0.01">
                削波 <strong>{{ percentText(report.volume.clippingRatio) }}</strong>
              </span>
            </div>
            <div v-if="report.posture" class="volume-metrics posture-metrics">
              <span>直立度 <strong>{{ numText(report.posture.upright, 1) }}</strong></span>
              <span>走动 <strong>{{ numText(report.posture.walking, 1) }}</strong></span>
              <span>手势 <strong>{{ numText(report.posture.gesture, 1) }}</strong></span>
              <span>朝向 <strong>{{ numText(report.posture.facing, 1) }}</strong></span>
              <span>姿态帧数 <strong>{{ report.posture.frames ?? 0 }}</strong></span>
            </div>
          </div>

          <div v-if="canEditMedia && report.audioUrl" class="board-actions">
            <el-button
              v-if="asrTask?.status === 'FAILED' || !asrTask || asrPollError"
              size="small"
              plain
              type="primary"
              :loading="asrActionLoading"
              @click="startOrRetryAsr"
            >
              {{
                asrTask?.status === 'FAILED'
                  ? '重试语音识别并重评测'
                  : asrActive
                    ? '重新连接状态查询'
                    : '开始语音识别并重评测'
              }}
            </el-button>
            <span v-if="asrActive">任务状态每 2 秒自动刷新，无需重复点击</span>
          </div>

          <div v-if="canEditMedia" class="board-actions">
            <el-button
              size="small"
              plain
              type="primary"
              :loading="boardUploading"
              @click="boardInputRef?.click()"
            >
              {{ report.boardUrl ? '重新上传板书截图并重评测' : '上传板书截图并重评测' }}
            </el-button>
            <span>支持 PNG / JPG；上传后自动分析字迹整洁度并更新板书呈现分</span>
            <input
              ref="boardInputRef"
              class="hidden-input"
              type="file"
              accept="image/png,image/jpeg"
              @change="uploadBoard"
            />
          </div>

          <div v-if="canEditMedia && report.videoUrl" class="board-actions posture-actions">
            <el-button
              size="small"
              plain
              type="primary"
              :loading="postureAnalyzing"
              @click="analyzePosture"
            >
              {{ report.posture ? '重新分析视频姿态并重评测' : '分析视频姿态（MediaPipe）' }}
            </el-button>
            <span v-if="postureAnalyzing">
              正在浏览器本地分析视频姿态 {{ postureProgress.done }} / {{ postureProgress.total }} 帧…
            </span>
            <span v-else>
              在浏览器本地对试讲视频抽帧提取人体关键点，客观计算直立度 / 走动 / 手势 / 朝向并更新教姿教态维度
            </span>
          </div>
        </section>

        <section v-if="report.liveEvaluation" class="panel live-eval-panel">
          <div class="panel-head">
            <h2>课堂讲解实时评测</h2>
            <span>{{ report.liveEvaluation.finishedAt || '实时语音 + 姿态结果已写回本报告' }}</span>
          </div>
          <div class="live-eval-grid">
            <div class="live-eval-score">
              <span>实时综合分</span>
              <strong>{{ report.liveEvaluation.totalScore ?? '—' }}</strong>
            </div>
            <div class="live-eval-metrics">
              <p>
                语音表达 {{ report.liveEvaluation.speechScore ?? '—' }} · 教姿教态
                {{ report.liveEvaluation.postureScore ?? '—' }} · 语速
                {{ Math.round(report.liveEvaluation.charsPerMinute ?? 0) }} 字/分 · 口头禅
                {{ report.liveEvaluation.fillerCount ?? 0 }} 次 · 字错率
                {{
                  report.liveEvaluation.cer != null
                    ? `${(report.liveEvaluation.cer * 100).toFixed(1)}%`
                    : '—'
                }}
              </p>
              <p v-if="report.liveEvaluation.posture?.evaluated">
                姿态：直立度 {{ numText(report.liveEvaluation.posture.upright, 0) }} · 走动
                {{ numText(report.liveEvaluation.posture.walking, 0) }} · 手势
                {{ numText(report.liveEvaluation.posture.gesture, 0) }} · 朝向
                {{ numText(report.liveEvaluation.posture.facing, 0) }}（{{
                  report.liveEvaluation.posture.frameCount ?? 0
                }}
                帧）
              </p>
            </div>
          </div>
          <div v-if="report.liveEvaluation.issues?.length" class="live-eval-issues">
            <h3>实时改进建议</h3>
            <ul>
              <li v-for="(issue, index) in report.liveEvaluation.issues" :key="index">
                {{ issue }}
              </li>
            </ul>
          </div>
          <div v-if="report.liveEvaluation.transcript" class="transcript">
            <header><strong>实时转写</strong></header>
            <p>{{ report.liveEvaluation.transcript }}</p>
          </div>
        </section>

        <section v-if="report.classroomBehavior" class="panel behavior-panel">
          <div class="panel-head">
            <h2>虚拟课堂行为统计</h2>
            <span>
              {{ report.classroomBehavior.sessionCount ?? 0 }} 次课堂 ·
              {{ report.classroomBehavior.eventCount ?? 0 }} 条行为事件
            </span>
          </div>
          <div class="behavior-grid">
            <div class="behavior-card">
              <span>专注率</span>
              <strong>{{ (report.classroomBehavior.focusRate ?? 0).toFixed(1) }}%</strong>
            </div>
            <div class="behavior-card">
              <span>互动次数</span>
              <strong>{{ report.classroomBehavior.interactionCount ?? 0 }}</strong>
            </div>
            <div class="behavior-card">
              <span>走神次数</span>
              <strong>{{ report.classroomBehavior.distractCount ?? 0 }}</strong>
            </div>
            <div class="behavior-card">
              <span>小声说话</span>
              <strong>{{ report.classroomBehavior.whisperCount ?? 0 }}</strong>
            </div>
          </div>
          <div v-if="behaviorEntries.length" class="behavior-tags">
            <el-tag v-for="[key, count] in behaviorEntries" :key="key" size="small" effect="plain">
              {{ behaviorLabel(key) }} × {{ count }}
            </el-tag>
          </div>
        </section>

        <section v-if="live" class="panel live-panel">
          <div class="panel-head">
            <h2>直播观摩</h2>
            <div class="live-head-tags">
              <el-tag
                v-if="live.available"
                :type="live.streaming ? 'danger' : 'info'"
                size="small"
                effect="plain"
              >
                {{ live.streaming ? '直播中' : '等待推流' }}
              </el-tag>
              <el-tag v-else type="info" size="small" effect="plain">未部署直播</el-tag>
              <el-button
                v-if="live.available"
                size="small"
                text
                type="primary"
                :loading="liveRefreshing"
                @click="loadLive(true)"
              >
                刷新状态
              </el-button>
            </div>
          </div>

          <template v-if="!live.available">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              :title="live.note || '当前环境未部署流媒体服务，请使用文字观摩点评'"
            />
            <p class="live-note">
              未部署直播不影响评测与批阅，可继续使用本页的「试讲音视频回放」与「教师点评」完成观摩；
              <el-button
                v-if="auth.hasPermission('review:manage')"
                link
                type="primary"
                @click="router.push('/reviews')"
              >
                去批阅
              </el-button>
              <span v-else>教师批阅后会在此页展示打分与指导。</span>
            </p>
          </template>

          <template v-else>
            <div v-if="live.hlsUrl" class="live-body">
              <template v-if="nativeHlsSupported || hlsJsSupported">
                <video
                  ref="liveVideoRef"
                  class="live-video"
                  controls
                  playsinline
                  muted
                  preload="metadata"
                  aria-label="试讲直播画面"
                ></video>
                <p v-if="!live.streaming" class="live-note">
                  当前未检测到直播流：学生使用推流地址开播后，点击「刷新状态」即可观看。
                </p>
                <el-alert
                  v-if="livePlayError"
                  type="warning"
                  :closable="false"
                  show-icon
                  :title="livePlayError"
                />
              </template>
              <template v-else>
                <el-alert
                  type="warning"
                  :closable="false"
                  show-icon
                  title="当前浏览器不支持 HLS 播放，可用 Safari 或 VLC 打开该地址；或用回放与文字点评"
                />
              </template>
              <div class="live-url-row">
                <el-input
                  ref="hlsInputRef"
                  :model-value="live.hlsUrl"
                  readonly
                  aria-label="HLS 直播观看地址"
                >
                  <template #append>
                    <el-button @click="copyLiveUrl('hls', live.hlsUrl)">复制</el-button>
                  </template>
                </el-input>
              </div>
              <p v-if="copyHints.hls" class="live-copy-hint">{{ copyHints.hls }}</p>
            </div>
            <el-alert
              v-else
              type="info"
              :closable="false"
              show-icon
              title="直播已开启，但暂未获取到观看地址，请稍后刷新或改用回放与文字点评"
            />

            <div v-if="liveRecordingSrc" class="live-recording">
              <p class="live-push-title">直播回放（下播后自动归档）</p>
              <video
                :src="liveRecordingSrc"
                class="live-video"
                controls
                playsinline
                preload="metadata"
                aria-label="直播录制回放"
              ></video>
            </div>

            <div v-if="live.rtmpPushUrl" class="live-push">
              <p class="live-push-title">推流地址（仅本人可见，含临时令牌）</p>
              <div class="live-url-row">
                <el-input
                  ref="rtmpInputRef"
                  :model-value="live.rtmpPushUrl"
                  readonly
                  aria-label="RTMP 推流地址"
                >
                  <template #append>
                    <el-button @click="copyLiveUrl('rtmp', live.rtmpPushUrl)">复制</el-button>
                  </template>
                </el-input>
              </div>
              <p v-if="copyHints.rtmp" class="live-copy-hint">{{ copyHints.rtmp }}</p>
              <p class="live-note">
                OBS：服务填 <code>rtmp://…/live</code>，串流密钥填地址中 <code>trial-…</code>{' '}
                及之后的全部内容（含令牌）；或执行
                <code>ffmpeg -re -i demo.mp4 -c copy -f flv "&lt;推流地址&gt;"</code>。
                推流后教师端即可实时观摩，下播后自动归档为直播回放。
              </p>
            </div>

            <p v-if="live.note" class="live-note">{{ live.note }}</p>
          </template>
        </section>

        <p v-else-if="liveFailed" class="live-offline">
          直播观摩暂不可用，已为你展示回放与教师点评。
        </p>

        <section class="panel review-panel">
          <div class="panel-head">
            <h2>教师点评</h2>
            <span>{{ reviews.length }} 条</span>
          </div>
          <el-empty
            v-if="reviews.length === 0"
            description="暂无教师点评，教师批阅后会显示在这里"
          />
          <div v-else class="review-list">
            <article v-for="review in reviews" :key="review.id" class="review-item">
              <header>
                <strong>{{ review.teacherName }}</strong>
                <el-tag type="success" size="small">{{ review.score.toFixed(1) }} 分</el-tag>
                <el-tag v-if="review.boardScore != null" size="small" effect="plain">
                  板书字迹 {{ review.boardScore.toFixed(1) }} 分
                </el-tag>
                <span>{{ review.createdAt }}</span>
              </header>
              <p>{{ review.comment || '教师未填写文字点评' }}</p>
              <p v-if="review.boardComment" class="review-board">
                板书字迹评语：{{ review.boardComment }}
              </p>
              <audio
                v-if="reviewAudioUrls[review.id]"
                :src="reviewAudioUrls[review.id]"
                controls
                class="review-audio"
              />
            </article>
          </div>
        </section>

        <section class="panel issue-panel">
          <div class="panel-head">
            <h2>问题定位与改进建议</h2>
            <span>{{ report.issues.length }} 条</span>
          </div>
          <el-empty v-if="report.issues.length === 0" description="本次评测没有发现问题" />
          <div v-else class="issue-groups">
            <section v-for="group in groupedIssues" :key="group.dimension" class="issue-group">
              <header>
                <h3>{{ group.label }}</h3>
                <span>{{ group.items.length }} 条</span>
              </header>
              <div v-for="(issue, index) in group.items" :key="index" class="issue-item">
                <div class="issue-title">
                  <el-tag :type="issueTagType(issue.level)" size="small" effect="plain">
                    {{ issueLevelLabel(issue.level) }}
                  </el-tag>
                  <strong>{{ issue.title }}</strong>
                </div>
                <p class="issue-detail">{{ issue.detail }}</p>
                <p class="issue-suggestion">建议：{{ issue.suggestion }}</p>
              </div>
            </section>
          </div>
        </section>

        <section v-if="report.sentenceFeedbacks?.length" class="panel sentence-panel">
          <div class="panel-head">
            <h2>逐句建议与示范</h2>
            <span>{{ report.sentenceFeedbacks.length }} 句</span>
          </div>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="逐句给出问题与改进话术，点击「语音示范」可用浏览器语音合成朗读改进后的表达"
            class="sentence-tip"
          />
          <ol class="sentence-list">
            <li v-for="item in report.sentenceFeedbacks" :key="item.index">
              <div class="sentence-head">
                <el-tag :type="issueTagType(item.level)" size="small" effect="plain">
                  {{ item.stage }}
                </el-tag>
                <span class="sentence-text">{{ item.text }}</span>
              </div>
              <p v-if="item.issue" class="sentence-issue">{{ item.issue }}</p>
              <p class="sentence-suggestion">建议：{{ item.suggestion }}</p>
              <div class="sentence-demo">
                <span>示范：{{ item.demoText }}</span>
                <el-button link type="primary" size="small" @click="speakDemo(item)">
                  语音示范
                </el-button>
              </div>
            </li>
          </ol>
        </section>
      </template>

      <el-empty v-else-if="!loading" description="报告不存在或尚未生成">
        <el-button type="primary" plain @click="router.push('/tasks')">返回任务列表</el-button>
      </el-empty>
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

.score-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 22px 28px;
  margin-bottom: 16px;
  color: #fff;
  background: linear-gradient(120deg, #14506f, #2fa5a5);
  border-radius: 16px;
}

.score-main {
  display: flex;
  gap: 16px;
  align-items: baseline;
}

.score-label {
  font-size: 14px;
  opacity: 0.85;
}

.score-main strong {
  font-size: 48px;
  line-height: 1;
}

.score-meta {
  display: flex;
  gap: 34px;
}

.score-meta div {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.score-meta > div > span {
  font-size: 12px;
  opacity: 0.75;
}

.score-meta strong {
  font-size: 14px;
}

.evaluator-tag {
  display: inline-flex;
  align-items: center;
}

.report-grid {
  display: grid;
  grid-template-columns: 1.1fr 1fr;
  gap: 16px;
  margin-bottom: 16px;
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

.chart {
  height: 360px;
}

.dimension-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding-top: 6px;
}

.dimension-row {
  display: grid;
  grid-template-columns: 120px 1fr 54px;
  gap: 12px;
  align-items: center;
}

.dimension-info {
  display: flex;
  flex-direction: column;
}

.dimension-info strong {
  font-size: 13px;
  color: #35516b;
}

.dimension-info small {
  font-size: 11px;
  color: #9aacbc;
}

.dimension-score {
  font-size: 14px;
  font-weight: 600;
  color: #14506f;
  text-align: right;
}

.media-panel {
  margin-bottom: 16px;
}

.media-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.media-player {
  width: 100%;
  max-height: 420px;
  background: #0f1c26;
  border-radius: 10px;
}

.audio-player {
  max-height: none;
}

.transcript {
  padding: 12px 14px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.transcript header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 6px;
}

.transcript header strong {
  font-size: 13px;
  color: #35516b;
}

.transcript header span {
  font-size: 11px;
  color: #8aa0b3;
}

.transcript p {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: #6a8095;
  white-space: pre-wrap;
}

.live-panel {
  margin-bottom: 16px;
}

.live-eval-panel,
.behavior-panel {
  margin-bottom: 16px;
}

.live-eval-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: center;
  margin-bottom: 12px;
}

.live-eval-score {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 110px;
  padding: 10px 14px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.live-eval-score span {
  font-size: 12px;
  color: #8aa0b3;
}

.live-eval-score strong {
  font-size: 26px;
  color: #14506f;
}

.live-eval-metrics p {
  margin: 4px 0;
  font-size: 13px;
  line-height: 1.7;
  color: #35516b;
}

.live-eval-issues {
  margin-bottom: 10px;
}

.live-eval-issues h3 {
  margin: 0 0 6px;
  font-size: 13px;
  color: #35516b;
}

.live-eval-issues ul {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.7;
  color: #6a8095;
}

.behavior-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 10px;
}

.behavior-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.behavior-card span {
  font-size: 12px;
  color: #8aa0b3;
}

.behavior-card strong {
  font-size: 20px;
  color: #14506f;
}

.behavior-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.live-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.live-head-tags {
  display: flex;
  gap: 8px;
  align-items: center;
}

.live-recording {
  padding-top: 14px;
  margin-top: 14px;
  border-top: 1px dashed #e6eef5;
}

.live-video {
  width: 100%;
  max-height: 420px;
  background: #0f1c26;
  border-radius: 10px;
}

.live-url-row {
  width: 100%;
}

.live-copy-hint {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: #b28335;
}

.live-push {
  padding-top: 14px;
  margin-top: 14px;
  border-top: 1px dashed #e6eef5;
}

.live-push-title {
  margin: 0 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: #35516b;
}

.live-note {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8aa0b3;
}

.live-offline {
  margin: 0 0 16px;
  padding: 0 4px;
  font-size: 12px;
  color: #9aacbc;
}

.review-panel {
  margin-bottom: 16px;
}

.review-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.review-item {
  padding: 12px 14px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.review-item header {
  display: flex;
  gap: 10px;
  align-items: center;
}

.review-item header strong {
  font-size: 13px;
  color: #35516b;
}

.review-item header span {
  font-size: 11px;
  color: #9aacbc;
}

.review-audio {
  width: 100%;
  height: 34px;
  margin-top: 8px;
}

.review-item p {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: #6a8095;
}

.review-item p.review-board {
  padding: 6px 10px;
  color: #4a647b;
  background: #f7fafc;
  border-left: 3px solid #2fa5a5;
  border-radius: 6px;
}

.issue-groups {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.issue-group {
  padding: 14px;
  border: 1px solid #eef3f8;
  border-radius: 12px;
}

.issue-group > header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 10px;
}

.issue-group h3 {
  margin: 0;
  font-size: 14px;
  color: #1f3a52;
}

.issue-group header span {
  font-size: 11px;
  color: #8aa0b3;
}

.issue-item + .issue-item {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed #e6eef5;
}

.issue-title {
  display: flex;
  gap: 8px;
  align-items: center;
}

.issue-title strong {
  font-size: 13px;
  color: #35516b;
}

.issue-detail,
.issue-suggestion {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: #6a8095;
}

.issue-suggestion {
  color: #2f7d7d;
}

.hidden-input {
  display: none;
}

.volume-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  padding: 10px 14px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
  font-size: 12px;
  color: #6a8095;
}

.volume-metrics strong {
  font-weight: 600;
  color: #35516b;
}

.board-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  padding-top: 12px;
  margin-top: 12px;
  border-top: 1px dashed #e6eef5;
}

.board-actions span {
  font-size: 12px;
  color: #8aa0b3;
}

.board-block {
  margin-top: 12px;
}

.board-block header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}

.board-block header strong {
  font-size: 13px;
  color: #1f3a52;
}

.board-block header span {
  font-size: 12px;
  color: #6a8095;
}

.board-image {
  display: block;
  width: 100%;
  max-height: 460px;
  object-fit: contain;
  background: #0b1620;
  border-radius: 10px;
}

.sentence-tip {
  margin-bottom: 12px;
}

.sentence-list {
  padding: 0;
  margin: 0;
  list-style: none;
}

.sentence-list li {
  padding: 12px 0;
  border-top: 1px dashed #e6eef5;
}

.sentence-list li:first-child {
  border-top: none;
}

.sentence-head {
  display: flex;
  gap: 8px;
  align-items: flex-start;
}

.sentence-text {
  font-size: 13px;
  line-height: 1.7;
  color: #35516b;
}

.sentence-issue {
  margin: 6px 0 0;
  font-size: 12px;
  color: #c47a2c;
}

.sentence-suggestion {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: #6a8095;
}

.sentence-demo {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: baseline;
  padding: 8px 10px;
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.65;
  color: #2f7d7d;
  background: #f2fafa;
  border-radius: 8px;
}

/* lg：报告主体与问题分组在 1200px 以下单列，给图表足够宽度 */
@media (max-width: 1200px) {
  .report-grid,
  .issue-groups {
    grid-template-columns: 1fr;
  }

  .score-banner {
    flex-direction: column;
    gap: 16px;
    align-items: flex-start;
  }

  .chart {
    height: 300px;
  }
}

/* md：分数区与维度行收窄 */
@media (max-width: 900px) {
  .score-meta {
    flex-wrap: wrap;
    gap: 18px 26px;
  }

  .panel-head {
    flex-wrap: wrap;
    gap: 6px 10px;
  }
}

/* sm：图表降高、卡片留白收紧，避免窄屏被图表挤压 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .score-banner {
    padding: 18px;
    border-radius: 14px;
  }

  .score-main {
    flex-wrap: wrap;
    gap: 8px 12px;
  }

  .score-main strong {
    font-size: 38px;
  }

  .panel {
    padding: 16px;
  }

  .chart {
    height: 220px;
  }

  .dimension-row {
    grid-template-columns: 98px minmax(0, 1fr) 44px;
    gap: 8px;
  }

  .media-player {
    max-height: 260px;
  }

  .review-item header,
  .issue-title {
    flex-wrap: wrap;
    align-items: flex-start;
    gap: 6px 8px;
  }

  .behavior-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .live-video {
    max-height: 300px;
  }
}

@media (max-width: 640px) {
  .live-panel {
    padding: 14px;
  }

  .live-url-row :deep(.el-input-group__append) {
    padding: 0 10px;
  }
}
</style>
