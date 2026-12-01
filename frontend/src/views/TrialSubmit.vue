<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import { useAuthStore } from '../stores/auth'
import { getTask, type Task } from '../api/task'
import { submitTrial } from '../api/trial'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const task = ref<Task | null>(null)
const loading = ref(false)
const submitting = ref(false)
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
    ElMessage.success('试讲已提交，AI 评测完成')
    router.replace(`/reports/${report.trialId}`)
  } finally {
    submitting.value = false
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
      <section class="page-head">
        <div>
          <p class="eyebrow">试讲提交</p>
          <h1>{{ task?.title || '加载中…' }}</h1>
          <p class="page-desc">
            {{ task?.clazzName }} · {{ task?.durationMinutes }} 分钟 · 提交后立即生成评测报告。
            请使用 [导入] [新授] [练习] [小结] [作业] 标记环节，用 [板书] 标记板书内容。
          </p>
        </div>
        <el-button @click="router.push('/tasks')">返回任务列表</el-button>
      </section>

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
  width: min(1280px, calc(100% - 64px));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 18px;
}

.eyebrow {
  margin: 0 0 6px;
  font-size: 12px;
  font-weight: 600;
  color: #2fa5a5;
  letter-spacing: 0.16em;
  text-transform: uppercase;
}

.page-head h1 {
  margin: 0 0 8px;
  font-size: 27px;
  color: #142d43;
}

.page-desc {
  max-width: 880px;
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #6a8095;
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

@media (max-width: 1080px) {
  .submit-grid {
    grid-template-columns: 1fr;
  }
}
</style>
