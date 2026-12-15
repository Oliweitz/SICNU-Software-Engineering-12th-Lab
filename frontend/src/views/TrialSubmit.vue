<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import PageHeader from '../components/PageHeader.vue'
import TrialRecorder from '../components/TrialRecorder.vue'
import { useAuthStore } from '../stores/auth'
import { getTask, type Task } from '../api/task'
import { reEvaluateTrial, submitTrial, uploadTrialMedia } from '../api/trial'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'

/** TrialRecorder 通过 defineExpose 暴露的方法（*.vue 模块声明在 tsc 下只有通用组件类型） */
interface TrialRecorderHandle {
  uploadPending: (trialId?: number) => Promise<boolean>
  hasPendingRecording: () => boolean
  isBusy: () => boolean
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const task = ref<Task | null>(null)
const loading = ref(false)
const submitting = ref(false)
const audioFile = ref<File | null>(null)
const videoFile = ref<File | null>(null)
/** 媒体提供方式：默认保持「上传文件」，避免影响已有提交流程 */
const mediaMode = ref<'upload' | 'record'>('upload')
const recorderRef = ref<TrialRecorderHandle | null>(null)
/** 录制组件占用中（录制/上传/待上传文件）：锁住媒体方式切换，避免丢失录制内容 */
const recorderLocked = ref(false)
/** 在线录制上传用的试讲 id：已有试讲时直接用，提交新试讲后填充 */
const recordTrialId = ref<number | null>(null)
const reevaluating = ref(false)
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

/** 语音识别 sidecar 只接受 WAV，其他音频仅保存回放 */
const audioIsWav = computed(() => {
  const file = audioFile.value
  return file ? /\.wav$/i.test(file.name) : null
})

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
    recordTrialId.value = task.value.myTrialId ?? null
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
  if (mediaMode.value === 'record' && recorderRef.value?.isBusy()) {
    ElMessage.warning('正在录制或上传，请先结束录制并等待上传完成后再提交')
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
    let uploaded = false
    if (audioFile.value) {
      try {
        await uploadTrialMedia(report.trialId, 'audio', audioFile.value)
        uploaded = true
      } catch {
        failed.push('音频')
      }
    }
    if (videoFile.value) {
      try {
        await uploadTrialMedia(report.trialId, 'video', videoFile.value)
        uploaded = true
      } catch {
        failed.push('视频')
      }
    }
    // 在线录制：先把组件里待上传的录制文件传到本次试讲，再同步试讲 id 供后续重录上传
    if (mediaMode.value === 'record' && recorderRef.value?.hasPendingRecording()) {
      try {
        if (await recorderRef.value.uploadPending(report.trialId)) {
          uploaded = true
        } else {
          failed.push('录制视频')
        }
      } catch {
        failed.push('录制视频')
      }
    }
    recordTrialId.value = report.trialId
    if (uploaded) {
      try {
        // 上传本身只落文件；显式重评测把音视频（ASR/姿态）纳入报告
        await reEvaluateTrial(report.trialId)
      } catch {
        failed.push('重新评测')
      }
    }
    if (failed.length > 0) {
      ElMessage.warning(`试讲已提交，但${failed.join('、')}失败，报告仍可查看`)
    } else if (uploaded) {
      ElMessage.success(
        audioIsWav.value === false
          ? '试讲已提交，音视频已上传并完成评测（非 WAV 音频仅用于回放，未做语音识别）'
          : '试讲已提交，音视频已上传并完成评测',
      )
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
  if (audioFile.value && !/\.wav$/i.test(audioFile.value.name)) {
    ElMessage.warning('语音识别仅支持 16kHz WAV 音频；该文件将只保存用于回放，不参与语音识别')
  }
}

function onVideoPick(event: Event) {
  const input = event.target as HTMLInputElement
  videoFile.value = input.files?.[0] ?? null
}

/** 在线录制上传完成：只提示，不自动提交试讲 */
function onRecorded() {
  // 提交过程中的上传由 submit() 统一汇总提示，避免重复弹窗
  if (submitting.value) return
  ElMessage.success('录制视频已上传，可继续提交试讲；若已有报告可点击「重新评测」纳入评测')
}

/** 把已上传的录制视频纳入评测（仅当该任务已有试讲记录时可用） */
async function reEvaluateUploaded() {
  const trialId = recordTrialId.value
  if (!trialId) return
  reevaluating.value = true
  try {
    await reEvaluateTrial(trialId)
    ElMessage.success('已重新评测，正在打开报告')
    router.push(`/reports/${trialId}`)
  } catch {
    // 失败原因已由 http 拦截器统一提示
  } finally {
    reevaluating.value = false
  }
}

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
              <div v-if="task.groupName"><dt>小组</dt><dd>{{ task.groupName }}</dd></div>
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
              <h2>试讲音视频</h2>
              <span>可选</span>
            </div>
            <el-radio-group
              v-model="mediaMode"
              size="small"
              class="media-mode"
              :disabled="recorderLocked"
            >
              <el-radio-button value="upload">上传文件</el-radio-button>
              <el-radio-button value="record">在线录制</el-radio-button>
            </el-radio-group>
            <template v-if="mediaMode === 'upload'">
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
                语音识别仅支持 16kHz / 16bit / 单声道 WAV 音频，上传后会自动比对试讲稿并把普通话表现计入教学表达维度；MP3、M4A 等其他格式仅保存用于回放，不参与语音识别（报告页会提示原因）。
              </p>
              <p v-if="audioIsWav === false" class="hint warning-hint">
                当前音频「{{ audioFile?.name }}」不是 WAV，将只保存回放、不做语音识别。
              </p>
            </template>
            <template v-else>
              <TrialRecorder
                ref="recorderRef"
                :trial-id="recordTrialId"
                @recorded="onRecorded"
                @lock="recorderLocked = $event"
              />
              <p class="hint">
                在线录制需要授权摄像头 / 麦克风，请使用 https 或 localhost 打开；输出为 WebM 视频（Safari 可能无法回放，建议使用 Chrome / Edge）。未共享屏幕时以板书白板作为主画面。
              </p>
              <el-button
                v-if="recordTrialId"
                size="small"
                class="reevaluate-button"
                :loading="reevaluating"
                @click="reEvaluateUploaded"
              >
                重新评测并查看报告
              </el-button>
            </template>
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
  width: min(var(--page-standard), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.tip {
  margin-bottom: 16px;
}

.warning-hint {
  color: #b28335;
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

.media-picker {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.media-mode {
  margin-bottom: 10px;
}

.reevaluate-button {
  margin-top: 10px;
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

/* lg：编辑区与侧栏在 1200px 以下改为上下排，避免编辑区被压窄 */
@media (max-width: 1200px) {
  .submit-grid {
    grid-template-columns: 1fr;
  }
}

/* sm：收紧页面与卡片留白，提交按钮保证触控高度 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .panel {
    padding: 16px;
  }

  .submit-button {
    min-height: 44px;
  }
}
</style>
