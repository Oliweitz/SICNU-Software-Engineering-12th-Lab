<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { getTask, type Task } from '../api/task'
import { submitTrial, uploadTrialMedia } from '../api/trial'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const task = ref<Task | null>(null)
const loading = ref(false)
const submitting = ref(false)
const audioFile = ref<File | null>(null)
const videoFile = ref<File | null>(null)
const recordCanvas = ref<HTMLCanvasElement | null>(null)
const recording = ref(false)
const recordSeconds = ref(0)
const recordStatus = ref('')
const recordedUrl = ref('')
let mediaRecorder: MediaRecorder | null = null
let recordStreams: MediaStream[] = []
let audioContext: AudioContext | null = null
let drawFrameId: number | null = null
let recordTimer: number | undefined
let screenVideoEl: HTMLVideoElement | null = null
let cameraVideoEl: HTMLVideoElement | null = null
const stageDict = ref<DictItem[]>([])
const modeDict = ref<DictItem[]>([])
const stageLabels = computed(() => toLabelMap(stageDict.value))
const modeLabels = computed(() => toLabelMap(modeDict.value))

const form = reactive({
  scriptText: '',
  durationActual: 10,
  stageTimes: {
    导入: 60,
    新授: 240,
    练习: 150,
    小结: 60,
    作业: 30,
  } as Record<string, number>,
  selfAssessment: {
    volume: 3,
    posture: 3,
    interaction: 3,
  } as Record<string, number>,
})

const canSubmit = computed(
  () =>
    auth.hasPermission('trial:submit') &&
    task.value?.status === 'PUBLISHED' &&
    !task.value?.myTrialId,
)

const knowledgePoints = computed(() => task.value?.rubric?.knowledgePoints ?? [])

const submitDescription = computed(() =>
  task.value
    ? `${task.value.clazzName} · ${task.value.durationMinutes} 分钟 · 提交后立即生成评测报告。请使用 [导入] [新授] [练习] [小结] [作业] 标记环节，用 [板书] 标记板书内容。`
    : '正在加载任务信息…',
)

async function loadDicts() {
  try {
    const [stages, modes] = await Promise.all([
      listDictItems('stage'),
      listDictItems('teach_mode'),
    ])
    stageDict.value = stages
    modeDict.value = modes
  } catch {
    // 字典异常时退回显示编码
  }
}

async function loadTask() {
  loading.value = true
  try {
    task.value = await getTask(Number(route.params.id))
    if (task.value.myTrialId) {
      ElMessage.info('该任务已提交，可直接查看评测报告')
    }
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!task.value) return
  if (!form.scriptText.trim()) {
    ElMessage.warning('请填写试讲稿')
    return
  }
  submitting.value = true
  try {
    const report = await submitTrial({
      taskId: task.value.id,
      scriptText: form.scriptText.trim(),
      durationActual: form.durationActual,
      stageTimes: form.stageTimes,
      selfAssessment: form.selfAssessment,
    })
    const failed: string[] = []
    if (audioFile.value) {
      try {
        await uploadTrialMedia(report.trialId, 'audio', audioFile.value)
      } catch {
        failed.push('音频')
      }
    }
    if (videoFile.value) {
      try {
        await uploadTrialMedia(report.trialId, 'video', videoFile.value)
      } catch {
        failed.push('视频')
      }
    }
    if (failed.length > 0) {
      ElMessage.warning(`试讲已提交，但${failed.join('、')}上传失败，报告仍可查看`)
    } else if (audioFile.value || videoFile.value) {
      ElMessage.success('试讲已提交，音视频已上传并完成评测')
    } else {
      ElMessage.success('试讲已提交，AI 评测完成')
    }
    router.replace(`/reports/${report.trialId}`)
  } finally {
    submitting.value = false
  }
}

function onAudioPick(event: Event) {
  const input = event.target as HTMLInputElement
  audioFile.value = input.files?.[0] ?? null
}

function onVideoPick(event: Event) {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0] ?? null
  if (picked && recordedUrl.value) {
    URL.revokeObjectURL(recordedUrl.value)
    recordedUrl.value = ''
  }
  videoFile.value = picked
}

/** 浏览器录制：屏幕为主画面、摄像头人像画中画叠加，声音取屏幕音频 + 麦克风混音 */
async function startRecording() {
  if (recording.value) return
  if (!navigator.mediaDevices?.getDisplayMedia || typeof MediaRecorder === 'undefined') {
    ElMessage.error('当前浏览器不支持屏幕录制，请使用 Chrome / Edge 最新版')
    return
  }
  try {
    recordStatus.value = '请选择要共享的屏幕或白板窗口…'
    const screenStream = await navigator.mediaDevices.getDisplayMedia({
      video: { frameRate: 30 },
      audio: true,
    })

    recordStatus.value = '正在启动摄像头…'
    let cameraStream: MediaStream | null = null
    try {
      cameraStream = await navigator.mediaDevices.getUserMedia({
        video: { width: 1280, height: 720 },
        audio: true,
      })
    } catch {
      ElMessage.warning('摄像头不可用，将仅录制屏幕画面')
    }

    recordStreams = [screenStream, ...(cameraStream ? [cameraStream] : [])]
    await nextTick()
    const canvas = recordCanvas.value
    const ctx = canvas?.getContext('2d')
    if (!canvas || !ctx) throw new Error('录制画布未就绪')
    canvas.width = 1280
    canvas.height = 720

    screenVideoEl = await createVideoElement(screenStream)
    if (cameraStream) {
      cameraVideoEl = await createVideoElement(cameraStream)
    }

    // 音频混音：屏幕共享音频（若有）+ 麦克风
    audioContext = new AudioContext()
    await audioContext.resume().catch(() => {})
    const destination = audioContext.createMediaStreamDestination()
    for (const stream of recordStreams) {
      if (stream.getAudioTracks().length > 0) {
        audioContext.createMediaStreamSource(stream).connect(destination)
      }
    }

    drawComposite(ctx, canvas)

    const canvasStream = canvas.captureStream(30)
    const output = new MediaStream()
    canvasStream.getVideoTracks().forEach((track) => output.addTrack(track))
    destination.stream.getAudioTracks().forEach((track) => output.addTrack(track))

    const mimeType = pickRecorderMimeType()
    const options: MediaRecorderOptions = {
      videoBitsPerSecond: 1_200_000,
      audioBitsPerSecond: 96_000,
    }
    if (mimeType) options.mimeType = mimeType

    const recorder = new MediaRecorder(output, options)
    const chunks: Blob[] = []
    recorder.ondataavailable = (event) => {
      if (event.data.size > 0) chunks.push(event.data)
    }
    recorder.onstop = () => finishRecording(chunks, recorder.mimeType)

    mediaRecorder = recorder
    recorder.start(1000)
    recording.value = true
    recordSeconds.value = 0
    recordStatus.value = '正在录制（屏幕 + 人像画中画，声音已混音）'
    recordTimer = window.setInterval(() => {
      recordSeconds.value += 1
    }, 1000)
    // 用户从浏览器工具栏点击「停止共享」时同步结束录制
    screenStream.getVideoTracks().forEach((track) => {
      track.onended = () => {
        if (recording.value) stopRecording()
      }
    })
  } catch (error) {
    cleanupRecording()
    recordStatus.value = ''
    const cancelled = error instanceof DOMException && error.name === 'NotAllowedError'
    ElMessage.error(
      cancelled ? '已取消屏幕共享，或未授权摄像头/麦克风' : '无法开始录制，请检查浏览器权限',
    )
  }
}

function stopRecording() {
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    recordStatus.value = '正在生成视频…'
    mediaRecorder.stop()
  }
  if (recordTimer) {
    clearInterval(recordTimer)
    recordTimer = undefined
  }
  recording.value = false
}

function finishRecording(chunks: Blob[], mimeType: string) {
  const type = mimeType || 'video/webm'
  const blob = new Blob(chunks, { type })
  const extension = type.includes('mp4') ? 'mp4' : 'webm'
  const file = new File([blob], `record-${Date.now()}.${extension}`, { type })
  if (recordedUrl.value) URL.revokeObjectURL(recordedUrl.value)
  recordedUrl.value = URL.createObjectURL(blob)
  videoFile.value = file
  recordStatus.value = ''
  cleanupRecording()
}

function discardRecording() {
  if (recordedUrl.value) URL.revokeObjectURL(recordedUrl.value)
  recordedUrl.value = ''
  videoFile.value = null
}

function cleanupRecording() {
  if (drawFrameId !== null) {
    cancelAnimationFrame(drawFrameId)
    drawFrameId = null
  }
  recordStreams.forEach((stream) => stream.getTracks().forEach((track) => track.stop()))
  recordStreams = []
  screenVideoEl = null
  cameraVideoEl = null
  if (audioContext) {
    audioContext.close().catch(() => {})
    audioContext = null
  }
  if (recordTimer) {
    clearInterval(recordTimer)
    recordTimer = undefined
  }
  mediaRecorder = null
  recording.value = false
}

async function createVideoElement(stream: MediaStream): Promise<HTMLVideoElement> {
  const video = document.createElement('video')
  video.srcObject = stream
  video.muted = true
  video.playsInline = true
  await video.play().catch(() => {})
  return video
}

function drawComposite(ctx: CanvasRenderingContext2D, canvas: HTMLCanvasElement) {
  const draw = () => {
    const width = canvas.width
    const height = canvas.height
    ctx.fillStyle = '#0b1620'
    ctx.fillRect(0, 0, width, height)
    drawContain(ctx, screenVideoEl, 0, 0, width, height)
    if (cameraVideoEl) {
      const pipWidth = Math.round(width * 0.24)
      const pipHeight = Math.round(pipWidth * 0.75)
      const margin = Math.round(width * 0.018)
      const x = width - pipWidth - margin
      const y = height - pipHeight - margin
      roundRect(ctx, x - 4, y - 4, pipWidth + 8, pipHeight + 8, 14)
      ctx.fillStyle = '#ffffff'
      ctx.fill()
      drawContain(ctx, cameraVideoEl, x, y, pipWidth, pipHeight)
    }
    drawFrameId = requestAnimationFrame(draw)
  }
  draw()
}

function drawContain(
  ctx: CanvasRenderingContext2D,
  video: HTMLVideoElement | null,
  x: number,
  y: number,
  width: number,
  height: number,
) {
  if (!video || video.readyState < 2 || !video.videoWidth || !video.videoHeight) return
  const scale = Math.min(width / video.videoWidth, height / video.videoHeight)
  const drawWidth = video.videoWidth * scale
  const drawHeight = video.videoHeight * scale
  ctx.drawImage(video, x + (width - drawWidth) / 2, y + (height - drawHeight) / 2, drawWidth, drawHeight)
}

function roundRect(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  width: number,
  height: number,
  radius: number,
) {
  ctx.beginPath()
  ctx.moveTo(x + radius, y)
  ctx.arcTo(x + width, y, x + width, y + height, radius)
  ctx.arcTo(x + width, y + height, x, y + height, radius)
  ctx.arcTo(x, y + height, x, y, radius)
  ctx.arcTo(x, y, x + width, y, radius)
  ctx.closePath()
}

function pickRecorderMimeType(): string {
  const candidates = [
    'video/webm;codecs=vp9,opus',
    'video/webm;codecs=vp8,opus',
    'video/webm',
    'video/mp4',
  ]
  return candidates.find((type) => MediaRecorder.isTypeSupported(type)) ?? ''
}

onBeforeUnmount(() => {
  if (mediaRecorder) {
    mediaRecorder.onstop = null
    if (mediaRecorder.state !== 'inactive') mediaRecorder.stop()
  }
  cleanupRecording()
  if (recordedUrl.value) URL.revokeObjectURL(recordedUrl.value)
})

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await Promise.all([loadDicts(), loadTask()])
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="提交试讲 · AI 规则评测" />

    <main v-loading="loading" class="page-main">
      <PageHeader
        eyebrow="试讲提交"
        :title="task?.title || '加载中…'"
        :description="submitDescription"
      >
        <template #actions>
          <el-button @click="router.push('/tasks')">返回任务列表</el-button>
        </template>
      </PageHeader>

      <el-alert
        v-if="task?.myTrialId"
        type="success"
        :closable="false"
        show-icon
        title="该任务已提交"
        class="tip"
      >
        <template #default>
          可直接查看评测报告：
          <el-button link type="primary" @click="router.push(`/reports/${task.myTrialId}`)">
            打开报告
          </el-button>
        </template>
      </el-alert>

      <el-alert
        v-else-if="task && !canSubmit"
        type="warning"
        :closable="false"
        show-icon
        title="当前不可提交"
        :description="
          task.status !== 'PUBLISHED'
            ? '任务已关闭，不能继续提交。'
            : '当前账号没有 trial:submit 权限。'
        "
        class="tip"
      />

      <div v-if="task" class="submit-grid">
        <section class="panel editor-panel">
          <div class="panel-head">
            <h2>试讲稿</h2>
            <span>{{ form.scriptText.length }} 字</span>
          </div>
          <el-input
            v-model="form.scriptText"
            type="textarea"
            :rows="18"
            placeholder="例：
[导入] 同学们，今天老师带来了一块月饼……
[新授] 把一个月饼平均分成两份，每份是它的二分之一……
[板书] 分数的初步认识 1/2 平均分
[练习] 请同学们完成课本第 3 页第 1 题……
[小结] 今天我们认识了分数……
[作业] 课后完成练习册第 1 页。"
          />
          <p class="hint">
            当前规则引擎输出五维：教学内容、教学表达、课堂互动、板书呈现、时间管理
            （教姿教态将在接入音视频评测后纳入）。教学内容内部按「五环节结构 60% +
            知识点覆盖 40%」计分；另外还会检查口头禅密度、语速、提问 / 鼓励用语与环节时间配比。
            输入越完整，报告越准确。
          </p>
        </section>

        <aside class="side">
          <section class="panel">
            <div class="panel-head"><h2>任务信息</h2></div>
            <dl class="info-list">
              <div><dt>班级</dt><dd>{{ task.clazzName }}</dd></div>
              <div><dt>学段</dt><dd>{{ stageLabels[task.stage] ?? task.stage }}</dd></div>
              <div><dt>训练模式</dt><dd>{{ modeLabels[task.mode] ?? task.mode }}</dd></div>
              <div><dt>规定时长</dt><dd>{{ task.durationMinutes }} 分钟</dd></div>
              <div><dt>知识点</dt><dd>{{ knowledgePoints.join('、') || '未设置' }}</dd></div>
            </dl>
          </section>

          <section class="panel">
            <div class="panel-head"><h2>时长与自评</h2></div>
            <el-form label-width="72px" size="small">
              <el-form-item label="实际时长">
                <el-input-number v-model="form.durationActual" :min="1" :max="300" />
                <span class="unit">分钟</span>
              </el-form-item>
              <el-form-item v-for="stage in Object.keys(form.stageTimes)" :key="stage" :label="stage">
                <el-input-number v-model="form.stageTimes[stage]" :min="0" :max="3600" />
                <span class="unit">秒</span>
              </el-form-item>
            </el-form>
            <el-divider />
            <div class="self-score-grid">
              <span>音量自评</span>
              <el-rate v-model="form.selfAssessment.volume" :max="5" />
              <span>教态自评</span>
              <el-rate v-model="form.selfAssessment.posture" :max="5" />
              <span>互动自评</span>
              <el-rate v-model="form.selfAssessment.interaction" :max="5" />
            </div>
          </section>

          <section class="panel">
            <div class="panel-head">
              <h2>试讲录制</h2>
              <span>屏幕 + 人像画中画</span>
            </div>
            <div class="record-bar">
              <el-button v-if="!recording" type="primary" plain size="small" @click="startRecording">
                开始录制
              </el-button>
              <el-button v-else type="danger" size="small" @click="stopRecording">
                停止录制（{{ recordSeconds }}s）
              </el-button>
              <span v-if="recordStatus" class="record-status">{{ recordStatus }}</span>
            </div>
            <canvas v-show="recording" ref="recordCanvas" class="record-canvas" />
            <div v-if="recordedUrl" class="record-result">
              <video :src="recordedUrl" class="record-playback" controls />
              <div class="record-meta">
                <span>已生成：{{ videoFile?.name }}</span>
                <el-button link type="danger" @click="discardRecording">删除重录</el-button>
              </div>
            </div>
            <p class="hint">
              录制时请共享屏幕/白板窗口，摄像头人像会以画中画叠加到右下角，声音自动混音；也可在下方直接选择已有文件。
            </p>
            <div class="media-picker">
              <label class="file-picker">
                <input type="file" accept="audio/*" @change="onAudioPick" />
                <span class="file-icon">音频</span>
                <span class="file-name">{{ audioFile?.name || '选择音频文件' }}</span>
              </label>
              <label class="file-picker">
                <input type="file" accept="video/*" @change="onVideoPick" />
                <span class="file-icon">视频</span>
                <span class="file-name">{{ videoFile?.name || '选择视频文件' }}</span>
              </label>
            </div>
            <p class="hint">
              上传 WAV 音频后会自动语音识别并比对试讲稿，将普通话表现计入教学表达维度；音视频均可在报告页回放。
            </p>
          </section>

          <el-button
            type="primary"
            size="large"
            class="submit-button"
            :loading="submitting"
            :disabled="!canSubmit"
            @click="submit"
          >
            提交试讲并生成报告
          </el-button>
        </aside>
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
  width: min(var(--page-standard), calc(100% - 64px));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.tip {
  margin-bottom: 16px;
}

.submit-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 380px;
  gap: 16px;
  align-items: start;
}

.panel {
  padding: 18px 20px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.editor-panel {
  padding-bottom: 14px;
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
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

.hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8aa0b3;
}

.side {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.info-list {
  display: grid;
  gap: 8px;
  margin: 0;
}

.info-list div {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
}

.info-list dt {
  color: #7d93a8;
}

.info-list dd {
  margin: 0;
  color: #35516b;
  text-align: right;
}

.unit {
  margin-left: 8px;
  font-size: 12px;
  color: #8aa0b3;
}

.self-score-grid {
  display: grid;
  grid-template-columns: 80px 1fr;
  gap: 8px 10px;
  align-items: center;
  font-size: 13px;
  color: #4a647b;
}

.submit-button {
  width: 100%;
}

.record-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 10px;
}

.record-status {
  font-size: 12px;
  color: #8aa0b3;
}

.record-canvas {
  display: block;
  width: 100%;
  aspect-ratio: 16 / 9;
  margin-bottom: 10px;
  background: #0b1620;
  border-radius: 10px;
}

.record-result {
  margin-bottom: 10px;
}

.record-playback {
  width: 100%;
  background: #0b1620;
  border-radius: 10px;
}

.record-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 6px;
  font-size: 12px;
  color: #8aa0b3;
}

.media-picker {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.file-picker {
  position: relative;
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 10px 12px;
  font-size: 13px;
  color: #4a647b;
  cursor: pointer;
  background: #f8fbfd;
  border: 1px dashed #cfe0ec;
  border-radius: 10px;
}

.file-picker input {
  position: absolute;
  inset: 0;
  cursor: pointer;
  opacity: 0;
}

.file-icon {
  flex: 0 0 auto;
  padding: 2px 8px;
  font-size: 12px;
  color: #207a7a;
  background: #e8f4f4;
  border-radius: 6px;
}

.file-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 1080px) {
  .submit-grid {
    grid-template-columns: 1fr;
  }
}
</style>
