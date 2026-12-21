<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import LiveLecturePanel from '../components/LiveLecturePanel.vue'
import { useAuthStore } from '../stores/auth'
import { getTask, type Task } from '../api/task'
import { listResources, type Resource } from '../api/resource'
import { getTrialLive, listTrials, submitTrial, type LiveStream, type Trial } from '../api/trial'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import {
  classroomWebSocketUrl,
  createClassroom,
  endClassroom,
  type ClassroomEvent,
  type ClassroomSession,
} from '../api/classroom'
import { useAmbientSound } from '../composables/useAmbientSound'

interface Seat {
  no: number
  behavior: string
  content: string
}

interface FeedItem {
  key: number
  time: string
  type: 'EVENT' | 'SYSTEM' | 'TEACHER' | 'STUDENT'
  text: string
  behavior?: string
}

/** Web Speech API 最小类型（浏览器实验特性，TS DOM 库未覆盖） */
interface SpeechRecognitionResultLike {
  0: { transcript: string }
  isFinal: boolean
}

interface SpeechRecognitionEventLike {
  resultIndex: number
  results: {
    length: number
    [index: number]: SpeechRecognitionResultLike
  }
}

interface SpeechRecognitionLike {
  lang: string
  interimResults: boolean
  continuous: boolean
  onresult: ((event: SpeechRecognitionEventLike) => void) | null
  onerror: (() => void) | null
  onend: (() => void) | null
  start: () => void
  stop: () => void
}

interface SpeechRecognitionCtor {
  new (): SpeechRecognitionLike
}

const route = useRoute()
const auth = useAuthStore()
const canSendMessage = computed(() => auth.hasPermission('review:manage'))

const {
  enabled: ambientEnabled,
  volume: ambientVolume,
  supported: ambientSupported,
  toggle: toggleAmbient,
  dispose: disposeAmbient,
} = useAmbientSound()
const ambientBusy = ref(false)
const ambientVolumePercent = computed(() => Math.round(ambientVolume.value * 100))
const ambientStatusText = computed(() => {
  if (!ambientSupported.value) return '氛围音 不可用'
  return ambientEnabled.value ? '氛围音 已开启' : '氛围音 已关闭'
})
const ambientHint = computed(() => {
  if (!ambientSupported.value) return '当前浏览器不支持 Web Audio API'
  return ambientEnabled.value ? '低音量课堂环境声播放中' : '点击开启后播放课堂底噪'
})

async function handleAmbientToggle() {
  if (!ambientSupported.value) {
    ElMessage.warning('当前浏览器不支持 Web Audio API，无法播放氛围音')
    return
  }
  if (ambientBusy.value) return
  ambientBusy.value = true
  try {
    await toggleAmbient()
  } catch {
    ElMessage.error('氛围音开启失败，请检查浏览器音频权限')
  } finally {
    ambientBusy.value = false
  }
}

const trials = ref<Trial[]>([])
const selectedTrialId = ref<number | null>(null)
const studentCount = ref(24)
const mode = ref('FREE')

// ---- 浏览器一键开播（WebRTC WHIP → SRS → HLS 观看页 / 录制归档）----
type BroadcastState = 'idle' | 'connecting' | 'live' | 'error'
const broadcastState = ref<BroadcastState>('idle')
const broadcastError = ref('')
const broadcastLiveInfo = ref<LiveStream | null>(null)
const broadcastStartedAt = ref(0)
const broadcastElapsed = ref(0)
const previewVideoRef = ref<HTMLVideoElement | null>(null)
let broadcastStream: MediaStream | null = null
let broadcastPc: RTCPeerConnection | null = null
let broadcastTimer: number | null = null
let broadcastAttempt = 0

const broadcastTagType = computed(() => {
  switch (broadcastState.value) {
    case 'live':
      return 'danger' as const
    case 'connecting':
      return 'warning' as const
    case 'error':
      return 'danger' as const
    default:
      return 'info' as const
  }
})

const broadcastTagText = computed(() => {
  switch (broadcastState.value) {
    case 'live':
      return `直播中 ${formatElapsed(broadcastElapsed.value)}`
    case 'connecting':
      return '正在连接…'
    case 'error':
      return '开播失败'
    default:
      return '未开播'
  }
})

/** 观看页地址：优先后端下发的 watchUrl（含公网前缀）；未开播时按当前主机的 8088 推导 */
const broadcastWatchUrl = computed(() => {
  if (broadcastLiveInfo.value?.watchUrl) return broadcastLiveInfo.value.watchUrl
  if (!selectedTrialId.value) return ''
  const host = window.location.hostname || 'localhost'
  return `${window.location.protocol}//${host}:8088/watch/index.html?stream=trial-${selectedTrialId.value}`
})

function formatElapsed(seconds: number): string {
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

function clearBroadcastTimer() {
  if (broadcastTimer !== null) {
    window.clearInterval(broadcastTimer)
    broadcastTimer = null
  }
}

/** 释放推流资源（不动状态字段，由调用方决定后续状态） */
function releaseBroadcastResources() {
  clearBroadcastTimer()
  if (broadcastPc) {
    broadcastPc.onconnectionstatechange = null
    try {
      broadcastPc.close()
    } catch {
      // 忽略关闭异常
    }
    broadcastPc = null
  }
  if (broadcastStream) {
    broadcastStream.getTracks().forEach((track) => track.stop())
    broadcastStream = null
  }
  if (previewVideoRef.value) {
    previewVideoRef.value.srcObject = null
  }
  broadcastStartedAt.value = 0
  broadcastElapsed.value = 0
}

function stopBroadcast(reason?: string) {
  broadcastAttempt += 1
  releaseBroadcastResources()
  if (reason) {
    broadcastState.value = 'error'
    broadcastError.value = reason
    ElMessage.warning(reason)
  } else {
    broadcastState.value = 'idle'
    broadcastError.value = ''
  }
}

async function copyBroadcastUrl(url: string) {
  if (!url) return
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success('观看页地址已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选中地址复制')
  }
}

/** 浏览器一键开播：getUserMedia → WHIP POST SDP 到 SRS → 建立 WebRTC 推流（SRS 转封装为 RTMP/HLS） */
async function startBroadcast() {
  if (broadcastState.value === 'connecting' || broadcastState.value === 'live') return
  if (!selectedTrialId.value) {
    ElMessage.warning('请先选择要直播的试讲')
    return
  }
  if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
    ElMessage.warning(
      '浏览器要求 HTTPS 或 localhost 才能使用摄像头/麦克风，请使用 http://localhost:5173 打开',
    )
    return
  }
  broadcastError.value = ''
  broadcastState.value = 'connecting'
  const attempt = ++broadcastAttempt
  try {
    const liveInfo = await getTrialLive(selectedTrialId.value)
    if (attempt !== broadcastAttempt) return
    broadcastLiveInfo.value = liveInfo
    if (!liveInfo.available) {
      throw new Error(liveInfo.note || '直播服务未启用（未部署 SRS 或 app.live.enabled=false）')
    }
    if (!liveInfo.whipUrl) {
      throw new Error('只有该试讲的提交学生可以开启直播')
    }
    const stream = await navigator.mediaDevices.getUserMedia({
      video: { width: { ideal: 640 }, height: { ideal: 360 }, frameRate: { ideal: 15, max: 20 } },
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    })
    if (attempt !== broadcastAttempt) {
      stream.getTracks().forEach((track) => track.stop())
      return
    }
    broadcastStream = stream
    if (previewVideoRef.value) {
      previewVideoRef.value.srcObject = stream
      void previewVideoRef.value.play().catch(() => undefined)
    }
    const pc = new RTCPeerConnection({ iceServers: [] })
    broadcastPc = pc
    pc.onconnectionstatechange = () => {
      if (broadcastPc !== pc) return
      if (pc.connectionState === 'connected') {
        broadcastState.value = 'live'
        broadcastError.value = ''
      } else if (
        pc.connectionState === 'failed' ||
        pc.connectionState === 'closed' ||
        (pc.connectionState === 'disconnected' && broadcastState.value === 'live')
      ) {
        if (broadcastState.value !== 'error') {
          stopBroadcast('直播连接已断开，请检查流媒体服务后重试')
        }
      }
    }
    stream.getTracks().forEach((track) => pc.addTrack(track, stream))
    const offer = await pc.createOffer()
    await pc.setLocalDescription(offer)
    const offerSdp = pc.localDescription?.sdp || offer.sdp
    if (!offerSdp) {
      throw new Error('无法生成本地 WebRTC SDP')
    }
    if (attempt !== broadcastAttempt || broadcastPc !== pc) return
    const response = await fetch(liveInfo.whipUrl, {
      method: 'POST',
      headers: { 'Content-Type': 'application/sdp' },
      body: offerSdp,
    })
    if (attempt !== broadcastAttempt || broadcastPc !== pc) return
    if (response.status !== 200 && response.status !== 201) {
      let detail = ''
      try {
        detail = (await response.text()).slice(0, 120)
      } catch {
        // 忽略读取响应失败
      }
      if (response.status === 403 || response.status === 401) {
        throw new Error('推流鉴权未通过（请确认试讲有效且流媒体服务正常）')
      }
      throw new Error(`推流连接失败（HTTP ${response.status}）${detail ? `：${detail}` : ''}`)
    }
    const answerSdp = await response.text()
    if (attempt !== broadcastAttempt || broadcastPc !== pc) return
    if (!answerSdp || answerSdp.includes('"code"')) {
      throw new Error('流媒体服务未返回有效 SDP 应答，请确认 SRS 已开启 WebRTC（rtc_server）')
    }
    await pc.setRemoteDescription({ type: 'answer', sdp: answerSdp })
    broadcastStartedAt.value = Date.now()
    broadcastElapsed.value = 0
    clearBroadcastTimer()
    broadcastTimer = window.setInterval(() => {
      if (broadcastStartedAt.value > 0) {
        broadcastElapsed.value = Math.floor((Date.now() - broadcastStartedAt.value) / 1000)
      }
    }, 1000)
    if (pc.connectionState === 'connected') {
      broadcastState.value = 'live'
    }
    ElMessage.success('已开始直播：老师打开观看页即可看到画面（约 5~15 秒后出现）')
  } catch (error) {
    if (attempt !== broadcastAttempt) return
    releaseBroadcastResources()
    broadcastState.value = 'error'
    const message =
      error instanceof DOMException
        ? error.name === 'NotAllowedError' || error.name === 'SecurityError'
          ? '摄像头/麦克风权限被拒绝（请在浏览器地址栏允许后重试）'
          : error.name === 'NotFoundError'
            ? '未检测到摄像头或麦克风设备'
            : error.name === 'NotReadableError'
              ? '摄像头或麦克风被其他程序占用（如同时开启了下方讲解评测）'
              : `${error.name}: ${error.message}`
        : error instanceof Error
          ? error.message
          : '开播失败'
    broadcastError.value = message
    ElMessage.error(message)
  }
}

watch(selectedTrialId, (next, previous) => {
  if (next === previous) return
  if (broadcastState.value !== 'idle') {
    stopBroadcast()
  }
  broadcastLiveInfo.value = null
  broadcastError.value = ''
})

// ---- 任务绑定的课堂上下文（从试讲任务「去试讲」进入）----
const boundTaskId = computed(() => {
  const value = Number(route.query.taskId)
  return Number.isFinite(value) && value > 0 ? value : null
})
const taskContext = ref<Task | null>(null)
const taskLoading = ref(false)
const lessonTemplates = ref<Resource[]>([])
const selectedTemplateId = ref<number | null>(null)
const lessonScript = ref('')
const actualDuration = ref(10)
const selectedTemplate = computed(
  () => lessonTemplates.value.find((item) => item.id === selectedTemplateId.value) ?? null,
)
const modeDict = ref<DictItem[]>([])
const stageDict = ref<DictItem[]>([])
const modeLabels = computed(() => toLabelMap(modeDict.value))
const stageLabels = computed(() => toLabelMap(stageDict.value))
const behaviorLabels: Record<string, string> = {
  FOCUS: '专注',
  DISTRACT: '走神',
  RAISE_HAND: '举手',
  ASK: '提问',
  WHISPER: '小声说话',
}

const starting = ref(false)
const ending = ref(false)
const session = ref<ClassroomSession | null>(null)
const seats = ref<Seat[]>([])
const feed = ref<FeedItem[]>([])
const connected = ref(false)
const reconnecting = ref(false)
const teacherMessage = ref('')
let socket: WebSocket | null = null
let feedKey = 0
let reconnectTimer: number | null = null
let reconnectAttempts = 0
let manualClose = false
let connectedOnce = false
const seenEventKeys = new Set<string>()

// ---- 2D 课堂场景（讲台视角 / 黑板 / 板书区 / PPT 展示区）----
const boardText = ref('')
const boardEditing = ref(false)
const pptIndex = ref(0)
const currentStageIndex = ref(0)

// ---- 实时互动与语音（请回答 / 纪律提醒 / 语音播报 / 语音输入）----
const selectedSeatNo = ref<number | null>(null)
const voiceEnabled = ref(true)
const speechListening = ref(false)
const lastAnswer = ref<{ studentNo: number; content: string } | null>(null)
let recognition: SpeechRecognitionLike | null = null

const selectedTrial = computed(
  () => trials.value.find((item) => item.id === selectedTrialId.value) ?? null,
)
const sceneTitle = computed(
  () => taskContext.value?.title ?? selectedTrial.value?.taskTitle ?? '本次试讲',
)
const sceneSubtitle = computed(() => {
  const parts: string[] = []
  if (taskContext.value?.clazzName) parts.push(taskContext.value.clazzName)
  if (taskContext.value?.stage) {
    parts.push(stageLabels.value[taskContext.value.stage] ?? taskContext.value.stage)
  }
  const currentMode = taskContext.value?.mode ?? mode.value
  if (currentMode) parts.push(modeLabels.value[currentMode] ?? currentMode)
  if (selectedTrial.value?.studentName) parts.push(`主讲：${selectedTrial.value.studentName}`)
  return parts.filter(Boolean).join(' · ') || '虚拟课堂 · 2D 讲台视角'
})
const sceneKnowledgePoints = computed<string[]>(() => {
  const points = taskContext.value?.rubric?.knowledgePoints ?? []
  if (points.length) return points
  const matches = Array.from(lessonScript.value.matchAll(/\[板书\]([^\n]*)/g))
    .map((match) => match[1].trim())
    .filter(Boolean)
  if (matches.length) return matches
  return ['结合试讲稿梳理本课重点（教师可在黑板「编辑板书」中补充）']
})

const KNOWN_STAGES = ['导入', '新授', '练习', '小结', '作业']
const sceneStages = computed<string[]>(() => {
  const fromScript = Array.from(lessonScript.value.matchAll(/\[([^\]]{1,10})\]/g))
    .map((match) => match[1].trim())
    .filter((stage) => KNOWN_STAGES.includes(stage))
  return fromScript.length ? Array.from(new Set(fromScript)) : ['导入', '新授', '练习', '小结', '作业']
})
const scenePptSlides = [
  { kind: 'cover' as const, label: '封面' },
  { kind: 'points' as const, label: '本课知识点' },
  { kind: 'stages' as const, label: '课堂环节' },
]
const scenePptSlide = computed(
  () => scenePptSlides[Math.min(pptIndex.value, scenePptSlides.length - 1)],
)
const boardStorageKey = computed(() => `ai-trial-classroom-board:${selectedTrialId.value ?? 'none'}`)

function loadBoardText() {
  const saved = selectedTrialId.value
    ? window.localStorage.getItem(boardStorageKey.value)
    : null
  boardText.value = saved ?? sceneKnowledgePoints.value.join(' · ')
}

function toggleBoardEdit() {
  boardEditing.value = !boardEditing.value
  if (!boardEditing.value && selectedTrialId.value) {
    window.localStorage.setItem(boardStorageKey.value, boardText.value.trim())
    ElMessage.success('板书已保存到本机（同一试讲下次进入自动恢复）')
  }
}

function prevPpt() {
  pptIndex.value = (pptIndex.value - 1 + scenePptSlides.length) % scenePptSlides.length
}

function nextPpt() {
  pptIndex.value = (pptIndex.value + 1) % scenePptSlides.length
}

watch(
  selectedTrialId,
  () => {
    loadBoardText()
    selectedSeatNo.value = null
    pptIndex.value = 0
    currentStageIndex.value = 0
  },
  { immediate: true },
)

watch(sceneKnowledgePoints, (points) => {
  if (!boardText.value.trim()) {
    boardText.value = points.join(' · ')
  }
})

const raisedHands = computed(() =>
  seats.value
    .filter((seat) => seat.behavior === 'RAISE_HAND' || seat.behavior === 'ASK')
    .map((seat) => seat.no),
)
const selectedSeat = computed(
  () => seats.value.find((seat) => seat.no === selectedSeatNo.value) ?? null,
)

function onSeatClick(seat: Seat) {
  if (!canSendMessage.value || !session.value || session.value.status !== 'RUNNING') return
  selectedSeatNo.value = selectedSeatNo.value === seat.no ? null : seat.no
}

function callOnStudent(studentNo: number) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    ElMessage.warning('WebSocket 尚未连接')
    return
  }
  const question = teacherMessage.value.trim()
  socket.send(
    JSON.stringify({ type: 'CALL_ON_STUDENT', studentNo, question: question || undefined }),
  )
  selectedSeatNo.value = null
}

function disciplineStudent(studentNo: number) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    ElMessage.warning('WebSocket 尚未连接')
    return
  }
  socket.send(JSON.stringify({ type: 'DISCIPLINE', studentNo }))
  selectedSeatNo.value = null
}

function speakAnswer(text: string) {
  if (!voiceEnabled.value || !text) return
  if (!('speechSynthesis' in window)) return
  window.speechSynthesis.cancel()
  const utterance = new SpeechSynthesisUtterance(text)
  utterance.lang = 'zh-CN'
  utterance.rate = 1
  window.speechSynthesis.speak(utterance)
}

function replayLastAnswer() {
  if (lastAnswer.value) {
    speakAnswer(`${lastAnswer.value.studentNo} 号同学回答：${lastAnswer.value.content}`)
  }
}

function getSpeechRecognitionCtor(): SpeechRecognitionCtor | null {
  const speechWindow = window as unknown as {
    SpeechRecognition?: SpeechRecognitionCtor
    webkitSpeechRecognition?: SpeechRecognitionCtor
  }
  return speechWindow.SpeechRecognition ?? speechWindow.webkitSpeechRecognition ?? null
}

const speechInputSupported = typeof window !== 'undefined' && getSpeechRecognitionCtor() !== null

function stopVoiceInput() {
  try {
    recognition?.stop()
  } catch {
    // 忽略停止异常
  }
  recognition = null
  speechListening.value = false
}

function toggleVoiceInput() {
  if (!speechInputSupported) {
    ElMessage.warning('当前浏览器不支持语音识别（建议 Chrome / Edge 最新版），请直接输入文字')
    return
  }
  if (speechListening.value) {
    stopVoiceInput()
    return
  }
  const Ctor = getSpeechRecognitionCtor()
  if (!Ctor) return
  const rec = new Ctor()
  rec.lang = 'zh-CN'
  rec.interimResults = true
  rec.continuous = false
  let finalText = ''
  rec.onresult = (event) => {
    let interim = ''
    for (let i = event.resultIndex; i < event.results.length; i++) {
      const result = event.results[i]
      const text = result[0]?.transcript ?? ''
      if (result.isFinal) finalText += text
      else interim += text
    }
    teacherMessage.value = (finalText + interim).slice(0, 200)
  }
  rec.onerror = () => {
    speechListening.value = false
    recognition = null
  }
  rec.onend = () => {
    speechListening.value = false
    recognition = null
  }
  recognition = rec
  speechListening.value = true
  try {
    rec.start()
  } catch {
    stopVoiceInput()
    ElMessage.warning('语音识别启动失败，请检查麦克风权限后重试')
  }
}

function pushFeed(item: Omit<FeedItem, 'key'>) {
  feed.value.unshift({ ...item, key: ++feedKey })
  if (feed.value.length > 120) {
    feed.value.length = 120
  }
}

async function loadTrials() {
  const result = await listTrials({ pageNum: 1, pageSize: 100 })
  trials.value = result.records
  const queryTrialId = Number(route.query.trialId)
  if (queryTrialId && result.records.some((item) => item.id === queryTrialId)) {
    selectedTrialId.value = queryTrialId
  } else if (result.records.length) {
    selectedTrialId.value = result.records[0].id
  }
}

/** 根据任务知识点/环节生成规范试讲稿骨架（含 [环节] 标记，便于规则评测识别五环节） */
function buildSkeleton(task: Task): string {
  const points = task.rubric?.knowledgePoints ?? []
  const pointText = points.length ? points.join('、') : '本节课的核心知识点'
  const titleText = task.title.trim().startsWith('《') ? task.title.trim() : `《${task.title.trim()}》`
  return [
    `[导入] 同学们好，今天我们来学习${titleText}。`,
    `[新授] 结合${pointText}展开讲解，并通过提问引导学生思考。`,
    '[练习] 请同学们完成课堂练习，教师巡视指导。',
    `[小结] 今天我们学习了${pointText}，请同学们回顾本节课的重点。`,
    '[作业] 课后完成对应练习。',
  ].join('\n')
}

async function loadLessonTemplates(task: Task) {
  try {
    let records = (
      await listResources({
        type: 'LESSON_PLAN',
        subject: task.subject,
        pageNum: 1,
        pageSize: 20,
      })
    ).records
    if (records.length === 0) {
      records = (
        await listResources({
          type: 'LESSON_PLAN',
          subject: 'GENERAL',
          pageNum: 1,
          pageSize: 20,
        })
      ).records
    }
    if (records.length === 0) {
      records = (await listResources({ type: 'LESSON_PLAN', pageNum: 1, pageSize: 20 })).records
    }
    lessonTemplates.value = records
    if (records.length && selectedTemplateId.value === null) {
      selectedTemplateId.value = records[0].id
    }
  } catch {
    lessonTemplates.value = []
  }
}

function applyLessonTemplate() {
  const template = selectedTemplate.value
  if (!template?.content) {
    ElMessage.warning('所选教案模板没有文本内容')
    return
  }
  if (!lessonScript.value.trim()) {
    lessonScript.value = template.content
  } else {
    lessonScript.value = `${lessonScript.value.trim()}\n\n${template.content}`
  }
  ElMessage.success(`已导入教案模板：${template.title}`)
}

async function loadTaskContext() {
  const taskId = boundTaskId.value
  if (!taskId) {
    taskContext.value = null
    return
  }
  taskLoading.value = true
  try {
    const task = await getTask(taskId)
    taskContext.value = task
    selectedTrialId.value = task.myTrialId ?? null
    if (task.durationMinutes) actualDuration.value = task.durationMinutes
    if (task.mode) mode.value = task.mode
    if (!lessonScript.value.trim()) {
      lessonScript.value = buildSkeleton(task)
    }
    await loadLessonTemplates(task)
  } catch {
    taskContext.value = null
  } finally {
    taskLoading.value = false
  }
}

async function refreshCurrent() {
  if (boundTaskId.value) {
    await loadTaskContext()
  } else {
    await loadTrials()
  }
}

function buildSeats(count: number) {
  seats.value = Array.from({ length: count }, (_, index) => ({
    no: index + 1,
    behavior: 'FOCUS',
    content: '',
  }))
}

function startSeatUpdate(event: ClassroomEvent) {
  const index = event.studentNo - 1
  if (index < 0 || index >= seats.value.length) return
  seats.value[index] = {
    ...seats.value[index],
    behavior: event.behavior,
    content: event.payload?.content ?? '',
  }
}

function clearReconnectTimer() {
  if (reconnectTimer !== null) {
    window.clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
}

function scheduleReconnect(sessionId: number) {
  if (manualClose || !session.value || session.value.status !== 'RUNNING') {
    reconnecting.value = false
    return
  }
  clearReconnectTimer()
  reconnectAttempts += 1
  const delay = Math.min(30000, 1000 * 2 ** Math.min(reconnectAttempts - 1, 5))
  reconnecting.value = true
  pushFeed({
    time: '',
    type: 'SYSTEM',
    text: `连接已断开，${Math.round(delay / 1000)} 秒后自动重连（第 ${reconnectAttempts} 次）`,
  })
  reconnectTimer = window.setTimeout(() => {
    reconnectTimer = null
    connectWebSocket(sessionId)
  }, delay)
}

function closeSocketSilently() {
  const current = socket
  socket = null
  if (!current) return
  current.onopen = null
  current.onmessage = null
  current.onerror = null
  current.onclose = null
  try {
    current.close()
  } catch {
    // 连接可能已经关闭
  }
}

async function probeSessionAccess(sessionId: number): Promise<boolean> {
  try {
    const headers: Record<string, string> = {}
    if (auth.token) {
      headers.Authorization = `Bearer ${auth.token}`
    }
    const response = await fetch(`/api/v1/classrooms/${sessionId}/events`, { headers })
    return ![401, 403, 404].includes(response.status)
  } catch {
    return true
  }
}

function connectWebSocket(sessionId: number) {
  clearReconnectTimer()
  closeSocketSilently()
  const ws = new WebSocket(classroomWebSocketUrl(sessionId, auth.token))
  let confirmed = false
  socket = ws
  ws.onopen = () => {
    if (socket !== ws) return
    connected.value = true
    reconnecting.value = false
  }
  ws.onmessage = (event) => {
    if (socket !== ws) return
    try {
      const message = JSON.parse(event.data as string) as {
        type: string
        id?: number
        studentNo?: number
        behavior?: string
        payload?: { content?: string }
        content?: string
        occurredAt?: string
      }
      if (message.type === 'CONNECTED') {
        // 以服务端 CONNECTED 作为连接成功的确认；握手阶段被 401/403 拒绝时不会收到该消息
        confirmed = true
        reconnectAttempts = 0
        if (!connectedOnce) {
          connectedOnce = true
          pushFeed({ time: '', type: 'SYSTEM', text: '虚拟课堂已连接，行为事件即将开始' })
        } else {
          pushFeed({ time: '', type: 'SYSTEM', text: '连接已恢复，正在补齐断线期间的事件' })
        }
      } else if (message.type === 'EVENT' && message.studentNo && message.behavior) {
        const eventKey = message.id
          ? `id:${message.id}`
          : `${message.occurredAt ?? ''}|${message.studentNo}|${
              message.behavior
            }|${JSON.stringify(message.payload ?? null)}`
        if (seenEventKeys.has(eventKey)) return
        seenEventKeys.add(eventKey)
        const classroomEvent: ClassroomEvent = {
          id: message.id ?? 0,
          sessionId,
          studentNo: message.studentNo,
          behavior: message.behavior,
          occurredAt: message.occurredAt ?? '',
          payload: message.payload ?? null,
        }
        startSeatUpdate(classroomEvent)
        if (session.value) {
          session.value = {
            ...session.value,
            eventCount: session.value.eventCount + 1,
          }
        }
        pushFeed({
          time: message.occurredAt ?? '',
          type: 'EVENT',
          behavior: message.behavior,
          text: `${message.studentNo} 号学生：${
            behaviorLabels[message.behavior] ?? message.behavior
          }${message.payload?.content ? ` · ${message.payload.content}` : ''}`,
        })
      } else if (message.type === 'TEACHER_MESSAGE') {
        pushFeed({
          time: message.occurredAt ?? '',
          type: 'TEACHER',
          text: `教师：${message.content ?? ''}`,
        })
      } else if (message.type === 'STUDENT_ANSWER' && message.studentNo) {
        const content = message.content ?? ''
        lastAnswer.value = { studentNo: message.studentNo, content }
        pushFeed({
          time: message.occurredAt ?? '',
          type: 'STUDENT',
          text: `${message.studentNo} 号学生回答：${content}`,
        })
        speakAnswer(`${message.studentNo} 号同学回答：${content}`)
      } else if (message.type === 'DISCIPLINE' && message.studentNo) {
        pushFeed({
          time: message.occurredAt ?? '',
          type: 'SYSTEM',
          text: message.content || `教师提醒 ${message.studentNo} 号学生注意听讲`,
        })
      } else if (message.type === 'CLASSROOM_END') {
        if (session.value) {
          session.value = { ...session.value, status: 'ENDED' }
        }
        pushFeed({ time: message.occurredAt ?? '', type: 'SYSTEM', text: '课堂脚本播放结束' })
        manualClose = true
        clearReconnectTimer()
        reconnecting.value = false
        connected.value = false
        stopVoiceInput()
        window.speechSynthesis?.cancel()
        closeSocketSilently()
      }
    } catch {
      // 忽略非 JSON 消息
    }
  }
  ws.onerror = () => {
    // 交给 onclose 统一进入重连流程
    if (socket === ws) {
      ws.close()
    }
  }
  ws.onclose = (event) => {
    if (socket !== ws) return
    socket = null
    connected.value = false
    if (event.code === 1008) {
      // 服务端策略拒绝（登录失效 / 无权限 / 非法连接）：不再重试，等待用户重新登录
      manualClose = true
      reconnecting.value = false
      pushFeed({
        time: '',
        type: 'SYSTEM',
        text: '连接被拒绝（登录状态可能已失效或无权限），请重新登录后再试',
      })
      return
    }
    if (manualClose || !session.value || session.value.status !== 'RUNNING') {
      reconnecting.value = false
      return
    }
    if (!confirmed && event.code === 1006) {
      // 握手在升级前被 401/403 拒绝时浏览器只给 1006：用 REST 探测是否还有会话访问权，失权则停止重连
      void probeSessionAccess(sessionId).then((allowed) => {
        if (socket) return
        if (!allowed) {
          manualClose = true
          reconnecting.value = false
          connected.value = false
          pushFeed({
            time: '',
            type: 'SYSTEM',
            text: '连接被拒绝（登录状态可能已失效或无权限），请重新登录后再试',
          })
          return
        }
        if (manualClose || !session.value || session.value.status !== 'RUNNING') {
          reconnecting.value = false
          return
        }
        scheduleReconnect(sessionId)
      })
      return
    }
    scheduleReconnect(sessionId)
  }
}

async function start() {
  if (starting.value) return
  if (boundTaskId.value && taskLoading.value) {
    ElMessage.warning('任务信息加载中，请稍候')
    return
  }
  if (!boundTaskId.value && !selectedTrialId.value) {
    ElMessage.warning('请选择一次试讲')
    return
  }
  starting.value = true
  try {
    let trialId = selectedTrialId.value
    // 任务绑定模式：尚未提交试讲时，用当前试讲稿/教案自动提交并生成评测报告，再创建虚拟课堂
    if (taskContext.value && !trialId) {
      if (!lessonScript.value.trim()) {
        ElMessage.warning('请先填写或导入试讲稿 / 教案')
        return
      }
      const report = await submitTrial({
        taskId: taskContext.value.id,
        scriptText: lessonScript.value.trim(),
        durationActual: actualDuration.value,
        stageTimes: { 导入: 60, 新授: 240, 练习: 150, 小结: 60, 作业: 30 },
        selfAssessment: { volume: 3, posture: 3, interaction: 3 },
      })
      trialId = report.trialId
      selectedTrialId.value = trialId
      taskContext.value = { ...taskContext.value, myTrialId: trialId }
      ElMessage.success('试讲已提交并生成评测报告，正在创建虚拟课堂…')
    }
    if (!trialId) return
    const created = await createClassroom({
      trialId,
      studentCount: studentCount.value,
      mode: mode.value,
    })
    session.value = created
    buildSeats(created.studentCount)
    feed.value = []
    manualClose = false
    reconnectAttempts = 0
    connectedOnce = false
    seenEventKeys.clear()
    selectedSeatNo.value = null
    lastAnswer.value = null
    pptIndex.value = 0
    currentStageIndex.value = 0
    await nextTick()
    connectWebSocket(created.id)
    ElMessage.success('虚拟课堂已创建')
  } catch {
    // 提交试讲 / 创建课堂失败时错误已由 http 拦截器提示，停留在当前页供修改后重试
  } finally {
    starting.value = false
  }
}

async function end() {
  if (!session.value) return
  ending.value = true
  try {
    session.value = await endClassroom(session.value.id)
    pushFeed({ time: '', type: 'SYSTEM', text: '教师已结束课堂' })
    manualClose = true
    clearReconnectTimer()
    reconnecting.value = false
    socket?.close()
  } finally {
    ending.value = false
  }
}

function sendMessage() {
  if (!session.value || session.value.status !== 'RUNNING') {
    ElMessage.warning('课堂已结束，无法发送提醒')
    return
  }
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    ElMessage.warning('WebSocket 尚未连接')
    return
  }
  const content = teacherMessage.value.trim()
  if (!content) return
  socket.send(JSON.stringify({ type: 'TEACHER_MESSAGE', content }))
  teacherMessage.value = ''
}

function behaviorClass(behavior: string) {
  return `seat-${behavior.toLowerCase()}`
}

function scrollToLiveEval() {
  document.getElementById('live-eval-section')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  try {
    const [modes, stages] = await Promise.all([
      listDictItems('teach_mode'),
      listDictItems('stage'),
    ])
    modeDict.value = modes
    stageDict.value = stages
  } catch {
    // 字典异常时保留默认模式
  }
  if (boundTaskId.value) {
    await loadTaskContext()
  } else {
    await loadTrials()
  }
})

watch(boundTaskId, async (taskId, previous) => {
  if (taskId === previous) return
  session.value = null
  feed.value = []
  seats.value = []
  if (taskId) {
    lessonScript.value = ''
    selectedTemplateId.value = null
    await loadTaskContext()
  } else {
    taskContext.value = null
    await loadTrials()
  }
})

onBeforeUnmount(() => {
  manualClose = true
  clearReconnectTimer()
  stopVoiceInput()
  window.speechSynthesis?.cancel()
  closeSocketSilently()
  releaseBroadcastResources()
  disposeAmbient()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="虚拟课堂 · 实时行为事件流" />

    <main class="page-main">
      <PageHeader
        eyebrow="课堂演练"
        title="虚拟课堂"
        description="为一次试讲创建虚拟学生课堂：虚拟学生会按脚本产生「专注 / 走神 / 举手 / 提问 / 小声说话」等行为，课堂大屏实时展示这些状态，教师可以随时观察课堂反应并发送文字提醒。"
      >
        <template #actions>
          <el-button type="primary" plain @click="scrollToLiveEval">课堂讲解评测</el-button>
          <el-button @click="$router.push('/demo/realtime')">实时学情演示</el-button>
          <el-button @click="refreshCurrent">{{ taskContext ? '刷新任务' : '刷新试讲' }}</el-button>
        </template>
      </PageHeader>

      <!-- 任务绑定模式：从试讲任务「去试讲」进入，自动导入任务信息、评分细则与教案模板 -->
      <section v-if="taskContext" class="panel task-context-panel">
        <div class="task-context-head">
          <div>
            <h2>任务：{{ taskContext.title }}</h2>
            <p class="task-context-meta">
              {{ taskContext.clazzName }}
              <template v-if="taskContext.groupName"> · 小组：{{ taskContext.groupName }}</template>
              · {{ stageLabels[taskContext.stage] ?? taskContext.stage }}
              · {{ modeLabels[taskContext.mode] ?? taskContext.mode }}
              · {{ taskContext.durationMinutes }} 分钟
              <template v-if="taskContext.deadline"> · 截止 {{ taskContext.deadline }}</template>
            </p>
          </div>
          <div class="task-context-actions">
            <el-button
              v-if="selectedTrialId"
              type="success"
              plain
              size="small"
              @click="$router.push(`/reports/${selectedTrialId}`)"
            >
              查看评测报告
            </el-button>
            <el-button
              link
              type="primary"
              @click="$router.push(`/tasks/${taskContext.id}/submit`)"
            >
              直接提交试讲稿
            </el-button>
            <el-button link @click="$router.push('/tasks')">返回任务列表</el-button>
          </div>
        </div>
        <div class="task-rubric">
          <div class="rubric-line">
            <span class="rubric-label">评分细则</span>
            <el-tag
              v-for="dimension in taskContext.rubric?.dimensions ?? []"
              :key="dimension.key"
              size="small"
              effect="plain"
            >
              {{ dimension.name }} {{ dimension.weight }}%
            </el-tag>
            <span v-if="!taskContext.rubric?.dimensions?.length" class="hint">未设置权重</span>
          </div>
          <div
            v-if="taskContext.rubric?.knowledgePoints?.length"
            class="rubric-line"
          >
            <span class="rubric-label">知识点</span>
            <el-tag
              v-for="point in taskContext.rubric.knowledgePoints"
              :key="point"
              size="small"
              type="success"
              effect="plain"
            >
              {{ point }}
            </el-tag>
          </div>
        </div>
      </section>

      <section v-if="taskContext" class="panel task-script-panel">
        <div class="panel-head">
          <h2>试讲稿 / 教案</h2>
          <span>{{ lessonScript.length }} 字 · 已导入任务知识点与评分细则</span>
        </div>
        <el-input
          v-model="lessonScript"
          type="textarea"
          :rows="8"
          :disabled="!!taskContext.myTrialId"
          placeholder="可在此编写或导入教案 / 试讲稿；建议保留 [导入] [新授] [练习] [小结] [作业] 环节标记"
        />
        <div class="lesson-tpl-row">
          <el-select
            v-model="selectedTemplateId"
            placeholder="选择教案模板"
            class="lesson-tpl-select"
            :disabled="!!taskContext.myTrialId"
          >
            <el-option
              v-for="tpl in lessonTemplates"
              :key="tpl.id"
              :label="`${tpl.title}（${tpl.subject}）`"
              :value="tpl.id"
            />
          </el-select>
          <el-button
            size="small"
            :disabled="!!taskContext.myTrialId || !selectedTemplate"
            @click="applyLessonTemplate"
          >
            导入教案模板
          </el-button>
          <el-button
            size="small"
            :disabled="!!taskContext.myTrialId"
            @click="lessonScript = buildSkeleton(taskContext)"
          >
            生成试讲稿框架
          </el-button>
          <span v-if="!lessonTemplates.length" class="hint">资源库暂无教案模板</span>
        </div>
        <pre v-if="selectedTemplate?.content" class="lesson-tpl-preview">{{ selectedTemplate.content }}</pre>
        <p class="hint">
          {{
            taskContext.myTrialId
              ? '该任务已提交过试讲，可直接开始虚拟课堂或查看评测报告。'
              : '开始虚拟课堂时将自动提交试讲稿生成评测报告，再创建虚拟学生课堂并开启实时语音/姿态评测。'
          }}
        </p>
      </section>

      <section class="panel setup-panel">
        <el-select
          v-if="!taskContext"
          v-model="selectedTrialId"
          placeholder="选择试讲"
          class="trial-select"
          filterable
        >
          <el-option
            v-for="item in trials"
            :key="item.id"
            :label="`${item.taskTitle || '试讲 #' + item.id} · ${item.studentName || ''}`"
            :value="item.id"
          />
        </el-select>
        <el-tag v-else type="primary" effect="plain">
          任务绑定：{{ taskContext.clazzName }} · {{ taskContext.title }}
        </el-tag>
        <template v-if="taskContext">
          <span class="hint">实际时长</span>
          <el-input-number v-model="actualDuration" :min="1" :max="300" size="small" />
          <span class="hint">分钟</span>
        </template>
        <el-input-number v-model="studentCount" :min="1" :max="100" />
        <span class="hint">名虚拟学生</span>
        <el-select v-model="mode" class="mode-select">
          <el-option
            v-for="item in modeDict"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-button
          type="primary"
          :loading="starting"
          :disabled="!!session && session.status === 'RUNNING'"
          @click="start"
        >
          {{ taskContext && !selectedTrialId ? '提交试讲并开始虚拟课堂' : '开始虚拟课堂' }}
        </el-button>
        <el-button
          v-if="selectedTrialId && !taskContext"
          type="success"
          plain
          @click="$router.push(`/reports/${selectedTrialId}`)"
        >
          查看评测报告
        </el-button>
        <el-button
          v-if="session && session.status === 'RUNNING'"
          type="warning"
          :loading="ending"
          @click="end"
        >
          结束课堂
        </el-button>
        <el-tag v-if="session" :type="session.status === 'RUNNING' ? 'success' : 'info'">
          {{ session.status === 'RUNNING' ? '进行中' : '已结束' }}
        </el-tag>
        <el-tag v-if="session" type="info" effect="plain">
          {{ modeLabels[session.mode] ?? session.mode }} · {{ session.eventCount }} 条事件
        </el-tag>

        <div
          class="ambient-control"
          :class="{ 'is-on': ambientEnabled, 'is-unsupported': !ambientSupported }"
        >
          <span class="ambient-icon" aria-hidden="true">
            {{ ambientSupported ? (ambientEnabled ? '🔊' : '🔈') : '🔇' }}
          </span>
          <div class="ambient-copy">
            <span class="ambient-label">{{ ambientStatusText }}</span>
            <span class="ambient-hint" :class="{ 'is-warning': !ambientSupported }">
              {{ ambientHint }}
            </span>
          </div>
          <el-switch
            :model-value="ambientEnabled"
            :disabled="!ambientSupported || ambientBusy"
            :loading="ambientBusy"
            aria-label="开启或关闭氛围音"
            @change="handleAmbientToggle"
          />
          <div class="ambient-volume">
            <span class="ambient-volume-label">音量</span>
            <el-slider
              v-model="ambientVolume"
              class="ambient-volume-slider"
              :min="0"
              :max="1"
              :step="0.01"
              :disabled="!ambientSupported"
              :show-tooltip="false"
              size="small"
              aria-label="氛围音音量"
            />
            <span class="ambient-volume-value">{{ ambientVolumePercent }}%</span>
          </div>
        </div>
      </section>

      <section class="panel broadcast-panel">
        <div class="broadcast-head">
          <div>
            <h2>课堂直播（浏览器一键开播）</h2>
            <p>
              直接使用本机摄像头与麦克风开播：画面经 WebRTC（WHIP）推给流媒体服务器并转封装为 HLS，外网老师打开观看页即可实时观看；停止直播后自动归档回放。
            </p>
          </div>
          <div class="broadcast-actions">
            <el-tag :type="broadcastTagType" effect="plain">{{ broadcastTagText }}</el-tag>
            <el-button
              v-if="broadcastState !== 'live' && broadcastState !== 'connecting'"
              type="danger"
              :disabled="!selectedTrialId"
              @click="startBroadcast"
            >
              开启直播
            </el-button>
            <el-button v-else type="warning" @click="stopBroadcast()">
              {{ broadcastState === 'connecting' ? '取消开播' : '停止直播' }}
            </el-button>
          </div>
        </div>

        <el-alert
          v-if="broadcastError"
          type="warning"
          :closable="false"
          show-icon
          :title="broadcastError"
          class="broadcast-alert"
        />

        <div class="broadcast-body">
          <div class="broadcast-preview-wrap" :class="{ 'is-live': broadcastState === 'live' }">
            <video
              ref="previewVideoRef"
              class="broadcast-preview"
              muted
              autoplay
              playsinline
            ></video>
            <span v-if="broadcastState === 'live'" class="broadcast-live-badge">LIVE</span>
            <div v-if="broadcastState !== 'live'" class="broadcast-placeholder">
              {{
                broadcastState === 'connecting'
                  ? '正在连接摄像头与直播服务器…'
                  : '开启直播后在此显示本地摄像头预览'
              }}
            </div>
          </div>
          <div class="broadcast-info">
            <p v-if="selectedTrialId" class="broadcast-stream-line">
              当前直播流：<code>trial-{{ selectedTrialId }}</code>（对应试讲 #{{ selectedTrialId }}）
            </p>
            <p v-else class="hint">请先在上方选择一次试讲</p>
            <template v-if="broadcastWatchUrl">
              <p class="broadcast-link-label">观看页地址（发给老师，任何网络浏览器直接打开即可）：</p>
              <div class="broadcast-link-row">
                <el-input :model-value="broadcastWatchUrl" readonly aria-label="直播观看页地址" />
                <el-button @click="copyBroadcastUrl(broadcastWatchUrl)">复制</el-button>
              </div>
            </template>
            <p v-if="broadcastState === 'live'" class="hint">
              直播中：老师打开观看页约 5~15 秒后出现画面；保持本页面打开，讲解结束请点「停止直播」，下播后会自动归档回放。
            </p>
            <p v-else-if="broadcastState === 'connecting'" class="hint">
              正在请求摄像头/麦克风并建立 WebRTC 连接…
            </p>
            <p v-else class="hint">
              点「开启直播」会请求摄像头与麦克风权限（浏览器需 localhost 或 HTTPS）；若同时开启下方「讲解评测」，摄像头可能被占用，建议只开其一。
            </p>
          </div>
        </div>
      </section>

      <section id="live-eval-section" class="live-eval-section">
        <div class="live-eval-heading">
          <h2>师范生讲解评测（实时语音识别 + 姿态识别）</h2>
          <p>
            在虚拟课堂中同步打开摄像头和麦克风：边讲解边查看实时转写、语速、口头禅，以及直立度、走动、手势与朝向等教姿教态评分；结束后实时语音与姿态结果会写回当前试讲的正式评测报告。
          </p>
        </div>
        <LiveLecturePanel :prefill-script="lessonScript" :trial-id="selectedTrialId" />
      </section>

      <el-alert
        v-if="!taskContext && !trials.length"
        type="warning"
        :closable="false"
        show-icon
        title="暂无可选择的试讲"
      >
        <template #default>
          请先在任务列表提交一次试讲，再创建虚拟课堂。
          <el-button link type="primary" @click="$router.push('/tasks')">去任务列表</el-button>
        </template>
      </el-alert>

      <section v-if="session" class="panel scene-panel">
        <div class="panel-head">
          <h2>2D 课堂场景 · 讲台视角</h2>
          <span>黑板 · PPT 展示区 · 板书区 · 讲台</span>
        </div>
        <div class="scene-stage">
          <div class="scene-wall">
            <div class="scene-board-area">
              <div class="scene-board-head">
                <span>黑板 · 板书区</span>
                <el-button
                  v-if="canSendMessage && session.status === 'RUNNING'"
                  link
                  type="primary"
                  size="small"
                  @click="toggleBoardEdit"
                >
                  {{ boardEditing ? '完成编辑' : '编辑板书' }}
                </el-button>
              </div>
              <el-input
                v-if="boardEditing"
                v-model="boardText"
                type="textarea"
                :rows="4"
                maxlength="300"
                show-word-limit
                placeholder="输入本课板书要点（保存后同一试讲下次进入自动恢复）"
                class="board-editor"
              />
              <pre v-else class="board-content">{{
                boardText || '（暂无板书，教师可点击「编辑板书」添加本课要点）'
              }}</pre>
            </div>

            <div class="scene-ppt-area">
              <div class="scene-ppt-frame">
                <div class="scene-ppt-slide">
                  <template v-if="scenePptSlide.kind === 'cover'">
                    <p class="ppt-eyebrow">师范专业 AI 试讲台</p>
                    <h3>{{ sceneTitle }}</h3>
                    <p class="ppt-sub">{{ sceneSubtitle }}</p>
                  </template>
                  <template v-else-if="scenePptSlide.kind === 'points'">
                    <h4>本课知识点</h4>
                    <ul class="ppt-points">
                      <li v-for="point in sceneKnowledgePoints" :key="point">{{ point }}</li>
                    </ul>
                  </template>
                  <template v-else>
                    <h4>课堂环节</h4>
                    <div class="ppt-stages">
                      <button
                        v-for="(stage, index) in sceneStages"
                        :key="stage"
                        type="button"
                        class="ppt-stage"
                        :class="{ active: index === currentStageIndex }"
                        @click="currentStageIndex = index"
                      >
                        {{ stage }}
                      </button>
                    </div>
                    <p class="ppt-sub">点击环节切换「当前环节」，讲台同步显示</p>
                  </template>
                </div>
                <div class="scene-ppt-footer">
                  <el-button size="small" text @click="prevPpt">上一页</el-button>
                  <span>{{ pptIndex + 1 }} / {{ scenePptSlides.length }} · {{ scenePptSlide.label }}</span>
                  <el-button size="small" text @click="nextPpt">下一页</el-button>
                </div>
              </div>
            </div>
          </div>

          <div class="scene-podium">
            <div class="scene-lectern">
              <span class="lectern-avatar" aria-hidden="true">🧑‍🏫</span>
              <div class="lectern-copy">
                <strong>讲台 · {{ auth.user?.realName || '主讲人' }}</strong>
                <small>
                  讲台视角（面向虚拟学生） · 当前环节：{{
                    sceneStages[currentStageIndex] || '导入'
                  }}
                </small>
              </div>
            </div>
            <div class="scene-stage-floor">
              <button
                v-for="(stage, index) in sceneStages"
                :key="stage"
                type="button"
                class="floor-stage"
                :class="{ active: index === currentStageIndex }"
                @click="currentStageIndex = index"
              >
                {{ stage }}
              </button>
            </div>
          </div>
        </div>
      </section>

      <div v-if="session" class="classroom-grid">
        <section class="panel seats-panel">
          <div class="panel-head">
            <h2>{{ session.taskTitle }}</h2>
            <div class="seat-head-right">
              <span>{{
                session.status === 'ENDED'
                  ? '课堂已结束'
                  : connected
                    ? '实时连接中'
                    : reconnecting
                      ? '连接中断，正在重连…'
                      : '连接已断开'
              }}</span>
              <el-switch
                v-model="voiceEnabled"
                size="small"
                active-text="语音播报"
                aria-label="虚拟学生回答语音播报开关"
              />
            </div>
          </div>
          <div
            v-if="canSendMessage && session.status === 'RUNNING' && raisedHands.length"
            class="raised-hand-bar"
          >
            <span>举手/提问：</span>
            <el-button
              v-for="no in raisedHands"
              :key="no"
              size="small"
              type="primary"
              plain
              round
              @click="callOnStudent(no)"
            >
              {{ no }} 号 请回答
            </el-button>
          </div>
          <div
            class="seat-grid"
            :style="{ '--cols': Math.min(8, Math.max(4, Math.ceil(Math.sqrt(seats.length)))) }"
          >
            <div
              v-for="seat in seats"
              :key="seat.no"
              class="seat"
              :class="[
                behaviorClass(seat.behavior),
                {
                  selected: selectedSeatNo === seat.no,
                  selectable: canSendMessage && session.status === 'RUNNING',
                },
              ]"
              :title="`${seat.no} 号 · ${behaviorLabels[seat.behavior] ?? seat.behavior}${
                seat.content ? ' · ' + seat.content : ''
              }${canSendMessage && session.status === 'RUNNING' ? '（点击选择学生）' : ''}`"
              @click="onSeatClick(seat)"
            >
              <span class="seat-no">{{ seat.no }}</span>
              <span class="seat-face">
                {{
                  seat.behavior === 'RAISE_HAND'
                    ? '✋'
                    : seat.behavior === 'ASK'
                      ? '❓'
                      : seat.behavior === 'DISTRACT'
                        ? '😶'
                        : seat.behavior === 'WHISPER'
                          ? '💬'
                          : '🙂'
                }}
              </span>
              <span class="seat-label">{{ behaviorLabels[seat.behavior] ?? seat.behavior }}</span>
            </div>
          </div>
          <div
            v-if="canSendMessage && session.status === 'RUNNING' && selectedSeat"
            class="seat-action-bar"
          >
            <span>
              已选 <strong>{{ selectedSeat.no }} 号</strong>（{{
                behaviorLabels[selectedSeat.behavior] ?? selectedSeat.behavior
              }}）
            </span>
            <el-button size="small" type="primary" @click="callOnStudent(selectedSeat.no)">
              请回答
            </el-button>
            <el-button size="small" type="warning" @click="disciplineStudent(selectedSeat.no)">
              纪律提醒
            </el-button>
            <el-button size="small" text @click="selectedSeatNo = null">取消</el-button>
          </div>
          <div v-if="lastAnswer" class="last-answer">
            <div>
              <strong>{{ lastAnswer.studentNo }} 号学生回答：</strong>{{ lastAnswer.content }}
            </div>
            <el-button size="small" text type="primary" @click="replayLastAnswer">朗读</el-button>
          </div>
          <div class="legend">
            <span v-for="(label, key) in behaviorLabels" :key="key" class="legend-item">
              <i class="dot" :class="behaviorClass(key)"></i>{{ label }}
            </span>
          </div>
        </section>

        <section class="panel feed-panel">
          <div class="panel-head">
            <h2>行为事件流</h2>
            <span>{{ feed.length }} 条</span>
          </div>
          <div class="feed">
            <div v-for="item in feed" :key="item.key" class="feed-item" :class="item.type.toLowerCase()">
              <span class="feed-time">{{ item.time || '—' }}</span>
              <el-tag
                v-if="item.type === 'EVENT'"
                size="small"
                effect="plain"
                :type="item.behavior === 'DISTRACT' || item.behavior === 'WHISPER' ? 'warning' : 'success'"
              >
                {{ behaviorLabels[item.behavior ?? ''] ?? item.behavior }}
              </el-tag>
              <el-tag v-else-if="item.type === 'STUDENT'" size="small" effect="plain" type="primary">
                回答
              </el-tag>
              <span class="feed-text">{{ item.text }}</span>
            </div>
            <el-empty v-if="feed.length === 0" description="等待课堂事件…" :image-size="60" />
          </div>
          <div v-if="canSendMessage && session.status === 'RUNNING'" class="message-bar">
            <el-input
              v-model="teacherMessage"
              :placeholder="
                speechListening ? '正在聆听，请说话…（可点选座位请学生回答）' : '教师提醒 / 提问，如：请同学们看黑板'
              "
              maxlength="200"
              @keyup.enter="sendMessage"
            />
            <el-button
              :type="speechListening ? 'danger' : 'default'"
              :disabled="!speechInputSupported"
              :title="
                speechInputSupported
                  ? '用语音输入教师提醒 / 提问'
                  : '当前浏览器不支持语音识别（建议 Chrome / Edge）'
              "
              @click="toggleVoiceInput"
            >
              {{ speechListening ? '停止聆听' : '语音输入' }}
            </el-button>
            <el-button type="primary" @click="sendMessage">发送</el-button>
          </div>
          <p v-if="canSendMessage" class="interaction-hint">
            互动：点击座位（或举手快捷按钮）请学生回答，虚拟学生会语音播报回答；对走神 / 小声说话的学生可发「纪律提醒」。
          </p>
        </section>
      </div>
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

.live-eval-section {
  margin: 16px 0;
  scroll-margin-top: 16px;
}

/* ---- 2D 课堂场景（讲台视角 / 黑板 / 板书区 / PPT 展示区）---- */
.scene-panel {
  padding: 18px 20px;
  margin-bottom: 16px;
}

.scene-stage {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.scene-wall {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(220px, 0.85fr);
  gap: 14px;
  padding: 14px;
  background:
    linear-gradient(180deg, #f6efe3 0%, #efe4d3 62%, #e6d8c3 100%);
  border: 1px solid #e3d6c2;
  border-radius: 14px;
}

.scene-board-area {
  display: flex;
  flex-direction: column;
  min-height: 190px;
  padding: 12px 14px;
  background: #1f3b32;
  border: 6px solid #8a6a45;
  border-radius: 10px;
  box-shadow: inset 0 0 24px rgba(0, 0, 0, 0.35);
}

.scene-board-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 12px;
  letter-spacing: 1px;
  color: #cfe6d8;
}

.scene-board-head :deep(.el-button) {
  color: #e8f5ee;
}

.board-content {
  flex: 1;
  margin: 0;
  overflow: auto;
  font-family: 'KaiTi', 'STKaiti', 'Comic Sans MS', cursive;
  font-size: 16px;
  line-height: 1.9;
  color: #f2f8ee;
  white-space: pre-wrap;
  word-break: break-word;
}

.board-editor :deep(.el-textarea__inner) {
  font-size: 14px;
  line-height: 1.7;
  color: #1f3a52;
  background: #fbfdf9;
}

.scene-ppt-area {
  display: flex;
  align-items: stretch;
}

.scene-ppt-frame {
  display: flex;
  flex: 1;
  flex-direction: column;
  overflow: hidden;
  background: #fff;
  border: 1px solid #d7e3ee;
  border-radius: 12px;
  box-shadow: 0 8px 18px rgba(35, 62, 88, 0.12);
}

.scene-ppt-slide {
  display: flex;
  flex: 1;
  flex-direction: column;
  justify-content: center;
  gap: 8px;
  min-height: 150px;
  padding: 16px 18px;
  background: linear-gradient(160deg, #f7fbff 0%, #eaf4fb 100%);
}

.ppt-eyebrow {
  margin: 0;
  font-size: 11px;
  letter-spacing: 2px;
  color: #2fa5a5;
}

.scene-ppt-slide h3 {
  margin: 0;
  font-size: 18px;
  color: #14506f;
}

.scene-ppt-slide h4 {
  margin: 0;
  font-size: 14px;
  color: #14506f;
}

.ppt-sub {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: #6a8095;
}

.ppt-points {
  padding-left: 18px;
  margin: 0;
  font-size: 13px;
  line-height: 1.8;
  color: #1f3a52;
}

.ppt-stages {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ppt-stage,
.floor-stage {
  padding: 4px 10px;
  font-size: 12px;
  color: #35516b;
  cursor: pointer;
  background: #fff;
  border: 1px solid #cfe0ee;
  border-radius: 999px;
}

.ppt-stage.active,
.floor-stage.active {
  color: #fff;
  background: #2fa5a5;
  border-color: #2fa5a5;
}

.scene-ppt-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 8px;
  font-size: 12px;
  color: #8aa0b3;
  border-top: 1px solid #eef3f8;
}

.scene-podium {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  background: linear-gradient(180deg, #c99a63 0%, #a97a45 100%);
  border-radius: 12px;
  box-shadow: inset 0 2px 0 rgba(255, 255, 255, 0.25);
}

.scene-lectern {
  display: flex;
  gap: 10px;
  align-items: center;
}

.lectern-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  font-size: 20px;
  background: rgba(255, 255, 255, 0.85);
  border-radius: 50%;
}

.lectern-copy {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
  color: #2f2010;
}

.lectern-copy strong {
  font-size: 14px;
}

.lectern-copy small {
  font-size: 12px;
  color: #4d3620;
}

.scene-stage-floor {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

@media (max-width: 900px) {
  .scene-wall {
    grid-template-columns: 1fr;
  }
}

.seat-head-right {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  justify-content: flex-end;
}

.raised-hand-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  padding: 8px 10px;
  margin-bottom: 10px;
  font-size: 12px;
  color: #35516b;
  background: #eef6fd;
  border: 1px solid #d4e6f6;
  border-radius: 10px;
}

.seat-action-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  padding: 8px 10px;
  margin-top: 12px;
  font-size: 12px;
  color: #35516b;
  background: #f7fbfd;
  border: 1px solid #dce8f1;
  border-radius: 10px;
}

.seat.selectable {
  cursor: pointer;
}

.seat.selectable:hover {
  border-color: #8fb8da;
  transform: translateY(-1px);
}

.seat.selected {
  box-shadow: 0 0 0 2px #14506f inset;
}

.last-answer {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  justify-content: space-between;
  padding: 10px 12px;
  margin-top: 12px;
  font-size: 13px;
  line-height: 1.7;
  color: #1f3a52;
  background: #f4f8ff;
  border: 1px solid #d4e2f5;
  border-left: 3px solid #4078c0;
  border-radius: 10px;
}

.interaction-hint {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #8aa0b3;
}

.feed-item.student .feed-text {
  color: #1f4f8a;
}

.feed-item.student {
  background: #f6faff;
}

.broadcast-panel {
  padding: 16px 18px;
  margin-bottom: 16px;
}

.broadcast-head {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: flex-start;
  justify-content: space-between;
}

.broadcast-head h2 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #14506f;
}

.broadcast-head p {
  max-width: 760px;
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8aa0b3;
}

.broadcast-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.broadcast-alert {
  margin-top: 10px;
}

.broadcast-body {
  display: grid;
  grid-template-columns: minmax(240px, 360px) minmax(0, 1fr);
  gap: 16px;
  margin-top: 12px;
}

.broadcast-preview-wrap {
  position: relative;
  overflow: hidden;
  background: #0f1c26;
  border: 1px solid #dbe8f2;
  border-radius: 12px;
  aspect-ratio: 16 / 9;
}

.broadcast-preview-wrap.is-live {
  border-color: #e04848;
  box-shadow: 0 0 0 2px rgba(224, 72, 72, 0.15);
}

.broadcast-preview {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  transform: scaleX(-1);
}

.broadcast-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 12px;
  font-size: 12px;
  color: #9ab3c7;
  text-align: center;
}

.broadcast-live-badge {
  position: absolute;
  top: 8px;
  left: 8px;
  padding: 2px 8px;
  font-size: 11px;
  font-weight: 700;
  color: #fff;
  letter-spacing: 1px;
  background: #e04848;
  border-radius: 999px;
}

.broadcast-info {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.broadcast-stream-line {
  margin: 0;
  font-size: 13px;
  color: #1f3a52;
}

.broadcast-stream-line code,
.broadcast-info code {
  padding: 1px 6px;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #14506f;
  background: #eef5fa;
  border-radius: 6px;
}

.broadcast-link-label {
  margin: 0;
  font-size: 12px;
  color: #6a8095;
}

.broadcast-link-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.broadcast-link-row .el-input {
  flex: 1;
  min-width: 0;
}

@media (max-width: 900px) {
  .broadcast-body {
    grid-template-columns: 1fr;
  }
}

.task-context-panel {
  padding: 16px 18px;
  margin-bottom: 16px;
}

.task-context-head {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: flex-start;
  justify-content: space-between;
}

.task-context-head h2 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #14506f;
}

.task-context-meta {
  margin: 0;
  font-size: 12px;
  color: #6a8095;
}

.task-context-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.task-rubric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 10px;
}

.rubric-line {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.rubric-label {
  font-size: 12px;
  font-weight: 600;
  color: #14506f;
}

.task-script-panel {
  padding: 16px 18px;
  margin-bottom: 16px;
}

.lesson-tpl-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 10px;
}

.lesson-tpl-select {
  width: 260px;
}

.lesson-tpl-preview {
  max-height: 160px;
  padding: 10px 12px;
  margin: 10px 0 0;
  overflow: auto;
  font-size: 12px;
  line-height: 1.6;
  color: #4a647b;
  white-space: pre-wrap;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 10px;
}

.live-eval-heading {
  margin-bottom: 10px;
}

.live-eval-heading h2 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #14506f;
}

.live-eval-heading p {
  margin: 0;
  font-size: 12px;
  color: #8aa0b3;
}

.setup-panel {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  padding: 16px 18px;
  margin-bottom: 16px;
}

.trial-select {
  width: 340px;
}

.mode-select {
  width: 150px;
}

.hint {
  font-size: 12px;
  color: #8aa0b3;
}

.ambient-control {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  min-height: 44px;
  padding: 7px 12px;
  margin-left: auto;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 12px;
  transition:
    background 0.2s ease,
    border-color 0.2s ease;
}

.ambient-control.is-on {
  background: #f2fbf6;
  border-color: #cbe9da;
}

.ambient-control.is-unsupported {
  background: #fafafa;
  border-color: #edf0f3;
}

.ambient-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  font-size: 15px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 50%;
}

.ambient-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 112px;
}

.ambient-label {
  font-size: 13px;
  font-weight: 600;
  color: #1f3a52;
}

.ambient-hint {
  font-size: 11px;
  color: #8aa0b3;
}

.ambient-hint.is-warning {
  color: #d28b2f;
}

.ambient-control .el-switch {
  flex: none;
}

.ambient-volume {
  display: flex;
  gap: 7px;
  align-items: center;
  width: 178px;
  padding-left: 10px;
  border-left: 1px dashed #dce8f1;
}

.ambient-volume-label {
  font-size: 12px;
  color: #6a8095;
  white-space: nowrap;
}

.ambient-volume-slider {
  flex: 1;
  min-width: 72px;
}

.ambient-volume-value {
  width: 32px;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
  color: #8aa0b3;
  text-align: right;
}

@media (max-width: 1080px) {
  .ambient-control {
    width: 100%;
    margin-left: 0;
  }
}

@media (max-width: 720px) {
  .ambient-volume {
    flex: 1 1 100%;
    width: auto;
    padding-top: 8px;
    padding-left: 0;
    border-top: 1px dashed #dce8f1;
    border-left: 0;
  }
}

.classroom-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 0.75fr);
  gap: 16px;
  align-items: start;
}

.seats-panel,
.feed-panel {
  padding: 18px 20px;
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 14px;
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

.seat-grid {
  display: grid;
  grid-template-columns: repeat(var(--cols), minmax(0, 1fr));
  gap: 10px;
}

.seat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  align-items: center;
  padding: 10px 6px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
  transition: all 0.3s ease;
}

.seat-face {
  font-size: 20px;
}

.seat-no {
  font-size: 10px;
  color: #9aacbc;
}

.seat-label {
  font-size: 11px;
  color: #6a8095;
}

.seat-focus {
  background: #eef8f2;
  border-color: #c8e8d7;
}

.seat-distract {
  background: #fff5e8;
  border-color: #f3d9b5;
}

.seat-raise_hand {
  background: #eaf3ff;
  border-color: #c2daf8;
  transform: translateY(-2px);
}

.seat-ask {
  background: #f1edff;
  border-color: #d6ccf5;
  transform: translateY(-2px);
}

.seat-whisper {
  background: #fffbe6;
  border-color: #f0e3a5;
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  padding-top: 14px;
  margin-top: 14px;
  border-top: 1px dashed #e6eef5;
}

.legend-item {
  display: flex;
  gap: 6px;
  align-items: center;
  font-size: 12px;
  color: #6a8095;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.dot.seat-focus {
  background: #2fa56a;
}

.dot.seat-distract {
  background: #e6a23c;
}

.dot.seat-raise_hand {
  background: #4f8fd8;
}

.dot.seat-ask {
  background: #8b6fd8;
}

.dot.seat-whisper {
  background: #d4b106;
}

.feed {
  max-height: 460px;
  overflow-y: auto;
}

.feed-item {
  display: flex;
  gap: 8px;
  align-items: baseline;
  padding: 8px 0;
  border-bottom: 1px solid #f0f4f8;
  font-size: 12px;
  color: #4a647b;
}

.feed-time {
  flex: 0 0 66px;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 10px;
  color: #9aacbc;
}

.feed-text {
  line-height: 1.55;
}

.feed-item.system .feed-text {
  color: #2fa5a5;
}

.feed-item.teacher .feed-text {
  color: #14506f;
  font-weight: 600;
}

.message-bar {
  display: flex;
  gap: 8px;
  padding-top: 12px;
  margin-top: 12px;
  border-top: 1px dashed #e6eef5;
}

/* lg：座位区与事件流上下排 */
@media (max-width: 1200px) {
  .classroom-grid {
    grid-template-columns: 1fr;
  }
}

/* md：座位格数由 8 以内降为 6，事件流高度收紧 */
@media (max-width: 900px) {
  .seat-grid {
    grid-template-columns: repeat(6, minmax(0, 1fr));
  }

  .feed {
    max-height: 360px;
  }
}

/* sm：配置项整行、座位 4 列、消息栏可换行，避免触控目标过小 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .setup-panel {
    padding: 14px;
  }

  .trial-select,
  .mode-select {
    width: 100%;
  }

  .seats-panel,
  .feed-panel {
    padding: 16px;
  }

  .seat-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 8px;
  }

  .seat {
    padding: 8px 4px;
  }

  .feed {
    max-height: 300px;
  }

  .message-bar {
    flex-wrap: wrap;
  }

  .message-bar .el-input {
    flex: 1 1 100%;
    min-width: 0;
  }

  .message-bar .el-button {
    width: 100%;
  }

  .legend {
    gap: 10px;
  }
}
</style>
