<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import {
  evaluateShadowing,
  listShadowingRecords,
  type ShadowingResult,
} from '../api/shadowing'

/** 预设跟读原文（可一键填入，也可自由输入） */
const PRESETS = [
  {
    label: '课堂导入',
    text: '同学们好，今天我们来学习分数的初步认识。请大家先看大屏幕上的情境图，想一想可以怎样分，再和同桌说一说你的发现。',
  },
  {
    label: '古诗朗读',
    text: '昼出耘田夜绩麻，村庄儿女各当家。童孙未解供耕织，也傍桑阴学种瓜。',
  },
  {
    label: '教学理念',
    text: '教育不是注满一桶水，而是点燃一把火。好的课堂应当让学生主动思考、大胆表达、乐于合作，在探究中收获成长。',
  },
]

const TARGET_SAMPLE_RATE = 16000
const MAX_RECORD_SECONDS = 60
const MAX_AUDIO_BYTES = 10 * 1024 * 1024

const referenceText = ref('')
const recording = ref(false)
const recordSeconds = ref(0)
const audioBlob = ref<Blob | null>(null)
const audioName = ref('')
const audioUrl = ref('')
const audioInputRef = ref<HTMLInputElement | null>(null)
const evaluating = ref(false)
const result = ref<ShadowingResult | null>(null)

const records = ref<ShadowingResult[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const historyLoading = ref(false)

let mediaStream: MediaStream | null = null
let audioContext: AudioContext | null = null
let processor: ScriptProcessorNode | null = null
let sourceNode: MediaStreamAudioSourceNode | null = null
let rawSampleRate = TARGET_SAMPLE_RATE
let chunks: Float32Array[] = []
let recordStartAt = 0
let recordTimer: number | null = null

const canEvaluate = computed(
  () => audioBlob.value !== null && referenceText.value.trim().length >= 2 && !evaluating.value,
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
        return '麦克风权限被拒绝（请在浏览器地址栏允许麦克风后重试）'
      case 'NotFoundError':
      case 'DevicesNotFoundError':
        return '未检测到麦克风设备'
      case 'NotReadableError':
      case 'TrackStartError':
        return '麦克风被其他程序占用或无法读取'
      default:
        return `${error.name}: ${error.message}`
    }
  }
  return messageOf(error)
}

function mergeChunks(parts: Float32Array[]): Float32Array {
  const totalLength = parts.reduce((sum, part) => sum + part.length, 0)
  const merged = new Float32Array(totalLength)
  let offset = 0
  for (const part of parts) {
    merged.set(part, offset)
    offset += part.length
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

function revokeAudioUrl() {
  if (audioUrl.value) {
    URL.revokeObjectURL(audioUrl.value)
    audioUrl.value = ''
  }
}

function setAudioBlob(blob: Blob, name: string) {
  revokeAudioUrl()
  audioBlob.value = blob
  audioName.value = name
  audioUrl.value = URL.createObjectURL(blob)
}

function cleanupMedia() {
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
  if (mediaStream) {
    mediaStream.getTracks().forEach((track) => track.stop())
    mediaStream = null
  }
  if (recordTimer !== null) {
    window.clearInterval(recordTimer)
    recordTimer = null
  }
  recording.value = false
}

async function startRecording() {
  if (recording.value) return
  if (!window.isSecureContext) {
    ElMessage.warning('浏览器要求 HTTPS 或 localhost 才能使用麦克风，请使用 http://localhost:5173 打开')
    return
  }
  if (!navigator.mediaDevices?.getUserMedia) {
    ElMessage.warning('当前浏览器不支持麦克风采集，请使用最新版 Chrome / Edge，或改为上传 WAV 文件')
    return
  }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    })
    mediaStream = stream
    audioContext = new AudioContext()
    rawSampleRate = audioContext.sampleRate
    chunks = []
    recordSeconds.value = 0
    sourceNode = audioContext.createMediaStreamSource(stream)
    processor = audioContext.createScriptProcessor(4096, 1, 1)
    processor.onaudioprocess = (event) => {
      if (!recording.value) return
      const input = event.inputBuffer.getChannelData(0)
      if (input.length) chunks.push(new Float32Array(input))
    }
    const silentGain = audioContext.createGain()
    silentGain.gain.value = 0
    sourceNode.connect(processor)
    processor.connect(silentGain)
    silentGain.connect(audioContext.destination)
    void audioContext.resume()
    recording.value = true
    recordStartAt = Date.now()
    recordTimer = window.setInterval(() => {
      recordSeconds.value = Math.floor((Date.now() - recordStartAt) / 1000)
      if (recordSeconds.value >= MAX_RECORD_SECONDS) {
        stopRecording()
        ElMessage.info(`已录满 ${MAX_RECORD_SECONDS} 秒，自动结束`)
      }
    }, 200)
  } catch (error) {
    cleanupMedia()
    ElMessage.error(describeMediaError(error))
  }
}

function stopRecording() {
  if (!recording.value) return
  recording.value = false
  const merged = mergeChunks(chunks)
  chunks = []
  cleanupMedia()
  if (merged.length < TARGET_SAMPLE_RATE * 0.2) {
    ElMessage.warning('录音时间太短，请至少朗读 1 秒')
    return
  }
  const resampled = resampleTo16k(merged, rawSampleRate)
  setAudioBlob(encodeWav(resampled), `麦克风录音 ${recordSeconds.value}s.wav`)
}

function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!/\.wav$/i.test(file.name)) {
    ElMessage.warning('仅支持 WAV 音频（16kHz / 16bit / 单声道），或直接使用麦克风录音')
    return
  }
  if (file.size > MAX_AUDIO_BYTES) {
    ElMessage.warning('音频文件不能超过 10MB')
    return
  }
  setAudioBlob(file, file.name)
}

function usePreset(text: string) {
  referenceText.value = text
}

async function runEvaluate() {
  const reference = referenceText.value.trim()
  if (reference.length < 2) {
    ElMessage.warning('请先填写或选择跟读原文')
    return
  }
  if (!audioBlob.value) {
    ElMessage.warning('请先录音或上传 WAV 音频')
    return
  }
  evaluating.value = true
  try {
    result.value = await evaluateShadowing(audioBlob.value, reference)
    ElMessage.success('跟读评测完成')
    pageNum.value = 1
    await loadRecords()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '跟读评测失败')
  } finally {
    evaluating.value = false
  }
}

async function loadRecords() {
  historyLoading.value = true
  try {
    const page = await listShadowingRecords(pageNum.value, pageSize.value)
    records.value = page.records
    total.value = page.total
  } catch {
    // 全局拦截器已提示；历史加载失败不影响本次评测结果展示
  } finally {
    historyLoading.value = false
  }
}

function viewRecord(row: ShadowingResult) {
  result.value = row
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function speak(text: string) {
  if (!text) return
  if (!('speechSynthesis' in window)) {
    ElMessage.warning('当前浏览器不支持语音合成，请阅读示范话术')
    return
  }
  window.speechSynthesis.cancel()
  const utterance = new SpeechSynthesisUtterance(text)
  utterance.lang = 'zh-CN'
  utterance.rate = 0.95
  window.speechSynthesis.speak(utterance)
}

function numText(value: number | null | undefined, digits = 1) {
  return value == null ? '—' : value.toFixed(digits)
}

function percentText(value: number | null | undefined) {
  return value == null ? '—' : `${(value * 100).toFixed(1)}%`
}

function levelTagType(level: string): 'success' | 'warning' | 'danger' | 'info' {
  if (level === 'WARN') return 'warning'
  if (level === 'ERROR') return 'danger'
  return 'success'
}

function levelTagLabel(level: string) {
  return level === 'WARN' ? '需改进' : level === 'ERROR' ? '问题' : '良好'
}

function scoreColor(score: number | null | undefined) {
  if (score == null) return '#94a8ba'
  if (score >= 85) return '#2fa56a'
  if (score >= 70) return '#e6a23c'
  return '#d9534f'
}

onMounted(() => {
  void loadRecords()
})

onBeforeUnmount(() => {
  cleanupMedia()
  revokeAudioUrl()
  window.speechSynthesis?.cancel()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="跟读训练 · 语音语调纠正" />

    <main class="page-main">
      <PageHeader
        eyebrow="入门训练（需求 7.1）"
        title="跟读训练"
        description="选择或输入一段跟读原文，用麦克风朗读（也可上传 WAV）。系统调用本地 SenseVoice 转写，逐句比对原文计算字错率与普通话分，并结合音量、音高起伏（语调）与语速给出纠正建议——适合课前打磨普通话与朗读语调。"
      />

      <section class="panel step-panel">
        <div class="panel-head">
          <h2>1. 跟读原文</h2>
          <span class="panel-sub">可一键使用预设，或自由输入（2~500 字）</span>
        </div>
        <div class="preset-row">
          <el-button
            v-for="preset in PRESETS"
            :key="preset.label"
            size="small"
            plain
            @click="usePreset(preset.text)"
          >
            {{ preset.label }}
          </el-button>
        </div>
        <el-input
          v-model="referenceText"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="请输入要跟读的原文，例如：同学们好，今天我们来学习分数的初步认识。"
        />
      </section>

      <section class="panel step-panel">
        <div class="panel-head">
          <h2>2. 录音并评测</h2>
          <span class="panel-sub">最长 60 秒；浏览器录音直接生成 16kHz WAV</span>
        </div>
        <div class="record-row">
          <template v-if="!recording">
            <el-button type="primary" :disabled="evaluating" @click="startRecording">
              {{ audioBlob ? '重新录音' : '开始录音' }}
            </el-button>
          </template>
          <template v-else>
            <el-button type="danger" @click="stopRecording">停止录音（{{ recordSeconds }}s）</el-button>
            <span class="recording-hint">正在录音… 请对照原文清晰朗读</span>
          </template>
          <el-button plain :disabled="recording || evaluating" @click="audioInputRef?.click()">
            上传 WAV 文件
          </el-button>
          <input
            ref="audioInputRef"
            class="hidden-input"
            type="file"
            accept=".wav,audio/wav"
            @change="onFileChange"
          />
          <el-button
            type="success"
            :loading="evaluating"
            :disabled="!canEvaluate"
            @click="runEvaluate"
          >
            开始评测
          </el-button>
        </div>
        <div v-if="audioUrl" class="audio-preview">
          <span class="audio-name">{{ audioName }}</span>
          <audio :src="audioUrl" controls class="audio-player"></audio>
        </div>
        <p class="hint-text">
          需要 {{ '16kHz/16bit' }} WAV 格式（浏览器录音会自动转换）；需先启动本地 ASR sidecar（asr-service）。
        </p>
      </section>

      <section v-if="result" v-loading="evaluating" class="panel result-panel">
        <div class="panel-head">
          <h2>3. 评测结果</h2>
          <span class="panel-sub">{{ result.createdAt }}</span>
        </div>

        <div class="result-top">
          <div class="total-score">
            <span>综合得分</span>
            <strong :style="{ color: scoreColor(result.totalScore) }">
              {{ result.totalScore.toFixed(1) }}
            </strong>
          </div>
          <div class="sub-scores">
            <div>
              <span>普通话准确度</span>
              <strong>{{ numText(result.pronunciationScore, 1) }}</strong>
              <small>字错率 {{ percentText(result.cer) }}</small>
            </div>
            <div>
              <span>语调</span>
              <strong>{{ numText(result.intonationScore, 1) }}</strong>
              <small>
                起伏 {{ numText(result.intonation?.pitchRangeSemitones, 1) }} 半音 · 平均
                {{ numText(result.intonation?.meanHz, 0) }} Hz
              </small>
            </div>
            <div>
              <span>音量</span>
              <strong>{{ numText(result.volumeScore, 1) }}</strong>
              <small>
                平均 {{ numText(result.volume?.averageDb, 1) }} dBFS · 停顿
                {{ percentText(result.volume?.silenceRatio) }}
              </small>
            </div>
            <div>
              <span>语速</span>
              <strong>{{ numText(result.fluencyScore, 1) }}</strong>
              <small>{{ Math.round(result.charsPerMinute) }} 字/分钟 · {{ result.charCount }} 字</small>
            </div>
          </div>
        </div>

        <div class="transcript-block">
          <header>
            <strong>跟读原文</strong>
            <span>{{ result.referenceText }}</span>
          </header>
          <header>
            <strong>语音识别文本</strong>
            <span>{{ result.transcript || '（未识别到有效语音）' }}</span>
          </header>
        </div>

        <div v-if="result.issues?.length" class="advice-block">
          <h3>问题定位</h3>
          <ul>
            <li v-for="(issue, index) in result.issues" :key="index">{{ issue }}</li>
          </ul>
        </div>
        <div v-if="result.suggestions?.length" class="advice-block suggestions">
          <h3>改进建议</h3>
          <ul>
            <li v-for="(item, index) in result.suggestions" :key="index">{{ item }}</li>
          </ul>
        </div>

        <div v-if="result.sentenceFeedbacks?.length" class="sentence-block">
          <h3>逐句对比</h3>
          <div
            v-for="item in result.sentenceFeedbacks"
            :key="item.index"
            class="sentence-item"
            :class="item.level.toLowerCase()"
          >
            <div class="sentence-head">
              <span class="sentence-index">#{{ item.index }}</span>
              <el-tag size="small" :type="levelTagType(item.level)" effect="plain">
                {{ levelTagLabel(item.level) }}
              </el-tag>
              <span class="sentence-text">{{ item.text }}</span>
            </div>
            <p v-if="item.issue" class="sentence-issue">{{ item.issue }}</p>
            <p class="sentence-suggestion">{{ item.suggestion }}</p>
            <div class="sentence-demo">
              <span>示范话术：{{ item.demoText }}</span>
              <el-button link type="primary" size="small" @click="speak(item.demoText)">
                朗读示范
              </el-button>
            </div>
          </div>
        </div>
      </section>

      <section class="panel history-panel">
        <div class="panel-head">
          <h2>跟读训练历史</h2>
          <div class="history-head-right">
            <span class="panel-sub">共 {{ total }} 条</span>
            <el-button size="small" :loading="historyLoading" @click="loadRecords">刷新</el-button>
          </div>
        </div>
        <el-table
          v-loading="historyLoading"
          :data="records"
          row-key="id"
          class="history-table"
          empty-text="还没有跟读训练记录，完成一次评测后会显示在这里"
        >
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="record-detail">
                <p><strong>原文：</strong>{{ row.referenceText }}</p>
                <p><strong>识别：</strong>{{ row.transcript || '（未识别到有效语音）' }}</p>
                <div v-if="row.issues?.length">
                  <strong>问题：</strong>
                  <ul>
                    <li v-for="(issue, index) in row.issues" :key="index">{{ issue }}</li>
                  </ul>
                </div>
                <div v-if="row.suggestions?.length">
                  <strong>建议：</strong>
                  <ul>
                    <li v-for="(item, index) in row.suggestions" :key="index">{{ item }}</li>
                  </ul>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="训练时间" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.createdAt }}</span>
            </template>
          </el-table-column>
          <el-table-column label="综合分" width="90">
            <template #default="{ row }">
              <strong :style="{ color: scoreColor(row.totalScore) }">
                {{ row.totalScore.toFixed(1) }}
              </strong>
            </template>
          </el-table-column>
          <el-table-column label="准确度" width="85">
            <template #default="{ row }">{{ numText(row.pronunciationScore, 1) }}</template>
          </el-table-column>
          <el-table-column label="语调" width="80">
            <template #default="{ row }">{{ numText(row.intonationScore, 1) }}</template>
          </el-table-column>
          <el-table-column label="音量" width="80">
            <template #default="{ row }">{{ numText(row.volumeScore, 1) }}</template>
          </el-table-column>
          <el-table-column label="语速" width="80">
            <template #default="{ row }">{{ numText(row.fluencyScore, 1) }}</template>
          </el-table-column>
          <el-table-column label="字错率" width="90">
            <template #default="{ row }">{{ percentText(row.cer) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="viewRecord(row)">
                查看详情
              </el-button>
            </template>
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
  padding: 18px 20px;
  margin-top: 16px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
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

.panel-sub {
  font-size: 12px;
  color: #8aa0b3;
}

.preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.record-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.recording-hint {
  font-size: 13px;
  color: #d9534f;
}

.hidden-input {
  display: none;
}

.audio-preview {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-top: 12px;
}

.audio-name {
  font-size: 13px;
  color: #35516b;
}

.audio-player {
  height: 36px;
  max-width: 100%;
}

.hint-text {
  margin: 10px 0 0;
  font-size: 12px;
  color: #8aa0b3;
}

.result-top {
  display: flex;
  flex-wrap: wrap;
  gap: 20px;
  align-items: stretch;
}

.total-score {
  display: flex;
  flex-direction: column;
  gap: 4px;
  justify-content: center;
  min-width: 150px;
  padding: 16px 20px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 12px;
}

.total-score span {
  font-size: 12px;
  color: #6a8095;
}

.total-score strong {
  font-size: 40px;
  line-height: 1.1;
}

.sub-scores {
  display: grid;
  grid-template-columns: repeat(4, minmax(140px, 1fr));
  gap: 12px;
  flex: 1;
}

.sub-scores > div {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 12px 14px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

.sub-scores span {
  font-size: 12px;
  color: #6a8095;
}

.sub-scores strong {
  font-size: 22px;
  color: #14506f;
}

.sub-scores small {
  font-size: 11px;
  color: #8aa0b3;
}

.transcript-block {
  display: grid;
  gap: 8px;
  margin-top: 14px;
}

.transcript-block header {
  display: grid;
  grid-template-columns: 96px 1fr;
  gap: 10px;
  padding: 10px 14px;
  font-size: 13px;
  line-height: 1.7;
  color: #1f3a52;
  background: #f7fafc;
  border-radius: 10px;
}

.transcript-block strong {
  color: #14506f;
}

.advice-block {
  margin-top: 14px;
}

.advice-block h3,
.sentence-block h3 {
  margin: 0 0 8px;
  font-size: 14px;
  color: #14506f;
}

.advice-block ul {
  padding-left: 20px;
  margin: 0;
  font-size: 13px;
  line-height: 1.8;
  color: #35516b;
}

.advice-block.suggestions ul {
  color: #2f7d7d;
}

.sentence-block {
  margin-top: 16px;
}

.sentence-item {
  padding: 12px 14px;
  margin-bottom: 8px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-left: 3px solid #2fa56a;
  border-radius: 10px;
}

.sentence-item.warn {
  border-left-color: #e6a23c;
}

.sentence-item.error {
  border-left-color: #d9534f;
}

.sentence-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.sentence-index {
  font-size: 12px;
  color: #8aa0b3;
}

.sentence-text {
  font-size: 13px;
  color: #16324a;
}

.sentence-issue {
  margin: 6px 0 0;
  font-size: 12px;
  color: #b28335;
}

.sentence-suggestion {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #35516b;
}

.sentence-demo {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 6px;
  font-size: 12px;
  color: #6a8095;
}

.history-head-right {
  display: flex;
  gap: 10px;
  align-items: center;
}

.history-table {
  width: 100%;
}

.record-detail {
  display: grid;
  gap: 8px;
  padding: 4px 12px 8px;
  font-size: 13px;
  line-height: 1.7;
  color: #35516b;
}

.record-detail p {
  margin: 0;
  word-break: break-word;
}

.record-detail ul {
  padding-left: 20px;
  margin: 4px 0 0;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
}

.pagination {
  justify-content: flex-end;
  margin-top: 12px;
}

@media (max-width: 900px) {
  .sub-scores {
    grid-template-columns: repeat(2, minmax(140px, 1fr));
  }
}

@media (max-width: 640px) {
  .page-main {
    width: calc(100% - 24px);
    padding: 18px 0 40px;
  }

  .sub-scores {
    grid-template-columns: 1fr;
  }
}
</style>
