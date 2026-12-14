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
import { listTrials, submitTrial, type Trial } from '../api/trial'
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
  type: 'EVENT' | 'SYSTEM' | 'TEACHER'
  text: string
  behavior?: string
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

function connectWebSocket(sessionId: number) {
  clearReconnectTimer()
  closeSocketSilently()
  const ws = new WebSocket(classroomWebSocketUrl(sessionId, auth.token))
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
        // 以服务端 CONNECTED 作为连接成功的确认（握手被拒时 onopen 仍会触发）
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
      } else if (message.type === 'CLASSROOM_END') {
        if (session.value) {
          session.value = { ...session.value, status: 'ENDED' }
        }
        pushFeed({ time: message.occurredAt ?? '', type: 'SYSTEM', text: '课堂脚本播放结束' })
        manualClose = true
        clearReconnectTimer()
        reconnecting.value = false
        connected.value = false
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
  closeSocketSilently()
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

      <div v-if="session" class="classroom-grid">
        <section class="panel seats-panel">
          <div class="panel-head">
            <h2>{{ session.taskTitle }}</h2>
            <span>{{
              session.status === 'ENDED'
                ? '课堂已结束'
                : connected
                  ? '实时连接中'
                  : reconnecting
                    ? '连接中断，正在重连…'
                    : '连接已断开'
            }}</span>
          </div>
          <div class="seat-grid" :style="{ '--cols': Math.min(8, Math.max(4, Math.ceil(Math.sqrt(seats.length)))) }">
            <div
              v-for="seat in seats"
              :key="seat.no"
              class="seat"
              :class="behaviorClass(seat.behavior)"
              :title="`${seat.no} 号 · ${behaviorLabels[seat.behavior] ?? seat.behavior}${
                seat.content ? ' · ' + seat.content : ''
              }`"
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
              <span class="feed-text">{{ item.text }}</span>
            </div>
            <el-empty v-if="feed.length === 0" description="等待课堂事件…" :image-size="60" />
          </div>
          <div v-if="canSendMessage && session.status === 'RUNNING'" class="message-bar">
            <el-input
              v-model="teacherMessage"
              placeholder="教师提醒，如：请同学们看黑板"
              maxlength="100"
              @keyup.enter="sendMessage"
            />
            <el-button type="primary" @click="sendMessage">发送</el-button>
          </div>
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
