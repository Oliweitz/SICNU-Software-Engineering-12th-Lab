<script setup lang="ts">
/**
 * 浏览器端试讲录制组件：摄像头 + 麦克风 + 可选屏幕共享，实时合成画中画视频并上传。
 *
 * 合成链路：<canvas 1280x720> 逐帧绘制（主画面 → 板书 → 人像 → 水印）
 *           → canvas.captureStream(25) + 混音后的 MediaStreamAudioDestinationNode
 *           → MediaRecorder(webm/vp9|vp8) → Blob → 上传（XHR 带进度）
 *
 * 状态机：idle → previewing → recording ⇄ paused → uploading → done
 *        （停止录制但没有试讲 id / 上传失败时回到 previewing，文件保留可重试）
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadTrialMediaWithProgress } from '../api/trial'

type RecorderState = 'idle' | 'previewing' | 'recording' | 'paused' | 'uploading' | 'done'
type LayoutMode = 'pip' | 'split' | 'person' | 'screen'
type AlertType = 'info' | 'warning' | 'error' | 'success'

interface Rect {
  x: number
  y: number
  w: number
  h: number
}

interface Point {
  x: number
  y: number
}

const props = withDefaults(
  defineProps<{
    /** 试讲 id：为空时只能录制，生成试讲记录后再上传 */
    trialId?: number | null
  }>(),
  { trialId: null },
)

const emit = defineEmits<{
  (event: 'recorded', payload: { sizeBytes: number; durationSeconds: number }): void
  /** 录制 / 上传进行中，或存在未上传的录制文件：父级据此锁住「上传文件 / 在线录制」切换，避免录制丢失 */
  (event: 'lock', locked: boolean): void
}>()

const CANVAS_WIDTH = 1280
const CANVAS_HEIGHT = 720
const PIP_WIDTH = 320
const PIP_HEIGHT = 240
const PIP_MARGIN = 24
const FRAME_RATE = 25
const VIDEO_BITRATE = 1_500_000
const TIMESLICE_MS = 1000
/** 10 分钟硬上限，到点自动结束录制 */
const MAX_SECONDS = 600
/** 提前 1 分钟给出时长 warning */
const WARN_SECONDS = 540
/** 接近 200MB 时提示 */
const WARN_BYTES = 180 * 1024 * 1024
const MIME_CANDIDATES = [
  'video/webm;codecs=vp9,opus',
  'video/webm;codecs=vp8,opus',
  'video/webm',
]

const LAYOUT_OPTIONS: Array<{ label: string; value: LayoutMode }> = [
  { label: '画中画', value: 'pip' },
  { label: '左右分屏', value: 'split' },
  { label: '仅人像', value: 'person' },
  { label: '仅屏幕', value: 'screen' },
]

const STATE_LABELS: Record<RecorderState, string> = {
  idle: '未开启',
  previewing: '预览中',
  recording: '录制中',
  paused: '已暂停',
  uploading: '上传中',
  done: '已完成',
}

const mainCanvasRef = ref<HTMLCanvasElement | null>(null)
const boardCanvasRef = ref<HTMLCanvasElement | null>(null)
const personVideoRef = ref<HTMLVideoElement | null>(null)
const screenVideoRef = ref<HTMLVideoElement | null>(null)

const state = ref<RecorderState>('idle')
const layout = ref<LayoutMode>('pip')
const alertType = ref<AlertType>('info')
const alertText = ref('')
const cameras = ref<MediaDeviceInfo[]>([])
const microphones = ref<MediaDeviceInfo[]>([])
const cameraId = ref('')
const microphoneId = ref('')
const personReady = ref(false)
const screenSharing = ref(false)
const micLevel = ref(0)
const elapsed = ref(0)
const recordedBytes = ref(0)
const uploadPercent = ref(0)
const uploadError = ref('')
const pendingFile = ref<File | null>(null)
const pendingSize = ref(0)
const pendingDuration = ref(0)
const penColor = ref('#1b6b93')
const penWidth = ref(4)

const stateLabel = computed(() => {
  if (state.value === 'previewing' && pendingFile.value) return '待上传'
  return STATE_LABELS[state.value]
})

const stateTagType = computed<'primary' | 'success' | 'warning' | 'info' | 'danger'>(() => {
  switch (state.value) {
    case 'recording':
      return 'danger'
    case 'paused':
      return 'warning'
    case 'uploading':
      return 'primary'
    case 'done':
      return 'success'
    default:
      return 'info'
  }
})

/** 录制 / 上传期间所有设备与布局控件都锁住，避免轨道被换掉导致录制中断 */
const isBusy = computed(
  () => state.value === 'recording' || state.value === 'paused' || state.value === 'uploading',
)
const canStartRecording = computed(
  () => state.value === 'previewing' && pendingFile.value === null,
)
const showSizeWarning = computed(
  () => recordedBytes.value >= WARN_BYTES && (state.value === 'recording' || state.value === 'paused'),
)

let personStream: MediaStream | null = null
let screenStream: MediaStream | null = null
let audioContext: AudioContext | null = null
let audioDestination: MediaStreamAudioDestinationNode | null = null
let analyser: AnalyserNode | null = null
let micSource: MediaStreamAudioSourceNode | null = null
let screenAudioSource: MediaStreamAudioSourceNode | null = null
let canvasStream: MediaStream | null = null
let recorder: MediaRecorder | null = null
let chunks: Blob[] = []
let rafId: number | null = null
let tickTimer: number | null = null
let levelTimer: number | null = null
let recordStartedAt = 0
let pausedAccumMs = 0
let pauseStartedAt = 0
let uploadAbort: AbortController | null = null
let boardDrawing = false
let boardLastPoint: Point | null = null
let warnedDuration = false
let warnedSize = false
let beforeUnloadBound = false
let disposed = false

// ---------------------------------------------------------------- 工具函数

function messageOf(error: unknown): string {
  if (error instanceof Error && error.message) return error.message
  return typeof error === 'string' ? error : '操作失败'
}

function describeMediaError(error: unknown): string {
  if (error instanceof DOMException) {
    switch (error.name) {
      case 'NotAllowedError':
      case 'SecurityError':
        return '权限被拒绝（请在浏览器地址栏允许摄像头/麦克风后重试）'
      case 'NotFoundError':
      case 'DevicesNotFoundError':
        return '未检测到摄像头或麦克风设备'
      case 'NotReadableError':
      case 'TrackStartError':
        return '设备被其他程序占用或无法读取'
      case 'OverconstrainedError':
        return '设备不支持请求的分辨率或参数'
      case 'AbortError':
        return '已取消或多次请求被浏览器中止'
      default:
        return `${error.name}: ${error.message}`
    }
  }
  return messageOf(error)
}

function formatDuration(seconds: number): string {
  const safe = Math.max(0, Math.floor(seconds))
  const minute = Math.floor(safe / 60)
  const second = safe % 60
  return `${String(minute).padStart(2, '0')}:${String(second).padStart(2, '0')}`
}

function formatSize(bytes: number): string {
  if (bytes <= 0) return '0 MB'
  const mb = bytes / (1024 * 1024)
  if (mb >= 1) return `${mb.toFixed(1)} MB`
  return `${Math.max(1, Math.round(bytes / 1024))} KB`
}

function setAlert(type: AlertType, text: string) {
  alertType.value = type
  alertText.value = text
}

// ---------------------------------------------------------------- 画布绘制

function context2d(canvas: HTMLCanvasElement | null): CanvasRenderingContext2D | null {
  return canvas ? canvas.getContext('2d') : null
}

/** 按 cover 裁切绘制，保证人像 / 屏幕画面不变形 */
function drawCover(
  ctx: CanvasRenderingContext2D,
  source: HTMLVideoElement | HTMLCanvasElement,
  rect: Rect,
) {
  const sourceWidth =
    source instanceof HTMLVideoElement ? source.videoWidth : source.width
  const sourceHeight =
    source instanceof HTMLVideoElement ? source.videoHeight : source.height
  if (!sourceWidth || !sourceHeight) return
  const scale = Math.max(rect.w / sourceWidth, rect.h / sourceHeight)
  const drawWidth = sourceWidth * scale
  const drawHeight = sourceHeight * scale
  ctx.drawImage(
    source,
    rect.x + (rect.w - drawWidth) / 2,
    rect.y + (rect.h - drawHeight) / 2,
    drawWidth,
    drawHeight,
  )
}

/** 按 contain 绘制（板书整页保留，不裁切） */
function drawContain(
  ctx: CanvasRenderingContext2D,
  source: HTMLVideoElement | HTMLCanvasElement,
  rect: Rect,
) {
  const sourceWidth = source instanceof HTMLVideoElement ? source.videoWidth : source.width
  const sourceHeight = source instanceof HTMLVideoElement ? source.videoHeight : source.height
  if (!sourceWidth || !sourceHeight) return
  const scale = Math.min(rect.w / sourceWidth, rect.h / sourceHeight)
  const drawWidth = sourceWidth * scale
  const drawHeight = sourceHeight * scale
  ctx.drawImage(
    source,
    rect.x + (rect.w - drawWidth) / 2,
    rect.y + (rect.h - drawHeight) / 2,
    drawWidth,
    drawHeight,
  )
}

function videoReady(video: HTMLVideoElement | null): video is HTMLVideoElement {
  return Boolean(video && video.readyState >= 2 && video.videoWidth > 0)
}

/** 主画面：屏幕共享优先，未共享时用白底（板书随后叠加） */
function drawMain(ctx: CanvasRenderingContext2D, rect: Rect) {
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(rect.x, rect.y, rect.w, rect.h)
  const screen = screenVideoRef.value
  if (screenSharing.value && videoReady(screen)) {
    drawCover(ctx, screen, rect)
  }
}

/** 板书图层叠加（主画面之上、人像之下） */
function drawBoard(ctx: CanvasRenderingContext2D, rect: Rect) {
  const board = boardCanvasRef.value
  if (!board) return
  if (rect.w === CANVAS_WIDTH && rect.h === CANVAS_HEIGHT) {
    // 主画面与白板同比例时直接铺满，避免出现白边
    ctx.drawImage(board, rect.x, rect.y, rect.w, rect.h)
    return
  }
  drawContain(ctx, board, rect)
}

function drawPerson(ctx: CanvasRenderingContext2D, rect: Rect) {
  const video = personVideoRef.value
  ctx.save()
  ctx.beginPath()
  ctx.rect(rect.x, rect.y, rect.w, rect.h)
  ctx.clip()
  if (videoReady(video)) {
    drawCover(ctx, video, rect)
  } else {
    ctx.fillStyle = '#22313d'
    ctx.fillRect(rect.x, rect.y, rect.w, rect.h)
    ctx.fillStyle = 'rgba(255, 255, 255, 0.72)'
    ctx.font = '400 22px "Microsoft YaHei", system-ui, sans-serif'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.fillText('摄像头未开启', rect.x + rect.w / 2, rect.y + rect.h / 2)
    ctx.textAlign = 'left'
  }
  ctx.restore()
  ctx.strokeStyle = 'rgba(255, 255, 255, 0.88)'
  ctx.lineWidth = 3
  ctx.strokeRect(rect.x + 1.5, rect.y + 1.5, rect.w - 3, rect.h - 3)
}

/** 左上角「● 录制中 mm:ss」水印 */
function drawWatermark(ctx: CanvasRenderingContext2D) {
  if (state.value !== 'recording' && state.value !== 'paused') return
  const paused = state.value === 'paused'
  const text = `${paused ? '已暂停' : '录制中'} ${formatDuration(elapsed.value)}`
  ctx.save()
  ctx.font = '600 26px "Microsoft YaHei", system-ui, sans-serif'
  const textWidth = ctx.measureText(text).width
  const boxWidth = textWidth + 66
  const boxHeight = 48
  const boxX = 24
  const boxY = 24
  ctx.fillStyle = 'rgba(10, 24, 34, 0.62)'
  ctx.beginPath()
  ctx.roundRect(boxX, boxY, boxWidth, boxHeight, 12)
  ctx.fill()
  ctx.beginPath()
  ctx.arc(boxX + 26, boxY + boxHeight / 2, 8, 0, Math.PI * 2)
  ctx.fillStyle = paused ? '#e6a23c' : '#ff4d4f'
  ctx.fill()
  ctx.fillStyle = '#ffffff'
  ctx.textBaseline = 'middle'
  ctx.fillText(text, boxX + 44, boxY + boxHeight / 2 + 1)
  ctx.restore()
}

function renderFrame() {
  const ctx = context2d(mainCanvasRef.value)
  if (!ctx) return
  ctx.fillStyle = '#0f1c26'
  ctx.fillRect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT)

  const full: Rect = { x: 0, y: 0, w: CANVAS_WIDTH, h: CANVAS_HEIGHT }
  if (state.value === 'idle') {
    ctx.fillStyle = 'rgba(255, 255, 255, 0.66)'
    ctx.font = '400 28px "Microsoft YaHei", system-ui, sans-serif'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.fillText('点击「开启摄像头」后开始预览', CANVAS_WIDTH / 2, CANVAS_HEIGHT / 2)
    ctx.textAlign = 'left'
    return
  }

  if (layout.value === 'split') {
    const leftHalf: Rect = { x: 0, y: 0, w: CANVAS_WIDTH / 2, h: CANVAS_HEIGHT }
    drawMain(ctx, leftHalf)
    drawBoard(ctx, leftHalf)
    drawPerson(ctx, { x: CANVAS_WIDTH / 2, y: 0, w: CANVAS_WIDTH / 2, h: CANVAS_HEIGHT })
  } else if (layout.value === 'person') {
    drawPerson(ctx, full)
  } else if (layout.value === 'screen') {
    drawMain(ctx, full)
    drawBoard(ctx, full)
  } else {
    drawMain(ctx, full)
    drawBoard(ctx, full)
    drawPerson(ctx, {
      x: CANVAS_WIDTH - PIP_WIDTH - PIP_MARGIN,
      y: CANVAS_HEIGHT - PIP_HEIGHT - PIP_MARGIN,
      w: PIP_WIDTH,
      h: PIP_HEIGHT,
    })
  }
  drawWatermark(ctx)
}

function startDrawLoop() {
  if (rafId !== null) return
  const step = () => {
    rafId = window.requestAnimationFrame(step)
    renderFrame()
  }
  rafId = window.requestAnimationFrame(step)
}

function stopDrawLoop() {
  if (rafId !== null) {
    window.cancelAnimationFrame(rafId)
    rafId = null
  }
}

// ---------------------------------------------------------------- 板书白板

function resetBoard() {
  const canvas = boardCanvasRef.value
  const ctx = context2d(canvas)
  if (!canvas || !ctx) return
  // 画布保持透明：未共享屏幕时叠加在白底主画面上，共享屏幕时作为透明批注层
  ctx.clearRect(0, 0, canvas.width, canvas.height)
}

function boardPoint(event: PointerEvent): Point | null {
  const canvas = boardCanvasRef.value
  if (!canvas) return null
  const rect = canvas.getBoundingClientRect()
  if (!rect.width || !rect.height) return null
  return {
    x: (event.clientX - rect.left) * (canvas.width / rect.width),
    y: (event.clientY - rect.top) * (canvas.height / rect.height),
  }
}

function onBoardPointerDown(event: PointerEvent) {
  // 录制中依然允许板书（板书就是主画面内容），只有未开启设备时禁用
  if (state.value === 'idle') return
  const point = boardPoint(event)
  if (!point) return
  boardDrawing = true
  boardLastPoint = point
  const canvas = event.currentTarget as HTMLCanvasElement | null
  canvas?.setPointerCapture(event.pointerId)
  const ctx = context2d(boardCanvasRef.value)
  if (!ctx) return
  ctx.beginPath()
  ctx.arc(point.x, point.y, penWidth.value / 2, 0, Math.PI * 2)
  ctx.fillStyle = penColor.value
  ctx.fill()
  event.preventDefault()
}

function onBoardPointerMove(event: PointerEvent) {
  if (!boardDrawing || !boardLastPoint) return
  const point = boardPoint(event)
  const ctx = context2d(boardCanvasRef.value)
  if (!point || !ctx) return
  ctx.strokeStyle = penColor.value
  ctx.lineWidth = penWidth.value
  ctx.lineCap = 'round'
  ctx.lineJoin = 'round'
  ctx.beginPath()
  ctx.moveTo(boardLastPoint.x, boardLastPoint.y)
  ctx.lineTo(point.x, point.y)
  ctx.stroke()
  boardLastPoint = point
}

function onBoardPointerEnd(event: PointerEvent) {
  boardDrawing = false
  boardLastPoint = null
  const canvas = event.currentTarget as HTMLCanvasElement | null
  if (canvas?.hasPointerCapture(event.pointerId)) {
    canvas.releasePointerCapture(event.pointerId)
  }
}

// ---------------------------------------------------------------- 设备与音频

async function refreshDevices() {
  if (!navigator.mediaDevices?.enumerateDevices) return
  try {
    const devices = await navigator.mediaDevices.enumerateDevices()
    cameras.value = devices.filter((device) => device.kind === 'videoinput')
    microphones.value = devices.filter((device) => device.kind === 'audioinput')
    if (!cameraId.value && cameras.value.length) cameraId.value = cameras.value[0].deviceId
    if (!microphoneId.value && microphones.value.length) {
      microphoneId.value = microphones.value[0].deviceId
    }
  } catch {
    // 设备枚举失败不阻塞录制，仍可用浏览器默认设备
  }
}

function ensureAudioGraph(): boolean {
  if (audioContext && audioDestination && analyser) {
    if (audioContext.state === 'suspended') void audioContext.resume()
    return true
  }
  if (typeof AudioContext === 'undefined') return false
  audioContext = new AudioContext()
  audioDestination = audioContext.createMediaStreamDestination()
  analyser = audioContext.createAnalyser()
  analyser.fftSize = 1024
  analyser.smoothingTimeConstant = 0.6
  return true
}

function startLevelMeter() {
  if (levelTimer !== null) return
  levelTimer = window.setInterval(() => {
    if (!analyser) {
      micLevel.value = 0
      return
    }
    const buffer = new Float32Array(analyser.fftSize)
    analyser.getFloatTimeDomainData(buffer)
    let sum = 0
    for (let index = 0; index < buffer.length; index += 1) {
      sum += buffer[index] * buffer[index]
    }
    const rms = Math.sqrt(sum / buffer.length)
    micLevel.value = Math.min(100, Math.max(0, Math.round(rms * 420)))
  }, 100)
}

/** 把麦克风音轨接到混音目标（不连 audioContext.destination，避免回授啸叫） */
function attachMic(stream: MediaStream) {
  if (!ensureAudioGraph() || !audioContext || !audioDestination || !analyser) return
  micSource?.disconnect()
  micSource = null
  if (stream.getAudioTracks().length === 0) return
  micSource = audioContext.createMediaStreamSource(stream)
  micSource.connect(audioDestination)
  micSource.connect(analyser)
  startLevelMeter()
}

function attachScreenAudio(stream: MediaStream) {
  if (!ensureAudioGraph() || !audioContext || !audioDestination) return
  screenAudioSource?.disconnect()
  screenAudioSource = null
  if (stream.getAudioTracks().length === 0) return
  screenAudioSource = audioContext.createMediaStreamSource(stream)
  screenAudioSource.connect(audioDestination)
}

function watchTrackEnded(stream: MediaStream) {
  stream.getVideoTracks().forEach((track) => {
    track.addEventListener('ended', () => {
      personReady.value = false
      setAlert('warning', '摄像头已断开，主画面改用板书白板；请重新连接设备或改用文件上传')
    })
  })
  stream.getAudioTracks().forEach((track) => {
    track.addEventListener('ended', () => {
      setAlert('warning', '麦克风已断开，录制中的声音可能中断；请重新连接设备后重新录制')
    })
  })
}

function replacePersonStream(stream: MediaStream) {
  personStream?.getTracks().forEach((track) => track.stop())
  personStream = stream
  const video = personVideoRef.value
  if (video) {
    video.srcObject = stream
    void video.play().catch(() => undefined)
  }
  personReady.value = stream.getVideoTracks().length > 0
  attachMic(stream)
  watchTrackEnded(stream)
}

/**
 * 打开摄像头 + 麦克风。
 * 组合约束失败时分别尝试，允许「只录人像」「只录屏幕 + 白板」等降级场景。
 */
async function openPersonStream(): Promise<void> {
  const videoConstraints: MediaTrackConstraints = { width: { ideal: 640 }, height: { ideal: 480 } }
  if (cameraId.value) videoConstraints.deviceId = { exact: cameraId.value }
  const audioConstraints: MediaTrackConstraints = {
    echoCancellation: true,
    noiseSuppression: true,
  }
  if (microphoneId.value) audioConstraints.deviceId = { exact: microphoneId.value }

  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      video: videoConstraints,
      audio: audioConstraints,
    })
    replacePersonStream(stream)
    return
  } catch (error) {
    const reason = describeMediaError(error)
    const merged = new MediaStream()
    let videoError = ''
    let audioError = ''
    try {
      const videoOnly = await navigator.mediaDevices.getUserMedia({ video: videoConstraints })
      videoOnly.getVideoTracks().forEach((track) => merged.addTrack(track))
    } catch (videoErr) {
      videoError = describeMediaError(videoErr)
    }
    try {
      const audioOnly = await navigator.mediaDevices.getUserMedia({ audio: audioConstraints })
      audioOnly.getAudioTracks().forEach((track) => merged.addTrack(track))
    } catch (audioErr) {
      audioError = describeMediaError(audioErr)
    }
    if (merged.getTracks().length === 0) {
      throw new Error(
        `无法访问摄像头和麦克风：${videoError || reason}；${audioError || reason}`,
        { cause: error },
      )
    }
    replacePersonStream(merged)
    setAlert('warning', `未能同时打开摄像头与麦克风（${videoError || audioError}），将使用可用设备继续`)
  }
}

async function startPreview() {
  if (!navigator.mediaDevices?.getUserMedia) {
    setAlert(
      'error',
      '当前浏览器不支持摄像头/麦克风采集，请改用「上传文件」方式，或使用最新版 Chrome / Edge',
    )
    return
  }
  if (!window.isSecureContext) {
    setAlert(
      'error',
      '当前页面不是安全上下文：请使用 https 或 localhost 打开，或改用文件上传',
    )
    return
  }
  try {
    await openPersonStream()
    await refreshDevices()
    navigator.mediaDevices.addEventListener('devicechange', handleDeviceChange)
    state.value = 'previewing'
    setAlert('info', '设备已就绪。可共享屏幕作为主画面，未共享时使用板书白板。')
    startDrawLoop()
  } catch (error) {
    setAlert(
      'error',
      `${messageOf(error)}。请检查浏览器权限，或改用「上传文件」方式提交试讲音视频。`,
    )
  }
}

async function handleDeviceChange() {
  await refreshDevices()
  if (state.value === 'previewing' || state.value === 'recording' || state.value === 'paused') {
    ElMessage.warning('检测到音视频设备变化，如画面或声音异常请重新选择设备')
  }
}

async function switchDevice() {
  if (!personStream || isBusy.value) return
  try {
    await openPersonStream()
    await refreshDevices()
    setAlert('info', '已切换采集设备')
  } catch (error) {
    setAlert('error', `切换设备失败：${messageOf(error)}`)
  }
}

// ---------------------------------------------------------------- 屏幕共享

function stopScreenShare() {
  screenStream?.getTracks().forEach((track) => track.stop())
  screenStream = null
  screenAudioSource?.disconnect()
  screenAudioSource = null
  const video = screenVideoRef.value
  if (video) video.srcObject = null
  screenSharing.value = false
}

function handleScreenShareEnded() {
  const wasSharing = screenSharing.value
  stopScreenShare()
  if (!wasSharing) return
  setAlert('warning', '屏幕共享已停止，已切回白板，录制继续')
  if (state.value === 'recording' || state.value === 'paused') {
    ElMessage.warning('屏幕共享已停止，已切回白板，录制继续')
  }
}

async function startScreenShare() {
  if (!navigator.mediaDevices?.getDisplayMedia) {
    setAlert('warning', '当前浏览器不支持屏幕共享（需要 https 或 localhost），将使用板书白板作为主画面')
    return
  }
  if (!window.isSecureContext) {
    setAlert(
      'warning',
      '屏幕共享需要 https 或 localhost 环境，当前将以板书白板作为主画面（不影响人像录制）',
    )
    return
  }
  try {
    let stream: MediaStream
    try {
      stream = await navigator.mediaDevices.getDisplayMedia({
        video: { frameRate: FRAME_RATE },
        audio: true,
      })
    } catch {
      // 部分环境不允许捕获系统音频，退回纯视频共享
      stream = await navigator.mediaDevices.getDisplayMedia({ video: true })
    }
    stopScreenShare()
    screenStream = stream
    const video = screenVideoRef.value
    if (video) {
      video.srcObject = stream
      void video.play().catch(() => undefined)
    }
    screenSharing.value = true
    stream.getVideoTracks().forEach((track) => track.addEventListener('ended', handleScreenShareEnded))
    attachScreenAudio(stream)
    setAlert('info', '屏幕共享已开始：主画面为共享内容，板书会叠加在画面之上')
  } catch (error) {
    setAlert('warning', `未能开始屏幕共享（${describeMediaError(error)}），继续使用板书白板`)
  }
}

// ---------------------------------------------------------------- 录制

function pickMimeType(): string {
  if (typeof MediaRecorder === 'undefined') return ''
  for (const candidate of MIME_CANDIDATES) {
    if (MediaRecorder.isTypeSupported(candidate)) return candidate
  }
  return ''
}

function computeElapsedSeconds(): number {
  if (!recordStartedAt) return 0
  const now = performance.now()
  const extraPause = state.value === 'paused' && pauseStartedAt ? now - pauseStartedAt : 0
  return Math.floor((now - recordStartedAt - pausedAccumMs - extraPause) / 1000)
}

function startTicker() {
  stopTicker()
  tickTimer = window.setInterval(() => {
    if (state.value !== 'recording') return
    elapsed.value = computeElapsedSeconds()
    if (elapsed.value >= MAX_SECONDS) {
      ElMessage.warning('已达 10 分钟录制上限，正在自动结束录制')
      stopRecording(true)
      return
    }
    if (elapsed.value >= WARN_SECONDS && !warnedDuration) {
      warnedDuration = true
      ElMessage.warning('录制已超过 9 分钟，接近 10 分钟上限，请尽快结束录制')
    }
  }, 1000)
}

function stopTicker() {
  if (tickTimer !== null) {
    window.clearInterval(tickTimer)
    tickTimer = null
  }
}

function startRecording() {
  const canvas = mainCanvasRef.value
  if (!canvas) return
  if (typeof MediaRecorder === 'undefined') {
    setAlert('error', '当前浏览器不支持 MediaRecorder，请改用「上传文件」方式提交试讲音视频')
    return
  }
  const mimeType = pickMimeType()
  if (!mimeType) {
    setAlert(
      'error',
      '当前浏览器不支持 WebM 录制（多见于 Safari），请改用「上传文件」方式或使用 Chrome / Edge',
    )
    return
  }
  try {
    const captured = canvas.captureStream(FRAME_RATE)
    canvasStream = captured
    const tracks: MediaStreamTrack[] = [...captured.getVideoTracks()]
    if (audioDestination) tracks.push(...audioDestination.stream.getAudioTracks())
    const mixed = new MediaStream(tracks)
    let active: MediaRecorder
    try {
      active = new MediaRecorder(mixed, { mimeType, videoBitsPerSecond: VIDEO_BITRATE })
    } catch {
      // 个别实现不支持 mimeType / 码率选项，退回默认构造（仍为 WebM）
      active = new MediaRecorder(mixed)
    }
    recorder = active
    chunks = []
    recordedBytes.value = 0
    warnedDuration = false
    warnedSize = false
    active.ondataavailable = (event: BlobEvent) => {
      if (event.data.size === 0) return
      chunks.push(event.data)
      recordedBytes.value += event.data.size
      if (recordedBytes.value >= WARN_BYTES && !warnedSize) {
        warnedSize = true
        ElMessage.warning('录制文件已接近 200MB，建议尽快结束录制，避免上传失败')
      }
    }
    active.onstop = handleRecorderStop
    active.onerror = () => {
      setAlert('error', '录制过程中出现错误，已停止录制')
      stopRecording(false)
    }
    active.start(TIMESLICE_MS)

    recordStartedAt = performance.now()
    pausedAccumMs = 0
    pauseStartedAt = 0
    elapsed.value = 0
    state.value = 'recording'
    startTicker()
    bindBeforeUnload()
    setAlert('info', '正在录制：可用「暂停」临时中断，结束后会自动上传到本次试讲')
  } catch (error) {
    canvasStream?.getTracks().forEach((track) => track.stop())
    canvasStream = null
    recorder = null
    setAlert('error', `无法开始录制：${messageOf(error)}，请改用「上传文件」方式`)
  }
}

function pauseRecording() {
  if (state.value !== 'recording' || !recorder) return
  recorder.pause()
  pauseStartedAt = performance.now()
  state.value = 'paused'
}

function resumeRecording() {
  if (state.value !== 'paused' || !recorder) return
  recorder.resume()
  if (pauseStartedAt) {
    pausedAccumMs += performance.now() - pauseStartedAt
    pauseStartedAt = 0
  }
  state.value = 'recording'
}

function stopRecording(auto: boolean) {
  if (!recorder || recorder.state === 'inactive') return
  if (state.value === 'paused' && pauseStartedAt) {
    pausedAccumMs += performance.now() - pauseStartedAt
    pauseStartedAt = 0
  }
  elapsed.value = computeElapsedSeconds()
  stopTicker()
  try {
    recorder.stop()
  } catch {
    setAlert('error', '结束录制失败，请刷新页面后重试')
  }
  if (auto) setAlert('warning', '已达到 10 分钟录制上限，录制已自动结束，正在准备上传')
}

function handleRecorderStop() {
  if (disposed) return
  const blob = new Blob(chunks, { type: 'video/webm' })
  chunks = []
  canvasStream?.getTracks().forEach((track) => track.stop())
  canvasStream = null
  recorder = null

  if (blob.size === 0) {
    setAlert('error', '没有录到有效画面（可能设备未就绪），请重新录制或改用「上传文件」')
    state.value = personStream ? 'previewing' : 'idle'
    unbindBeforeUnload()
    return
  }

  pendingFile.value = new File([blob], `trial-${props.trialId ?? 'draft'}-${Date.now()}.webm`, {
    type: 'video/webm',
  })
  pendingSize.value = blob.size
  pendingDuration.value = elapsed.value
  uploadError.value = ''

  if (props.trialId) {
    void uploadPending()
    return
  }
  state.value = 'previewing'
  setAlert(
    'info',
    '录制已完成。提交试讲生成试讲记录后会自动上传该视频（也可稍后手动点击上传）',
  )
}

function resetRecording() {
  pendingFile.value = null
  pendingSize.value = 0
  pendingDuration.value = 0
  recordedBytes.value = 0
  uploadPercent.value = 0
  uploadError.value = ''
  elapsed.value = 0
  state.value = personStream ? 'previewing' : 'idle'
  unbindBeforeUnload()
  setAlert('info', '已清除上一段录制，可重新开始')
}

// ---------------------------------------------------------------- 上传

function cancelUpload() {
  uploadAbort?.abort()
}

async function uploadPending(trialId?: number): Promise<boolean> {
  const file = pendingFile.value
  const id = trialId ?? props.trialId
  if (!file) return false
  if (state.value === 'uploading') return false
  if (!id) {
    setAlert('warning', '还没有试讲记录：请先提交试讲稿生成记录，再上传录制视频')
    return false
  }
  const controller = new AbortController()
  uploadAbort = controller
  state.value = 'uploading'
  uploadPercent.value = 0
  uploadError.value = ''
  bindBeforeUnload()
  try {
    await uploadTrialMediaWithProgress(
      id,
      'video',
      file,
      (percent) => {
        uploadPercent.value = percent
      },
      controller.signal,
    )
    uploadPercent.value = 100
    pendingFile.value = null
    state.value = 'done'
    setAlert(
      'success',
      `录制视频已上传（${formatSize(pendingSize.value)} · ${formatDuration(pendingDuration.value)}），可以提交试讲或重新评测`,
    )
    emit('recorded', {
      sizeBytes: pendingSize.value,
      durationSeconds: pendingDuration.value,
    })
    return true
  } catch (error) {
    uploadError.value = messageOf(error)
    state.value = 'previewing'
    setAlert(
      'error',
      `上传失败：${uploadError.value}。录制文件仍保留在内存中，可点击「重试上传」`,
    )
    return false
  } finally {
    if (uploadAbort === controller) uploadAbort = null
    unbindBeforeUnload()
  }
}

// ---------------------------------------------------------------- 生命周期清理

function handleBeforeUnload(event: BeforeUnloadEvent) {
  event.preventDefault()
  event.returnValue = '录制或上传仍在进行，离开将丢失当前内容'
}

function bindBeforeUnload() {
  if (beforeUnloadBound) return
  beforeUnloadBound = true
  window.addEventListener('beforeunload', handleBeforeUnload)
}

function unbindBeforeUnload() {
  if (!beforeUnloadBound) return
  beforeUnloadBound = false
  window.removeEventListener('beforeunload', handleBeforeUnload)
}

function handleVisibilityChange() {
  if (!document.hidden) return
  if (state.value === 'recording' || state.value === 'paused') {
    ElMessage.warning('页面已切到后台，录制仍在继续；部分浏览器会降低采集帧率')
  }
}

function releaseDevices() {
  stopDrawLoop()
  stopTicker()
  personStream?.getTracks().forEach((track) => track.stop())
  personStream = null
  personReady.value = false
  const video = personVideoRef.value
  if (video) video.srcObject = null
  stopScreenShare()
  micSource?.disconnect()
  micSource = null
  if (levelTimer !== null) {
    window.clearInterval(levelTimer)
    levelTimer = null
  }
  micLevel.value = 0
  if (audioContext) {
    void audioContext.close().catch(() => undefined)
    audioContext = null
  }
  audioDestination = null
  analyser = null
  navigator.mediaDevices?.removeEventListener?.('devicechange', handleDeviceChange)
}

function closeDevices() {
  releaseDevices()
  state.value = 'idle'
  setAlert('info', '设备已关闭，可随时重新开启')
  renderFrame()
}

function dispose() {
  disposed = true
  if (recorder && recorder.state !== 'inactive') {
    try {
      recorder.stop()
    } catch {
      // 录制器可能已被浏览器中止
    }
  }
  recorder = null
  uploadAbort?.abort()
  uploadAbort = null
  canvasStream?.getTracks().forEach((track) => track.stop())
  canvasStream = null
  chunks = []
  releaseDevices()
  unbindBeforeUnload()
  document.removeEventListener('visibilitychange', handleVisibilityChange)
}

watch(
  () => props.trialId,
  (id) => {
    // 父级提交试讲后拿到 trialId：自动补传此前录好的视频（失败过的上传不自动重试，由用户手动重试）
    if (id && pendingFile.value && state.value === 'previewing' && !uploadError.value) {
      void uploadPending()
    }
  },
)

watch(
  () => pendingFile.value !== null || isBusy.value,
  (locked) => emit('lock', locked),
)

onMounted(() => {
  resetBoard()
  renderFrame()
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onBeforeUnmount(dispose)

defineExpose({
  /** 上传当前待上传的录制文件（父级提交试讲后可 await 本方法） */
  uploadPending,
  /** 是否有待上传的录制文件 */
  hasPendingRecording: () => pendingFile.value !== null,
  /** 录制 / 上传是否进行中（父级据此拦截提交） */
  isBusy: () => isBusy.value,
})
</script>

<template>
  <div class="recorder">
    <div class="recorder-head">
      <el-tag :type="stateTagType" size="small" effect="plain">{{ stateLabel }}</el-tag>
      <span class="timer">{{ formatDuration(elapsed) }} / 10:00</span>
      <el-tag v-if="screenSharing" type="success" size="small" effect="plain">屏幕共享中</el-tag>
      <el-tag v-else type="info" size="small" effect="plain">板书白板</el-tag>
      <el-select v-model="layout" size="small" class="layout-select" :disabled="isBusy">
        <el-option
          v-for="option in LAYOUT_OPTIONS"
          :key="option.value"
          :label="option.label"
          :value="option.value"
        />
      </el-select>
    </div>

    <el-alert
      v-if="alertText"
      :type="alertType"
      :closable="false"
      show-icon
      :title="alertText"
      class="tip"
    />

    <div class="stage">
      <canvas ref="mainCanvasRef" width="1280" height="720" class="stage-canvas"></canvas>
      <video ref="screenVideoRef" class="holder-video" autoplay muted playsinline></video>
    </div>

    <div class="device-row">
      <div class="device-preview">
        <video ref="personVideoRef" autoplay muted playsinline></video>
        <span v-if="!personReady" class="device-empty">摄像头未开启</span>
      </div>
      <div class="device-fields">
        <el-select
          v-model="cameraId"
          size="small"
          placeholder="摄像头"
          :disabled="isBusy"
          class="device-select"
          @change="switchDevice"
        >
          <el-option
            v-for="device in cameras"
            :key="device.deviceId"
            :label="device.label || '默认摄像头'"
            :value="device.deviceId"
          />
        </el-select>
        <el-select
          v-model="microphoneId"
          size="small"
          placeholder="麦克风"
          :disabled="isBusy"
          class="device-select"
          @change="switchDevice"
        >
          <el-option
            v-for="device in microphones"
            :key="device.deviceId"
            :label="device.label || '默认麦克风'"
            :value="device.deviceId"
          />
        </el-select>
        <div class="mic-row">
          <span class="mic-label">麦克风音量</span>
          <el-progress
            :percentage="micLevel"
            :show-text="false"
            :stroke-width="8"
            class="mic-bar"
          />
        </div>
      </div>
    </div>

    <div class="board-panel">
      <div class="board-head">
        <span class="board-title">板书白板（鼠标 / 触控笔可绘制）</span>
        <div class="board-tools">
          <el-color-picker v-model="penColor" size="small" :disabled="isBusy" />
          <el-slider
            v-model="penWidth"
            :min="1"
            :max="12"
            size="small"
            :show-tooltip="false"
            :disabled="isBusy"
            class="pen-slider"
          />
          <span class="pen-label">{{ penWidth }}px</span>
          <el-button size="small" :disabled="isBusy" @click="resetBoard">清空</el-button>
        </div>
      </div>
      <canvas
        ref="boardCanvasRef"
        width="1280"
        height="720"
        class="board-canvas"
        @pointerdown="onBoardPointerDown"
        @pointermove="onBoardPointerMove"
        @pointerup="onBoardPointerEnd"
        @pointercancel="onBoardPointerEnd"
        @pointerleave="onBoardPointerEnd"
      ></canvas>
    </div>

    <div class="actions">
      <el-button v-if="state === 'idle'" type="primary" size="small" @click="startPreview">
        开启摄像头
      </el-button>
      <template v-else>
        <el-button v-if="!screenSharing" size="small" :disabled="isBusy" @click="startScreenShare">
          共享屏幕
        </el-button>
        <el-button
          v-else
          size="small"
          type="warning"
          plain
          :disabled="isBusy"
          @click="stopScreenShare"
        >
          停止共享
        </el-button>
        <el-button
          v-if="canStartRecording"
          size="small"
          type="danger"
          @click="startRecording"
        >
          开始录制
        </el-button>
        <el-button v-if="state === 'recording'" size="small" @click="pauseRecording">暂停</el-button>
        <el-button v-if="state === 'paused'" size="small" type="primary" @click="resumeRecording">
          继续
        </el-button>
        <el-button
          v-if="state === 'recording' || state === 'paused'"
          size="small"
          type="warning"
          @click="stopRecording(false)"
        >
          结束录制
        </el-button>
        <el-button
          v-if="pendingFile && !isBusy"
          size="small"
          type="primary"
          @click="uploadPending()"
        >
          {{ uploadError ? '重试上传' : '上传视频' }}
        </el-button>
        <el-button v-if="pendingFile || state === 'done'" size="small" @click="resetRecording">
          重新录制
        </el-button>
        <el-button v-if="!isBusy && state !== 'idle'" link type="primary" @click="closeDevices">
          关闭设备
        </el-button>
      </template>
    </div>

    <div v-if="state === 'uploading'" class="upload-row">
      <el-progress :percentage="uploadPercent" :stroke-width="10" />
      <div class="upload-foot">
        <span class="hint">正在上传录制视频，请勿关闭页面…</span>
        <el-button size="small" @click="cancelUpload">取消上传</el-button>
      </div>
    </div>

    <p v-if="pendingFile" class="hint">
      待上传：{{ pendingFile.name }} · {{ formatSize(pendingSize) }} · 时长
      {{ formatDuration(pendingDuration) }}
    </p>
    <p v-if="state === 'recording' || state === 'paused'" class="hint">
      已录制 {{ formatSize(recordedBytes) }}，上限 10 分钟 / 约 200MB（提前结束更稳妥）
    </p>
    <p v-if="showSizeWarning" class="hint warning-hint">
      文件已接近 200MB，建议尽快结束录制，避免上传失败。
    </p>
  </div>
</template>

<style scoped>
.recorder {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.recorder-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.timer {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.layout-select {
  width: 112px;
  margin-left: auto;
}

.tip {
  margin: 0;
}

.stage {
  position: relative;
  overflow: hidden;
  background: #0f1c26;
  border: 1px solid #e6eef5;
  border-radius: 10px;
  aspect-ratio: 16 / 9;
}

.stage-canvas {
  display: block;
  width: 100%;
  height: 100%;
}

/* 隐藏但保持解码，供 canvas 逐帧绘制（display:none 在部分浏览器会停止解码） */
.holder-video {
  position: absolute;
  top: 0;
  left: 0;
  width: 1px;
  height: 1px;
  pointer-events: none;
  opacity: 0;
}

.device-row {
  display: flex;
  gap: 10px;
  align-items: stretch;
}

.device-preview {
  position: relative;
  flex: 0 0 96px;
  overflow: hidden;
  background: #22313d;
  border-radius: 8px;
  aspect-ratio: 4 / 3;
}

.device-preview video {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transform: scaleX(-1);
}

.device-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.72);
}

.device-fields {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.device-select {
  width: 100%;
}

.mic-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.mic-label {
  flex: 0 0 auto;
  font-size: 12px;
  color: #6a8095;
}

.mic-bar {
  flex: 1;
  min-width: 0;
}

.board-panel {
  padding: 8px;
  background: #f8fbfd;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.board-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.board-title {
  font-size: 12px;
  color: #4a647b;
}

.board-tools {
  display: flex;
  gap: 6px;
  align-items: center;
}

.pen-slider {
  width: 64px;
}

.pen-label {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
  color: #8aa0b3;
}

.board-canvas {
  display: block;
  width: 100%;
  cursor: crosshair;
  background: #fff;
  border: 1px solid #e2edf5;
  border-radius: 8px;
  touch-action: none;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.actions .el-button {
  margin-left: 0;
}

.upload-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.upload-foot {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
}

.hint {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8aa0b3;
}

.warning-hint {
  color: #b28335;
}

/* sm：设备预览与选择器上下排，按钮整行 */
@media (max-width: 640px) {
  .device-row {
    flex-direction: column;
  }

  .device-preview {
    flex: none;
    width: 100%;
  }

  .actions .el-button {
    flex: 1 1 auto;
  }
}
</style>
