<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  FilesetResolver,
  PoseLandmarker,
  type NormalizedLandmark,
} from '@mediapipe/tasks-vision'
import {
  createLiveEvalSession,
  finishLiveEval,
  submitLivePosture,
  transcribeLiveChunk,
  type LivePosture,
  type LiveReport,
  type LiveTranscript,
  type PoseFramePayload,
} from '../api/liveEval'

const props = defineProps<{
  /** 外部预填的试讲稿（虚拟课堂里来自任务绑定的教案/试讲稿，用于实时 CER 对比） */
  prefillScript?: string
  /** 关联的试讲 id：虚拟课堂中传入，评测结束后结果会写回该试讲的正式报告 */
  trialId?: number | null
}>()

const emit = defineEmits<{
  (e: 'finished', report: LiveReport): void
}>()

const scriptText = ref('')
const running = ref(false)
const starting = ref(false)
const ending = ref(false)
const sessionId = ref<number | null>(null)

const status = reactive({
  camera: false,
  mic: false,
  pose: false,
  asr: false,
})

const transcript = ref('')
const speech = ref<LiveTranscript | null>(null)
const posture = ref<LivePosture | null>(null)
const report = ref<LiveReport | null>(null)
const asrError = ref('')
const postureError = ref('')
const mediaError = ref('')

const videoRef = ref<HTMLVideoElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)

const TARGET_SAMPLE_RATE = 16000
const SPEECH_RMS_THRESHOLD = 0.018
const SILENCE_FLUSH_SECONDS = 0.7
const MAX_SEGMENT_SECONDS = 6.5
const MIN_SEGMENT_SECONDS = 0.3
const POSE_INTERVAL_MS = 500

let mediaStream: MediaStream | null = null
let audioContext: AudioContext | null = null
let processor: ScriptProcessorNode | null = null
let sourceNode: MediaStreamAudioSourceNode | null = null
let poseLandmarker: PoseLandmarker | null = null
let poseTimer: number | null = null
let poseBusy = false
let lastVideoTime = -1
let acceptingAudio = false

let rawSampleRate = TARGET_SAMPLE_RATE
let rawChunks: Float32Array[] = []
let speechSamples = 0
let silentBlocks = 0
let inSpeech = false
const segmentQueue: Blob[] = []
let queueProcessing = false

const speechScoreText = computed(() => {
  if (!speech.value) return '—'
  return speech.value.speechScore === null ? '—' : String(speech.value.speechScore)
})

const postureScoreText = computed(() => {
  if (!posture.value || !posture.value.evaluated || posture.value.score === null) return '—'
  return String(posture.value.score)
})

watch(
  () => props.prefillScript,
  (value) => {
    if (!running.value && value !== undefined) {
      scriptText.value = value
    }
  },
  { immediate: true },
)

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
        return '设备不支持请求的分辨率/参数'
      default:
        return `${error.name}: ${error.message}`
    }
  }
  return messageOf(error)
}

/**
 * 打开摄像头与麦克风：
 * - 先尝试带理想分辨率的组合约束；
 * - 失败后分别尝试 video / audio（其中一个不可用仍可降级继续评测）；
 * - 权限/HTTPS/无设备等问题给出明确的中文原因。
 */
async function acquireMedia(): Promise<{
  stream: MediaStream
  videoError: string
  audioError: string
}> {
  if (!window.isSecureContext) {
    throw new Error(
      '浏览器要求 HTTPS 或 localhost 才能访问摄像头/麦克风，请使用 http://localhost:5173 打开（不要用局域网 IP）',
    )
  }
  if (!navigator.mediaDevices?.getUserMedia) {
    throw new Error('当前浏览器不支持摄像头/麦克风采集，请使用最新版 Chrome / Edge')
  }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      video: { width: { ideal: 1280 }, height: { ideal: 720 }, facingMode: 'user' },
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    })
    return { stream, videoError: '', audioError: '' }
  } catch (error) {
    const firstError = describeMediaError(error)
    // 组合约束失败后分别尝试摄像头/麦克风，避免其中一个不可用导致整个流程失败
    const stream = new MediaStream()
    let videoError = ''
    let audioError = ''
    try {
      const videoStream = await navigator.mediaDevices.getUserMedia({ video: true })
      videoStream.getVideoTracks().forEach((track) => stream.addTrack(track))
    } catch (videoErr) {
      videoError = describeMediaError(videoErr)
    }
    try {
      const audioStream = await navigator.mediaDevices.getUserMedia({ audio: true })
      audioStream.getAudioTracks().forEach((track) => stream.addTrack(track))
    } catch (audioErr) {
      audioError = describeMediaError(audioErr)
    }
    if (stream.getTracks().length === 0) {
      throw new Error(
        `无法打开摄像头和麦克风：摄像头 ${videoError || firstError}；麦克风 ${audioError || firstError}`,
        { cause: error },
      )
    }
    return { stream, videoError, audioError }
  }
}

function resetSessionState() {
  transcript.value = ''
  speech.value = null
  posture.value = null
  report.value = null
  asrError.value = ''
  postureError.value = ''
  mediaError.value = ''
  status.camera = false
  status.mic = false
  status.pose = false
  status.asr = false
  segmentQueue.length = 0
  resetSpeechBuffer()
  lastVideoTime = -1
}

function resetSpeechBuffer() {
  inSpeech = false
  rawChunks = []
  speechSamples = 0
  silentBlocks = 0
}

function mergeChunks(chunks: Float32Array[]): Float32Array {
  const total = chunks.reduce((sum, chunk) => sum + chunk.length, 0)
  const merged = new Float32Array(total)
  let offset = 0
  for (const chunk of chunks) {
    merged.set(chunk, offset)
    offset += chunk.length
  }
  return merged
}

function resampleTo16k(input: Float32Array, inputRate: number): Float32Array {
  if (inputRate === TARGET_SAMPLE_RATE) return input
  const ratio = inputRate / TARGET_SAMPLE_RATE
  const length = Math.max(1, Math.floor(input.length / ratio))
  const output = new Float32Array(length)
  for (let i = 0; i < length; i++) {
    const pos = i * ratio
    const i0 = Math.floor(pos)
    const i1 = Math.min(i0 + 1, input.length - 1)
    const frac = pos - i0
    output[i] = input[i0] * (1 - frac) + input[i1] * frac
  }
  return output
}

function encodeWav(samples: Float32Array): Blob {
  const buffer = new ArrayBuffer(44 + samples.length * 2)
  const view = new DataView(buffer)
  const writeText = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i++) {
      view.setUint8(offset + i, text.charCodeAt(i))
    }
  }
  writeText(0, 'RIFF')
  view.setUint32(4, 36 + samples.length * 2, true)
  writeText(8, 'WAVE')
  writeText(12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true)
  view.setUint16(22, 1, true)
  view.setUint32(24, TARGET_SAMPLE_RATE, true)
  view.setUint32(28, TARGET_SAMPLE_RATE * 2, true)
  view.setUint16(32, 2, true)
  view.setUint16(34, 16, true)
  writeText(36, 'data')
  view.setUint32(40, samples.length * 2, true)
  let offset = 44
  for (let i = 0; i < samples.length; i++) {
    const sample = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(offset, sample < 0 ? sample * 0x8000 : sample * 0x7fff, true)
    offset += 2
  }
  return new Blob([view], { type: 'audio/wav' })
}

function flushSpeechSegment(force = false) {
  if (!inSpeech) return
  const seconds = speechSamples / rawSampleRate
  if (!force && seconds < MIN_SEGMENT_SECONDS) {
    resetSpeechBuffer()
    return
  }
  if (seconds < 0.15) {
    resetSpeechBuffer()
    return
  }
  const merged = mergeChunks(rawChunks)
  resetSpeechBuffer()
  const resampled = resampleTo16k(merged, rawSampleRate)
  if (resampled.length < 800) return
  const wav = encodeWav(resampled)
  segmentQueue.push(wav)
  void processQueue()
}

async function processQueue() {
  if (queueProcessing) return
  queueProcessing = true
  try {
    while (segmentQueue.length > 0 && sessionId.value !== null) {
      const blob = segmentQueue.shift()
      if (!blob) continue
      status.asr = true
      try {
        const result = await transcribeLiveChunk(sessionId.value, blob, 'zh')
        speech.value = result
        if (result.transcript) transcript.value = result.transcript
        asrError.value = ''
      } catch (error) {
        asrError.value = `语音识别失败：${messageOf(error)}`
      }
    }
  } finally {
    status.asr = false
    queueProcessing = false
  }
}

async function waitForQueueDrain(): Promise<void> {
  const deadline = Date.now() + 10000
  while ((queueProcessing || segmentQueue.length > 0) && Date.now() < deadline) {
    await new Promise((resolve) => window.setTimeout(resolve, 80))
  }
}

function onAudioProcess(event: AudioProcessingEvent) {
  if (!acceptingAudio) return
  const input = event.inputBuffer.getChannelData(0)
  if (!input.length) return
  const copy = new Float32Array(input)
  let energy = 0
  for (let i = 0; i < copy.length; i++) {
    energy += copy[i] * copy[i]
  }
  const rms = Math.sqrt(energy / copy.length)
  const blockSeconds = copy.length / rawSampleRate

  if (rms >= SPEECH_RMS_THRESHOLD) {
    if (!inSpeech) {
      inSpeech = true
      rawChunks = []
      speechSamples = 0
      silentBlocks = 0
    }
    rawChunks.push(copy)
    speechSamples += copy.length
    silentBlocks = 0
  } else if (inSpeech) {
    rawChunks.push(copy)
    speechSamples += copy.length
    silentBlocks += 1
  }

  if (inSpeech) {
    const speechSeconds = speechSamples / rawSampleRate
    const silenceSeconds = silentBlocks * blockSeconds
    if (silenceSeconds >= SILENCE_FLUSH_SECONDS || speechSeconds >= MAX_SEGMENT_SECONDS) {
      flushSpeechSegment()
    }
  }
}

function startAudioCapture(media: MediaStream) {
  if (!media.getAudioTracks().length) {
    status.mic = false
    return
  }
  audioContext = new AudioContext()
  rawSampleRate = audioContext.sampleRate
  sourceNode = audioContext.createMediaStreamSource(media)
  processor = audioContext.createScriptProcessor(4096, 1, 1)
  processor.onaudioprocess = onAudioProcess
  const silentGain = audioContext.createGain()
  silentGain.gain.value = 0
  sourceNode.connect(processor)
  processor.connect(silentGain)
  silentGain.connect(audioContext.destination)
  void audioContext.resume()
}

function stopAudioCapture() {
  acceptingAudio = false
  if (processor) {
    processor.onaudioprocess = null
    try {
      processor.disconnect()
    } catch {
      // 忽略已断开
    }
    processor = null
  }
  if (sourceNode) {
    try {
      sourceNode.disconnect()
    } catch {
      // 忽略已断开
    }
    sourceNode = null
  }
  if (audioContext) {
    void audioContext.close().catch(() => undefined)
    audioContext = null
  }
}

async function ensurePoseLandmarker(): Promise<PoseLandmarker> {
  if (poseLandmarker) return poseLandmarker
  const vision = await FilesetResolver.forVisionTasks('/mediapipe/wasm')
  const options = {
    baseOptions: {
      modelAssetPath: '/mediapipe/pose_landmarker_lite.task',
      delegate: 'GPU' as const,
    },
    runningMode: 'VIDEO' as const,
    numPoses: 1,
  }
  try {
    poseLandmarker = await PoseLandmarker.createFromOptions(vision, options)
  } catch {
    poseLandmarker = await PoseLandmarker.createFromOptions(vision, {
      ...options,
      baseOptions: {
        modelAssetPath: options.baseOptions.modelAssetPath,
        delegate: 'CPU' as const,
      },
    })
  }
  return poseLandmarker
}

const POSE_INDEXES: Record<string, number> = {
  nose: 0,
  left_shoulder: 11,
  right_shoulder: 12,
  left_wrist: 15,
  right_wrist: 16,
  left_hip: 23,
  right_hip: 24,
}

const POSE_CONNECTIONS: Array<[number, number]> = [
  [0, 11],
  [0, 12],
  [11, 12],
  [11, 23],
  [12, 24],
  [23, 24],
  [11, 15],
  [12, 16],
]

function toPoseFrame(landmarks: NormalizedLandmark[]): PoseFramePayload {
  const points: PoseFramePayload['points'] = {}
  for (const [name, index] of Object.entries(POSE_INDEXES)) {
    const landmark = landmarks[index]
    if (!landmark) continue
    points[name] = { x: landmark.x, y: landmark.y, score: landmark.visibility ?? 1 }
  }
  return { timestampMs: Date.now(), points }
}

function drawPose(landmarks: NormalizedLandmark[]) {
  const canvas = canvasRef.value
  const video = videoRef.value
  if (!canvas || !video) return
  const width = video.videoWidth || 640
  const height = video.videoHeight || 360
  if (canvas.width !== width || canvas.height !== height) {
    canvas.width = width
    canvas.height = height
  }
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  ctx.clearRect(0, 0, width, height)
  if (!landmarks.length) return
  ctx.strokeStyle = '#38bdf8'
  ctx.lineWidth = 3
  ctx.beginPath()
  for (const [a, b] of POSE_CONNECTIONS) {
    const p1 = landmarks[a]
    const p2 = landmarks[b]
    if (!p1 || !p2) continue
    ctx.moveTo(p1.x * width, p1.y * height)
    ctx.lineTo(p2.x * width, p2.y * height)
  }
  ctx.stroke()
  ctx.fillStyle = '#22c55e'
  for (const index of Object.values(POSE_INDEXES)) {
    const point = landmarks[index]
    if (!point) continue
    ctx.beginPath()
    ctx.arc(point.x * width, point.y * height, 5, 0, Math.PI * 2)
    ctx.fill()
  }
}

async function detectPose() {
  const video = videoRef.value
  const marker = poseLandmarker
  if (
    !running.value ||
    !video ||
    !marker ||
    poseBusy ||
    video.readyState < 2 ||
    video.videoWidth === 0 ||
    sessionId.value === null
  ) {
    return
  }
  if (video.currentTime === lastVideoTime) return
  lastVideoTime = video.currentTime
  poseBusy = true
  try {
    const result = marker.detectForVideo(video, performance.now())
    const landmarks = result.landmarks[0] ?? []
    drawPose(landmarks)
    if (landmarks.length > 0) {
      const live = await submitLivePosture(sessionId.value, [toPoseFrame(landmarks)])
      posture.value = live
      postureError.value = ''
    }
  } catch (error) {
    postureError.value = `姿态识别失败：${messageOf(error)}`
  } finally {
    poseBusy = false
  }
}

async function initPose() {
  try {
    await ensurePoseLandmarker()
    status.pose = true
    postureError.value = ''
    if (poseTimer !== null) window.clearInterval(poseTimer)
    poseTimer = window.setInterval(() => {
      void detectPose()
    }, POSE_INTERVAL_MS)
  } catch (error) {
    status.pose = false
    postureError.value = `姿态识别模型加载失败：${messageOf(error)}`
  }
}

function stopPoseLoop() {
  if (poseTimer !== null) {
    window.clearInterval(poseTimer)
    poseTimer = null
  }
  poseBusy = false
  const canvas = canvasRef.value
  const ctx = canvas?.getContext('2d')
  if (canvas && ctx) {
    ctx.clearRect(0, 0, canvas.width, canvas.height)
  }
}

function stopMediaCapture() {
  stopPoseLoop()
  if (mediaStream) {
    mediaStream.getTracks().forEach((track) => track.stop())
    mediaStream = null
  }
  if (videoRef.value) {
    videoRef.value.srcObject = null
  }
  status.camera = false
  status.mic = false
  status.pose = false
}

function cleanupMedia() {
  stopMediaCapture()
  stopAudioCapture()
  resetSpeechBuffer()
}

async function start() {
  if (running.value || starting.value) return
  starting.value = true
  cleanupMedia()
  resetSessionState()
  try {
    const { stream: media, videoError, audioError } = await acquireMedia()
    mediaStream = media
    status.camera = media.getVideoTracks().length > 0
    status.mic = media.getAudioTracks().length > 0
    if (videoError) {
      mediaError.value = `摄像头不可用：${videoError}；仅使用麦克风进行语音评测`
    } else if (audioError) {
      mediaError.value = `麦克风不可用：${audioError}；仅使用摄像头进行姿态评测`
    }
    const id = await createLiveEvalSession(
      scriptText.value.trim() || undefined,
      props.trialId ?? undefined,
    )
    sessionId.value = id
    running.value = true
    await nextTick()
    if (videoRef.value && status.camera) {
      videoRef.value.srcObject = media
      try {
        await videoRef.value.play()
      } catch (error) {
        mediaError.value = `摄像头预览播放失败：${messageOf(error)}`
      }
    }
    acceptingAudio = status.mic
    if (status.mic) {
      startAudioCapture(media)
    }
    void initPose()
    ElMessage.success(
      status.camera && status.mic
        ? '评测已开始，请开始讲解'
        : status.camera
          ? '摄像头已开启（麦克风不可用），开始姿态评测'
          : status.mic
            ? '麦克风已开启（摄像头不可用），开始语音评测'
            : '评测已开始',
    )
  } catch (error) {
    mediaError.value = messageOf(error)
    ElMessage.error(messageOf(error))
    cleanupMedia()
    sessionId.value = null
    running.value = false
  } finally {
    starting.value = false
  }
}

async function stop() {
  if (!running.value || ending.value) return
  ending.value = true
  try {
    flushSpeechSegment(true)
    acceptingAudio = false
    stopMediaCapture()
    running.value = false
    await waitForQueueDrain()
    if (sessionId.value !== null) {
      const result = await finishLiveEval(sessionId.value)
      report.value = result
      if (result.posture) posture.value = result.posture
      if (result.transcript) transcript.value = result.transcript
      emit('finished', result)
      ElMessage.success('评测完成')
    }
  } catch (error) {
    ElMessage.error(messageOf(error))
  } finally {
    ending.value = false
    stopAudioCapture()
    stopMediaCapture()
  }
}

onBeforeUnmount(() => {
  running.value = false
  acceptingAudio = false
  cleanupMedia()
  stopAudioCapture()
})
</script>

<template>
  <div class="live-eval-panel">
    <section class="panel setup-panel">
      <div class="setup-head">
        <div class="setup-row">
          <span class="setup-label">试讲稿（可选）</span>
          <span class="setup-hint">填写后与实时转写比对计算字错率（CER）；不填则仅按语速与口头禅评分</span>
        </div>
        <div class="setup-actions">
          <el-button
            v-if="!running"
            type="primary"
            :loading="starting"
            :disabled="ending"
            @click="start"
          >
            开始评测
          </el-button>
          <el-button v-else type="danger" :loading="ending" @click="stop">
            结束并查看报告
          </el-button>
        </div>
      </div>
      <el-input
        v-model="scriptText"
        type="textarea"
        :rows="2"
        :disabled="running"
        maxlength="2000"
        show-word-limit
        placeholder="例如：同学们好，今天我们来学习分数的初步认识。把一个圆平均分成两份，每份是它的二分之一……"
      />
      <div class="status-row">
        <el-tag :type="status.camera ? 'success' : 'info'" effect="plain" size="small">
          摄像头 {{ status.camera ? '已开启' : '未开启' }}
        </el-tag>
        <el-tag :type="status.mic ? 'success' : 'info'" effect="plain" size="small">
          麦克风 {{ status.mic ? '已开启' : '未开启' }}
        </el-tag>
        <el-tag :type="status.pose ? 'success' : 'info'" effect="plain" size="small">
          姿态识别 {{ status.pose ? '运行中' : '未就绪' }}
        </el-tag>
        <el-tag :type="status.asr ? 'warning' : 'info'" effect="plain" size="small">
          语音识别 {{ status.asr ? '识别中…' : '待命' }}
        </el-tag>
        <el-tag v-if="report" type="success" effect="dark" size="small">
          本轮评测已完成
        </el-tag>
        <el-tag v-if="trialId" type="primary" effect="plain" size="small">
          关联试讲 #{{ trialId }}（结束后写回正式报告）
        </el-tag>
      </div>
    </section>

    <el-alert
      v-if="mediaError"
      type="error"
      :closable="false"
      show-icon
      class="inline-alert"
      :title="mediaError"
    />
    <el-alert
      v-if="postureError"
      type="warning"
      :closable="false"
      show-icon
      class="inline-alert"
      :title="postureError"
    />
    <el-alert
      v-if="asrError"
      type="warning"
      :closable="false"
      show-icon
      class="inline-alert"
      :title="asrError"
    />

    <div class="eval-grid">
      <section class="panel video-panel">
        <div class="panel-head">
          <h2>实时画面与姿态骨架</h2>
          <span>{{ running ? '摄像头采集中' : '未开始' }}</span>
        </div>
        <div class="video-stage" :class="{ 'is-live': running }">
          <video ref="videoRef" class="video-view" autoplay muted playsinline />
          <canvas ref="canvasRef" class="pose-canvas" />
          <div v-if="!running" class="video-placeholder">
            <p>点击「开始评测」</p>
            <small>授权摄像头和麦克风后即可实时评测</small>
          </div>
        </div>
        <p class="video-note">
          站立在画面中央、保证全身入镜效果更好；MediaPipe 关键点会在画面上叠加显示。
        </p>
      </section>

      <section class="panel metrics-panel">
        <div class="panel-head">
          <h2>语音表达（实时）</h2>
          <span>复用 SenseVoice 语音识别 + CER / 语速 / 口头禅</span>
        </div>
        <div class="metric-grid">
          <div class="metric-card">
            <span>语音得分</span>
            <strong>{{ speechScoreText }}</strong>
          </div>
          <div class="metric-card">
            <span>有效字数</span>
            <strong>{{ speech?.charCount ?? 0 }}</strong>
          </div>
          <div class="metric-card">
            <span>语速(字/分)</span>
            <strong>{{ speech ? Math.round(speech.charsPerMinute) : 0 }}</strong>
          </div>
          <div class="metric-card">
            <span>口头禅</span>
            <strong>{{ speech?.fillerCount ?? 0 }}</strong>
          </div>
          <div class="metric-card">
            <span>字错率</span>
            <strong>{{ speech?.cer != null ? `${(speech.cer * 100).toFixed(1)}%` : '—' }}</strong>
          </div>
          <div class="metric-card">
            <span>语音时长</span>
            <strong>{{ speech ? `${speech.audioSeconds.toFixed(1)}s` : '0s' }}</strong>
          </div>
        </div>
        <div class="transcript-box">
          <div class="transcript-title">实时转写</div>
          <p class="transcript-text">
            {{ transcript || '开始讲解后，识别文本会实时显示在这里…' }}
          </p>
        </div>
        <div v-if="speech?.fillerCounts && Object.keys(speech.fillerCounts).length" class="filler-tags">
          <el-tag
            v-for="(count, word) in speech.fillerCounts"
            :key="word"
            type="warning"
            effect="plain"
            size="small"
          >
            {{ word }} × {{ count }}
          </el-tag>
        </div>
      </section>

      <section class="panel metrics-panel">
        <div class="panel-head">
          <h2>教姿教态（实时）</h2>
          <span>MediaPipe Pose 关键点 → 后端 PostureMetrics</span>
        </div>
        <template v-if="posture?.evaluated">
          <div class="posture-score">
            <span>教姿教态得分</span>
            <strong>{{ postureScoreText }}</strong>
          </div>
          <div class="bar-row">
            <span>直立度</span>
            <el-progress :percentage="Math.round(posture.upright ?? 0)" :stroke-width="8" />
          </div>
          <div class="bar-row">
            <span>走动幅度</span>
            <el-progress :percentage="Math.round(posture.walking ?? 0)" :stroke-width="8" />
          </div>
          <div class="bar-row">
            <span>手势活跃度</span>
            <el-progress :percentage="Math.round(posture.gesture ?? 0)" :stroke-width="8" />
          </div>
          <div class="bar-row">
            <span>朝向</span>
            <el-progress :percentage="Math.round(posture.facing ?? 0)" :stroke-width="8" />
          </div>
          <div v-if="posture.findings?.length" class="finding-list">
            <p v-for="(item, index) in posture.findings" :key="index">{{ item }}</p>
          </div>
        </template>
        <el-empty
          v-else
          :image-size="60"
          :description="
            running ? '请站在镜头前，保证上半身/全身进入画面（至少 2 帧后出结果）' : '开始评测后显示姿态指标'
          "
        />
      </section>

      <section v-if="report" class="panel report-panel">
        <div class="panel-head">
          <h2>本轮评测报告</h2>
          <span>{{ report.finishedAt }}</span>
        </div>
        <div class="report-summary">
          <div class="report-total">
            <span>综合得分</span>
            <strong>{{ report.totalScore ?? '—' }}</strong>
          </div>
          <div class="report-sub">
            <p>语音表达：{{ report.speechScore ?? '—' }}</p>
            <p>教姿教态：{{ report.postureScore ?? '—' }}</p>
            <p>有效字数：{{ report.charCount }} · 语速：{{ Math.round(report.charsPerMinute) }} 字/分</p>
            <p>
              字错率：{{ report.cer != null ? `${(report.cer * 100).toFixed(1)}%` : '未填试讲稿' }} ·
              口头禅：{{ report.fillerCount }} 次
            </p>
          </div>
        </div>
        <div v-if="report.issues.length" class="issue-list">
          <h3>改进建议</h3>
          <ul>
            <li v-for="(issue, index) in report.issues" :key="index">{{ issue }}</li>
          </ul>
        </div>
        <p v-else class="no-issue">表现良好，未发现明显问题。</p>
        <div class="report-transcript">
          <h3>完整转写</h3>
          <p>{{ report.transcript || '（未识别到有效语音）' }}</p>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.setup-panel {
  padding: 16px 18px;
  margin-bottom: 16px;
}

.setup-head {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.setup-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: baseline;
}

.setup-actions {
  display: flex;
  gap: 8px;
}

.setup-label {
  font-size: 13px;
  font-weight: 600;
  color: #14506f;
}

.setup-hint {
  font-size: 12px;
  color: #8aa0b3;
}

.status-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}

.inline-alert {
  margin-bottom: 12px;
}

.eval-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(0, 0.9fr);
  gap: 16px;
  align-items: start;
}

.video-panel,
.metrics-panel,
.report-panel {
  padding: 18px 20px;
}

.report-panel {
  grid-column: 1 / -1;
}

.panel-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  color: #14506f;
}

.panel-head span {
  font-size: 12px;
  color: #8aa0b3;
}

.video-stage {
  position: relative;
  overflow: hidden;
  min-height: 260px;
  aspect-ratio: 16 / 9;
  background: #0f1c2a;
  border-radius: 12px;
}

.video-view,
.pose-canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  transform: scaleX(-1);
}

.pose-canvas {
  pointer-events: none;
}

.video-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: center;
  justify-content: center;
  color: #c7d7e5;
  background: rgba(15, 28, 42, 0.88);
}

.video-placeholder p {
  margin: 0;
  font-size: 15px;
}

.video-placeholder small {
  font-size: 12px;
  color: #8aa0b3;
}

.video-note {
  margin: 10px 0 0;
  font-size: 12px;
  color: #8aa0b3;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 12px;
}

.metric-card {
  padding: 8px 10px;
  text-align: center;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 10px;
}

.metric-card span {
  display: block;
  font-size: 11px;
  color: #8aa0b3;
}

.metric-card strong {
  display: block;
  margin-top: 3px;
  font-size: 17px;
  color: #14506f;
}

.transcript-box {
  min-height: 110px;
  padding: 10px 12px;
  background: #fbfdff;
  border: 1px solid #e2edf5;
  border-radius: 10px;
}

.transcript-title {
  margin-bottom: 6px;
  font-size: 12px;
  color: #8aa0b3;
}

.transcript-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #1f3a52;
  word-break: break-word;
  white-space: pre-wrap;
}

.filler-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.posture-score {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: 10px 14px;
  margin-bottom: 12px;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 10px;
}

.posture-score span {
  font-size: 12px;
  color: #6a8095;
}

.posture-score strong {
  font-size: 26px;
  color: #14506f;
}

.bar-row {
  display: grid;
  grid-template-columns: 74px minmax(0, 1fr);
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
  font-size: 12px;
  color: #4a647b;
}

.finding-list {
  margin-top: 10px;
  font-size: 12px;
  line-height: 1.6;
  color: #b7791f;
}

.finding-list p {
  margin: 4px 0;
}

.report-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 20px;
  align-items: center;
  padding: 14px 16px;
  margin-bottom: 12px;
  background: #f7fbfd;
  border: 1px solid #e2edf5;
  border-radius: 12px;
}

.report-total {
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 110px;
}

.report-total span {
  font-size: 12px;
  color: #6a8095;
}

.report-total strong {
  font-size: 36px;
  color: #14506f;
}

.report-sub p {
  margin: 3px 0;
  font-size: 13px;
  color: #35506a;
}

.issue-list h3,
.report-transcript h3 {
  margin: 14px 0 6px;
  font-size: 14px;
  color: #14506f;
}

.issue-list ul {
  padding-left: 18px;
  margin: 0;
  font-size: 13px;
  line-height: 1.8;
  color: #4a647b;
}

.no-issue {
  font-size: 13px;
  color: #2f855a;
}

.report-transcript p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #4a647b;
  word-break: break-word;
}

@media (max-width: 1080px) {
  .eval-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .setup-actions {
    width: 100%;
  }
}
</style>
