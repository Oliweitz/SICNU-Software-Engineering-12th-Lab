<script setup lang="ts">
/* 页面导读（任务发布与小组选择）：
 * - 列表：loadRows()；新建/编辑：openCreate() / openEdit()；
 * - 选组：loadGroupOptions(clazzId) 按班级加载小组，groupName 显示在任务卡片；
 * - 提交：buildPayload() 把 groupId 写入 TaskSaveRequest，groupId 为空表示全班任务；
 * - 后端对应 TaskController / TaskServiceImpl；学生任务列表和详情可见性都在后端判断；
 * - 切换班级时清空不适用于新班级的小组选择，避免把旧小组 id 发到后端。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import { listClazzGroups, listClazzes, type Clazz, type GroupVO } from '../api/clazz'
import { listResources, type Resource } from '../api/resource'
import {
  closeTask,
  createTask,
  listTasks,
  updateTask,
  type DimensionWeight,
  type Task,
  type TaskSaveRequest,
} from '../api/task'

const router = useRouter()
const auth = useAuthStore()
const canManage = computed(() => auth.hasPermission('task:manage'))
const isStudent = computed(() => (auth.user?.roles ?? []).includes('STUDENT'))

const dimensionMeta: DimensionWeight[] = [
  { key: 'content', name: '教学内容', weight: 25 },
  { key: 'expression', name: '教学表达', weight: 25 },
  { key: 'posture', name: '教姿教态', weight: 15 },
  { key: 'interaction', name: '课堂互动', weight: 15 },
  { key: 'board', name: '板书呈现', weight: 10 },
  { key: 'time', name: '时间管理', weight: 10 },
]

const loading = ref(false)
const rows = ref<Task[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const keyword = ref('')
const status = ref('')
const clazzFilter = ref<number | ''>('')

const subjectDict = ref<DictItem[]>([])
const stageDict = ref<DictItem[]>([])
const textbookDict = ref<DictItem[]>([])
const modeDict = ref<DictItem[]>([])
const statusDict = ref<DictItem[]>([])
const subjectLabels = computed(() => toLabelMap(subjectDict.value))
const stageLabels = computed(() => toLabelMap(stageDict.value))
const modeLabels = computed(() => toLabelMap(modeDict.value))
const statusLabels = computed(() => toLabelMap(statusDict.value))

const clazzOptions = ref<Clazz[]>([])
const groupOptions = ref<GroupVO[]>([])
const groupLoading = ref(false)

const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref<number | null>(null)
const form = reactive({
  title: '',
  clazzId: null as number | null,
  groupId: null as number | null,
  subject: '',
  stage: '',
  textbookVersion: '',
  mode: 'FREE',
  durationMinutes: 10,
  deadline: '',
  weights: {} as Record<string, number>,
  knowledgePoints: '',
})

async function loadDicts() {
  try {
    const [subjects, stages, textbooks, modes, statuses] = await Promise.all([
      listDictItems('subject'),
      listDictItems('stage'),
      listDictItems('textbook_version'),
      listDictItems('teach_mode'),
      listDictItems('task_status'),
    ])
    subjectDict.value = subjects
    stageDict.value = stages
    textbookDict.value = textbooks
    modeDict.value = modes
    statusDict.value = statuses
  } catch {
    // 字典失败时保留编码展示
  }
}

async function loadClazzOptions() {
  const result = await listClazzes({ pageNum: 1, pageSize: 100 })
  clazzOptions.value = result.records
}

/** 按班级加载可选小组；切换班级时清空不再有效的小组选择 */
async function loadGroupOptions(clazzId: number | null) {
  if (!clazzId) {
    groupOptions.value = []
    return
  }
  groupLoading.value = true
  try {
    const items = await listClazzGroups(clazzId)
    if (form.clazzId !== clazzId) return
    groupOptions.value = items
    if (form.groupId !== null && !items.some((item) => item.id === form.groupId)) {
      form.groupId = null
    }
  } catch {
    groupOptions.value = []
  } finally {
    groupLoading.value = false
  }
}

async function loadRows() {
  loading.value = true
  try {
    const result = await listTasks({
      keyword: keyword.value.trim() || undefined,
      status: status.value || undefined,
      clazzId: clazzFilter.value === '' ? undefined : clazzFilter.value,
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

function resetWeights() {
  form.weights = Object.fromEntries(dimensionMeta.map((item) => [item.key, item.weight]))
}

// 评分细则模板（资源库 type=RUBRIC）导入
const rubricPickerVisible = ref(false)
const rubricLoading = ref(false)
const rubricTemplates = ref<Resource[]>([])

async function openRubricPicker() {
  rubricPickerVisible.value = true
  rubricLoading.value = true
  try {
    const result = await listResources({ type: 'RUBRIC', pageNum: 1, pageSize: 100 })
    rubricTemplates.value = result.records
  } catch {
    rubricTemplates.value = []
  } finally {
    rubricLoading.value = false
  }
}

function applyRubricTemplate(row: Resource) {
  try {
    const parsed = JSON.parse(row.content || '')
    const dimensions: unknown = parsed?.dimensions
    if (!Array.isArray(dimensions) || dimensions.length === 0) {
      throw new Error('missing dimensions')
    }
    let applied = 0
    for (const item of dimensions) {
      const key = String((item as { key?: unknown })?.key ?? '')
      const weight = Number((item as { weight?: unknown })?.weight)
      if (
        dimensionMeta.some((meta) => meta.key === key) &&
        Number.isFinite(weight) &&
        weight > 0
      ) {
        form.weights[key] = Math.max(1, Math.min(100, Math.round(weight)))
        applied++
      }
    }
    if (applied === 0) {
      throw new Error('no valid dimension')
    }
    const points: unknown = parsed?.knowledgePoints
    if (Array.isArray(points) && points.length > 0 && !form.knowledgePoints.trim()) {
      form.knowledgePoints = points
        .map((item) => String(item).trim())
        .filter(Boolean)
        .join('，')
    }
    rubricPickerVisible.value = false
    ElMessage.success(`已导入「${row.title}」的 ${applied} 个维度权重`)
  } catch {
    ElMessage.error('评分细则模板内容不是合法 JSON 或缺少有效的维度权重')
  }
}

function openCreate() {
  if (clazzOptions.value.length === 0) {
    ElMessage.warning('请先在「班级管理」中创建班级')
    return
  }
  editingId.value = null
  form.title = ''
  form.clazzId = clazzOptions.value[0]?.id ?? null
  form.groupId = null
  groupOptions.value = []
  form.subject = clazzOptions.value[0]?.course ?? ''
  form.stage = ''
  form.textbookVersion = ''
  form.mode = 'FREE'
  form.durationMinutes = 10
  form.deadline = ''
  form.knowledgePoints = ''
  resetWeights()
  dialogVisible.value = true
  void loadGroupOptions(form.clazzId)
}

function openEdit(row: Task) {
  editingId.value = row.id
  form.title = row.title
  form.clazzId = row.clazzId
  form.groupId = row.groupId ?? null
  form.subject = row.subject
  form.stage = row.stage
  form.textbookVersion = row.textbookVersion ?? ''
  form.mode = row.mode
  form.durationMinutes = row.durationMinutes
  form.deadline = row.deadline ?? ''
  resetWeights()
  if (row.rubric?.dimensions) {
    for (const dimension of row.rubric.dimensions) {
      form.weights[dimension.key] = dimension.weight
    }
  }
  form.knowledgePoints = (row.rubric?.knowledgePoints ?? []).join('，')
  dialogVisible.value = true
  void loadGroupOptions(row.clazzId)
}

function onClazzChange(clazzId: number) {
  const selected = clazzOptions.value.find((item) => item.id === clazzId)
  if (selected) {
    form.subject = selected.course
  }
  form.groupId = null
  void loadGroupOptions(clazzId)
}

function buildPayload(): TaskSaveRequest | null {
  if (!form.title.trim() || !form.clazzId || !form.subject || !form.stage || !form.mode) {
    ElMessage.warning('请完整填写任务标题、班级、学科、学段与训练模式')
    return null
  }
  const dimensions = dimensionMeta.map((meta) => ({
    key: meta.key,
    name: meta.name,
    weight: Number(form.weights[meta.key] ?? 0),
  }))
  if (dimensions.some((item) => !item.weight || item.weight <= 0)) {
    ElMessage.warning('每个评分维度的权重都必须大于 0')
    return null
  }
  return {
    title: form.title.trim(),
    clazzId: form.clazzId,
    groupId: typeof form.groupId === 'number' ? form.groupId : null,
    subject: form.subject,
    stage: form.stage,
    textbookVersion: form.textbookVersion || null,
    mode: form.mode,
    durationMinutes: form.durationMinutes,
    deadline: form.deadline || null,
    rubric: {
      dimensions,
      knowledgePoints: form.knowledgePoints
        .split(/[，,、\n]/)
        .map((item) => item.trim())
        .filter(Boolean),
    },
  }
}

async function saveTask() {
  const payload = buildPayload()
  if (!payload) return
  saving.value = true
  try {
    if (editingId.value) {
      await updateTask(editingId.value, payload)
      ElMessage.success('任务已更新')
    } else {
      await createTask(payload)
      ElMessage.success('任务已发布')
    }
    dialogVisible.value = false
    await loadRows()
  } finally {
    saving.value = false
  }
}

async function close(row: Task) {
  try {
    await ElMessageBox.confirm(`关闭任务「${row.title}」后学生将不能继续提交试讲。`, '关闭任务', {
      type: 'warning',
    })
  } catch {
    return
  }
  await closeTask(row.id)
  ElMessage.success('任务已关闭')
  await loadRows()
}

function goSubmit(row: Task) {
  // 任务绑定虚拟课堂：进入课堂页后自动导入任务信息、评分细则与教案模板
  router.push({ path: '/classroom', query: { taskId: row.id } })
}

function goReport(row: Task) {
  if (row.myTrialId) {
    router.push(`/reports/${row.myTrialId}`)
  }
}

function isOverdue(task: Task) {
  return Boolean(task.deadline && new Date(task.deadline.replace(' ', 'T')).getTime() < Date.now())
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadDicts()
  await Promise.all([loadRows(), canManage.value ? loadClazzOptions() : Promise.resolve()])
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="试讲任务 · 发布与领取" />

    <main class="page-main">
      <PageHeader
        eyebrow="核心流程"
        title="试讲任务"
        description="教师按班级发布试讲任务，配置学段、教材版本、训练模式与评分权重；师范生领取任务并提交试讲稿，提交后自动生成 AI 评测报告。"
      >
        <template #actions>
          <el-button v-if="canManage" type="primary" @click="openCreate">发布任务</el-button>
        </template>
      </PageHeader>

      <section class="panel filter-panel">
        <el-input
          v-model="keyword"
          placeholder="搜索任务标题"
          clearable
          class="filter-keyword"
          @keyup.enter="search"
          @clear="search"
        />
        <el-select v-model="clazzFilter" placeholder="班级" clearable class="filter-select">
          <el-option
            v-for="item in clazzOptions"
            :key="item.id"
            :label="item.name"
            :value="item.id"
          />
        </el-select>
        <el-select v-model="status" placeholder="状态" clearable class="filter-select">
          <el-option
            v-for="item in statusDict"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button
          @click="
            keyword = '';
            status = '';
            clazzFilter = '';
            search()
          "
        >
          重置
        </el-button>
      </section>

      <section class="panel table-panel">
        <div class="table-scroll table-scroll--wide">
          <el-table v-loading="loading" :data="rows" row-key="id" size="default">
          <el-table-column label="任务" min-width="240">
            <template #default="{ row }">
              <div class="task-cell">
                <div class="task-title">
                  <strong>{{ row.title }}</strong>
                  <el-tag v-if="row.groupName" size="small" type="warning" effect="plain">
                    小组：{{ row.groupName }}
                  </el-tag>
                </div>
                <span>
                  {{ row.clazzName || '—' }} ·
                  {{ subjectLabels[row.subject] ?? row.subject }} ·
                  {{ stageLabels[row.stage] ?? row.stage }} ·
                  {{ modeLabels[row.mode] ?? row.mode }}
                </span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="时长" width="80" align="center">
            <template #default="{ row }">{{ row.durationMinutes }} 分钟</template>
          </el-table-column>
          <el-table-column label="截止时间" width="170">
            <template #default="{ row }">
              <span v-if="row.deadline" class="mono" :class="{ overdue: isOverdue(row) }">
                {{ row.deadline }}
              </span>
              <span v-else class="muted">不限</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="96" align="center">
            <template #default="{ row }">
              <el-tag
                size="small"
                :type="row.status === 'PUBLISHED' ? 'success' : row.status === 'CLOSED' ? 'info' : 'warning'"
                effect="plain"
              >
                {{ statusLabels[row.status] ?? row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="发布人" width="110">
            <template #default="{ row }">{{ row.creatorName || '—' }}</template>
          </el-table-column>
          <el-table-column v-if="!isStudent" label="试讲数" width="86" align="center">
            <template #default="{ row }">
              <strong class="count">{{ row.trialCount }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="190" align="center">
            <template #default="{ row }">
              <template v-if="isStudent">
                <el-button
                  v-if="!row.myTrialId && row.status === 'PUBLISHED' && !isOverdue(row)"
                  link
                  type="primary"
                  @click="goSubmit(row)"
                >
                  去试讲
                </el-button>
                <el-button v-else-if="row.myTrialId" link type="success" @click="goReport(row)">
                  查看报告
                </el-button>
                <span v-else class="muted">不可提交</span>
              </template>
              <template v-else-if="canManage">
                <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
                <el-button
                  v-if="row.status === 'PUBLISHED'"
                  link
                  type="warning"
                  @click="close(row)"
                >
                  关闭
                </el-button>
              </template>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="暂无试讲任务"
              :hint="
                canManage
                  ? '发布第一个任务，让学生开始试讲训练。'
                  : '教师发布任务后会出现在这里。'
              "
              :action-label="canManage ? '发布任务' : undefined"
              @action="openCreate"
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

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑试讲任务' : '发布试讲任务'"
      width="760px"
    >
      <el-form label-width="92px">
        <el-form-item label="任务标题" required>
          <el-input v-model="form.title" maxlength="100" placeholder="如：《分数的初步认识》无生试讲" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="发布班级" required>
            <el-select v-model="form.clazzId" class="full" @change="onClazzChange">
              <el-option
                v-for="item in clazzOptions"
                :key="item.id"
                :label="`${item.name}（${subjectLabels[item.course] ?? item.course}）`"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="指定小组">
            <el-select
              v-model="form.groupId"
              clearable
              class="full"
              :loading="groupLoading"
              placeholder="不指定（发给全班）"
              no-data-text="该班级还没有小组"
            >
              <el-option
                v-for="item in groupOptions"
                :key="item.id"
                :label="`${item.name}（${item.memberCount} 人）`"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="学科" required>
            <el-select v-model="form.subject" class="full">
              <el-option
                v-for="item in subjectDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="学段" required>
            <el-select v-model="form.stage" class="full">
              <el-option
                v-for="item in stageDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="教材版本">
            <el-select v-model="form.textbookVersion" clearable class="full">
              <el-option
                v-for="item in textbookDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="训练模式" required>
            <el-select v-model="form.mode" class="full">
              <el-option
                v-for="item in modeDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="规定时长" required>
            <el-input-number v-model="form.durationMinutes" :min="1" :max="300" class="full" />
          </el-form-item>
          <el-form-item label="截止时间">
            <el-date-picker
              v-model="form.deadline"
              type="datetime"
              value-format="YYYY-MM-DD HH:mm:ss"
              placeholder="不设截止可留空"
              class="full"
            />
          </el-form-item>
        </div>

        <p class="form-hint">
          训练模式决定试讲的组织方式；教材版本用于题目与统计筛选，可留空。
          指定小组后该任务只对该组学生可见，留空表示发给全班；小组可在「班级管理」中维护。
        </p>

        <el-form-item label="知识点">
          <el-input
            v-model="form.knowledgePoints"
            placeholder="用逗号分隔，如：平均分，分数单位，几分之一"
          />
        </el-form-item>

        <el-form-item label="评分权重">
          <div class="weight-toolbar">
            <el-button size="small" plain type="primary" @click="openRubricPicker">
              从资源库导入评分细则模板
            </el-button>
            <el-button size="small" link @click="resetWeights">恢复默认权重</el-button>
          </div>
          <div class="weight-grid">
            <div v-for="meta in dimensionMeta" :key="meta.key" class="weight-item">
              <span>{{ meta.name }}</span>
              <el-input-number
                v-model="form.weights[meta.key]"
                :min="1"
                :max="100"
                size="small"
                controls-position="right"
              />
            </div>
          </div>
          <p class="form-hint">
            权重用于计算总分：维度分 × 权重后归一化，数值越大该维度影响越大。
            当前规则引擎产出五维（教学内容、教学表达、课堂互动、板书呈现、时间管理），
            未产出的维度不参与总分。
          </p>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveTask">保存并发布</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rubricPickerVisible" title="从资源库导入评分细则模板" width="680px">
      <el-table
        v-loading="rubricLoading"
        :data="rubricTemplates"
        row-key="id"
        empty-text="资源库中暂无评分细则模板（RUBRIC），请先在「题库与教学资源」中维护"
      >
        <el-table-column prop="title" label="模板名称" min-width="220" />
        <el-table-column label="学科" width="100">
          <template #default="{ row }">{{ subjectLabels[row.subject] ?? row.subject }}</template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="170" />
        <el-table-column label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="applyRubricTemplate(row)">导入</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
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

.filter-keyword {
  width: 260px;
}

.filter-select {
  width: 150px;
}

.table-panel {
  padding: 8px 14px 16px;
}

.task-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.task-title {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.task-cell strong {
  color: #1f3a52;
}

.task-cell span {
  font-size: 12px;
  color: #7d93a8;
}

.count {
  color: #14506f;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.overdue {
  color: #c0392b;
}

.muted {
  color: #8aa0b3;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 18px;
}

.full {
  width: 100%;
}

.weight-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px 18px;
  width: 100%;
}

.weight-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  width: 100%;
  margin-bottom: 8px;
}

.weight-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 10px;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 8px;
}

.weight-item span {
  font-size: 12px;
  color: #4a647b;
}

.form-hint {
  width: 100%;
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8a99a8;
}

/* md：任务表单与权重矩阵由 3 列降为 2 列 */
@media (max-width: 900px) {
  .table-panel {
    padding: 8px 10px 14px;
  }

  .weight-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

/* sm：筛选整行、任务表单单列、权重单列，按钮不溢出 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .filter-panel {
    padding: 14px;
  }

  .filter-keyword,
  .filter-select {
    width: 100%;
  }

  .table-panel {
    padding: 6px 8px 12px;
  }

  .form-grid,
  .weight-grid {
    grid-template-columns: 1fr;
  }

  .pagination {
    justify-content: center;
  }
}
</style>
