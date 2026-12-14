<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import {
  createQuestion,
  createResource,
  deleteQuestion,
  deleteResource,
  fetchResourceFileBlob,
  listQuestions,
  listResources,
  updateQuestion,
  updateResource,
  uploadResourceFile,
  type Question,
  type Resource,
} from '../api/resource'

const auth = useAuthStore()
const canManage = computed(() => auth.hasPermission('resource:manage'))

const activeTab = ref<'question' | 'resource'>('question')

const rubricPlaceholder =
  '评分细则 JSON，例如 {"dimensions":[{"key":"content","name":"教学内容","weight":25}],"knowledgePoints":["平均分"]}'

const subjectDict = ref<DictItem[]>([])
const stageDict = ref<DictItem[]>([])
const questionTypeDict = ref<DictItem[]>([])
const resourceTypeDict = ref<DictItem[]>([])
const subjectLabels = computed(() => toLabelMap(subjectDict.value))
const stageLabels = computed(() => toLabelMap(stageDict.value))
const questionTypeLabels = computed(() => toLabelMap(questionTypeDict.value))
const resourceTypeLabels = computed(() => toLabelMap(resourceTypeDict.value))

const questionLoading = ref(false)
const questions = ref<Question[]>([])
const questionTotal = ref(0)
const questionPage = ref(1)
const questionPageSize = ref(10)
const questionFilters = reactive({ subject: '', stage: '', type: '', keyword: '' })

const resourceLoading = ref(false)
const resources = ref<Resource[]>([])
const resourceTotal = ref(0)
const resourcePage = ref(1)
const resourcePageSize = ref(10)
const resourceFilters = reactive({ type: '', subject: '', keyword: '' })

const questionDialogVisible = ref(false)
const questionSaving = ref(false)
const questionEditingId = ref<number | null>(null)
const questionForm = reactive({
  subject: '',
  stage: '',
  type: 'TRIAL',
  content: '',
  answerHint: '',
})

const resourceDialogVisible = ref(false)
const resourceSaving = ref(false)
const resourceEditingId = ref<number | null>(null)
const resourceFile = ref<File | null>(null)
const resourceForm = reactive({
  type: 'LESSON_PLAN',
  subject: 'GENERAL',
  title: '',
  content: '',
  filePath: '',
})

const viewVisible = ref(false)
const viewTitle = ref('')
const viewMeta = ref('')
const viewContent = ref('')

async function loadDicts() {
  try {
    const [subjects, stages, questionTypes, resourceTypes] = await Promise.all([
      listDictItems('subject'),
      listDictItems('stage'),
      listDictItems('question_type'),
      listDictItems('resource_type'),
    ])
    subjectDict.value = subjects
    stageDict.value = stages
    questionTypeDict.value = questionTypes
    resourceTypeDict.value = resourceTypes
  } catch {
    // 字典异常时保留编码展示
  }
}

async function loadQuestions() {
  questionLoading.value = true
  try {
    const result = await listQuestions({
      subject: questionFilters.subject || undefined,
      stage: questionFilters.stage || undefined,
      type: questionFilters.type || undefined,
      keyword: questionFilters.keyword.trim() || undefined,
      pageNum: questionPage.value,
      pageSize: questionPageSize.value,
    })
    questions.value = result.records
    questionTotal.value = result.total
  } finally {
    questionLoading.value = false
  }
}

async function loadResources() {
  resourceLoading.value = true
  try {
    const result = await listResources({
      type: resourceFilters.type || undefined,
      subject: resourceFilters.subject || undefined,
      keyword: resourceFilters.keyword.trim() || undefined,
      pageNum: resourcePage.value,
      pageSize: resourcePageSize.value,
    })
    resources.value = result.records
    resourceTotal.value = result.total
  } finally {
    resourceLoading.value = false
  }
}

function loadCurrent() {
  if (activeTab.value === 'question') {
    void loadQuestions()
  } else {
    void loadResources()
  }
}

watch(activeTab, loadCurrent)

function searchQuestions() {
  questionPage.value = 1
  void loadQuestions()
}

function searchResources() {
  resourcePage.value = 1
  void loadResources()
}

function openQuestionCreate() {
  questionEditingId.value = null
  questionForm.subject = 'MATH'
  questionForm.stage = 'PRIMARY'
  questionForm.type = 'TRIAL'
  questionForm.content = ''
  questionForm.answerHint = ''
  questionDialogVisible.value = true
}

function openQuestionEdit(row: Question) {
  questionEditingId.value = row.id
  questionForm.subject = row.subject
  questionForm.stage = row.stage
  questionForm.type = row.type
  questionForm.content = row.content
  questionForm.answerHint = row.answerHint ?? ''
  questionDialogVisible.value = true
}

async function saveQuestion() {
  if (!questionForm.content.trim()) {
    ElMessage.warning('题目内容不能为空')
    return
  }
  questionSaving.value = true
  try {
    const payload = {
      subject: questionForm.subject,
      stage: questionForm.stage,
      type: questionForm.type,
      content: questionForm.content.trim(),
      answerHint: questionForm.answerHint.trim() || null,
    }
    if (questionEditingId.value) {
      await updateQuestion(questionEditingId.value, payload)
      ElMessage.success('题目已更新')
    } else {
      await createQuestion(payload)
      ElMessage.success('题目已创建')
    }
    questionDialogVisible.value = false
    await loadQuestions()
  } finally {
    questionSaving.value = false
  }
}

async function removeQuestion(row: Question) {
  try {
    await ElMessageBox.confirm('删除后题目将不可用，确认删除？', '删除题目', {
      type: 'warning',
    })
  } catch {
    return
  }
  await deleteQuestion(row.id)
  ElMessage.success('题目已删除')
  await loadQuestions()
}

function openResourceCreate() {
  resourceEditingId.value = null
  resourceFile.value = null
  resourceForm.type = 'LESSON_PLAN'
  resourceForm.subject = 'GENERAL'
  resourceForm.title = ''
  resourceForm.content = ''
  resourceForm.filePath = ''
  resourceDialogVisible.value = true
}

function openResourceEdit(row: Resource) {
  resourceEditingId.value = row.id
  resourceFile.value = null
  resourceForm.type = row.type
  resourceForm.subject = row.subject
  resourceForm.title = row.title
  resourceForm.content = row.content ?? ''
  resourceForm.filePath = row.filePath ?? ''
  resourceDialogVisible.value = true
}

function onResourceFilePick(event: Event) {
  const input = event.target as HTMLInputElement
  resourceFile.value = input.files?.[0] ?? null
}

async function saveResource() {
  if (!resourceForm.title.trim()) {
    ElMessage.warning('资源标题不能为空')
    return
  }
  resourceSaving.value = true
  try {
    const payload = {
      type: resourceForm.type,
      subject: resourceForm.subject,
      title: resourceForm.title.trim(),
      content: resourceForm.content.trim() || null,
      filePath: resourceForm.filePath.trim() || null,
    }
    let savedId = resourceEditingId.value
    const isUpdate = Boolean(savedId)
    if (savedId) {
      await updateResource(savedId, payload)
    } else {
      savedId = await createResource(payload)
      resourceEditingId.value = savedId
    }
    if (resourceFile.value) {
      try {
        await uploadResourceFile(savedId, resourceFile.value)
      } catch {
        ElMessage.warning('资源已保存，但附件上传失败，请重试')
        return
      }
    }
    ElMessage.success(isUpdate ? '资源已更新' : '资源已创建')
    resourceDialogVisible.value = false
    await loadResources()
  } finally {
    resourceSaving.value = false
  }
}

async function downloadResource(row: {
  id: number
  title: string
  filePath: string | null
}) {
  if (!row.filePath) return
  try {
    const blob = await fetchResourceFileBlob(row.id)
    const dot = row.filePath.lastIndexOf('.')
    const ext = dot >= 0 ? row.filePath.slice(dot) : ''
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${row.title || 'resource'}${ext}`
    document.body.appendChild(link)
    link.click()
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  }
}

async function removeResource(row: Resource) {
  try {
    await ElMessageBox.confirm('删除后资源将不可用，确认删除？', '删除资源', {
      type: 'warning',
    })
  } catch {
    return
  }
  await deleteResource(row.id)
  ElMessage.success('资源已删除')
  await loadResources()
}

function viewQuestion(row: Question) {
  viewTitle.value = `${subjectLabels.value[row.subject] ?? row.subject} · ${
    stageLabels.value[row.stage] ?? row.stage
  } · ${questionTypeLabels.value[row.type] ?? row.type}`
  viewMeta.value = `创建时间：${row.createdAt}`
  viewContent.value = `${row.content}${row.answerHint ? `\n\n【答题要点】\n${row.answerHint}` : ''}`
  viewVisible.value = true
}

function viewResource(row: Resource) {
  viewTitle.value = row.title
  viewMeta.value = `${resourceTypeLabels.value[row.type] ?? row.type} · ${
    subjectLabels.value[row.subject] ?? row.subject
  } · 更新时间：${row.updatedAt}`
  viewContent.value = row.content || '（无文本内容）'
  viewVisible.value = true
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadDicts()
  loadCurrent()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="题库与教学资源" />

    <main class="page-main">
      <PageHeader
        eyebrow="备课支持"
        title="题库与教学资源"
        description="按学段 / 学科 / 教材维护试讲题、结构化面试题与教资真题；资源含教案、板书模板、试讲范例与评分细则模板，发布任务时可参考其中的维度权重。"
      />

      <section class="panel main-panel">
        <el-tabs v-model="activeTab">
          <el-tab-pane label="题库" name="question">
            <div class="filter-bar">
              <el-select v-model="questionFilters.subject" placeholder="学科" clearable class="filter-select">
                <el-option
                  v-for="item in subjectDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
              <el-select v-model="questionFilters.stage" placeholder="学段" clearable class="filter-select">
                <el-option
                  v-for="item in stageDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
              <el-select v-model="questionFilters.type" placeholder="题目类型" clearable class="filter-select">
                <el-option
                  v-for="item in questionTypeDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
              <el-input
                v-model="questionFilters.keyword"
                placeholder="搜索题目内容"
                clearable
                class="filter-keyword"
                @keyup.enter="searchQuestions"
                @clear="searchQuestions"
              />
              <el-button type="primary" @click="searchQuestions">查询</el-button>
              <el-button v-if="canManage" type="primary" plain @click="openQuestionCreate">
                新建题目
              </el-button>
            </div>

            <div class="table-scroll">
              <el-table v-loading="questionLoading" :data="questions" row-key="id">
              <el-table-column label="学科" width="90">
                <template #default="{ row }">
                  {{ subjectLabels[row.subject] ?? row.subject }}
                </template>
              </el-table-column>
              <el-table-column label="学段" width="90">
                <template #default="{ row }">
                  {{ stageLabels[row.stage] ?? row.stage }}
                </template>
              </el-table-column>
              <el-table-column label="类型" width="120">
                <template #default="{ row }">
                  <el-tag size="small" effect="plain">
                    {{ questionTypeLabels[row.type] ?? row.type }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="题目内容" min-width="320" show-overflow-tooltip>
                <template #default="{ row }">{{ row.content }}</template>
              </el-table-column>
              <el-table-column label="操作" width="150" align="center">
                <template #default="{ row }">
                  <el-button link type="primary" @click="viewQuestion(row)">查看</el-button>
                  <template v-if="canManage">
                    <el-button link type="primary" @click="openQuestionEdit(row)">编辑</el-button>
                    <el-button link type="danger" @click="removeQuestion(row)">删除</el-button>
                  </template>
                </template>
              </el-table-column>
              <template #empty>
                <EmptyState
                  description="题库还没有题目"
                  hint="题目用于备课与组卷参考；新建后可在发布任务时参考题目要求。"
                  :action-label="canManage ? '新建题目' : undefined"
                  @action="openQuestionCreate"
                />
              </template>
              </el-table>
            </div>

            <el-pagination
              v-model:current-page="questionPage"
              v-model:page-size="questionPageSize"
              class="pagination"
              :total="questionTotal"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="loadQuestions"
              @size-change="searchQuestions"
            />
          </el-tab-pane>

          <el-tab-pane label="教学资源" name="resource">
            <div class="filter-bar">
              <el-select v-model="resourceFilters.type" placeholder="资源类型" clearable class="filter-select">
                <el-option
                  v-for="item in resourceTypeDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
              <el-select v-model="resourceFilters.subject" placeholder="学科" clearable class="filter-select">
                <el-option
                  v-for="item in subjectDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
              <el-input
                v-model="resourceFilters.keyword"
                placeholder="搜索资源标题 / 内容"
                clearable
                class="filter-keyword"
                @keyup.enter="searchResources"
                @clear="searchResources"
              />
              <el-button type="primary" @click="searchResources">查询</el-button>
              <el-button v-if="canManage" type="primary" plain @click="openResourceCreate">
                新建资源
              </el-button>
            </div>

            <div class="table-scroll table-scroll--wide">
              <el-table v-loading="resourceLoading" :data="resources" row-key="id">
              <el-table-column label="标题" min-width="220">
                <template #default="{ row }">
                  <strong>{{ row.title }}</strong>
                </template>
              </el-table-column>
              <el-table-column label="类型" width="120">
                <template #default="{ row }">
                  <el-tag size="small" effect="plain">
                    {{ resourceTypeLabels[row.type] ?? row.type }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="学科" width="100">
                <template #default="{ row }">
                  {{ subjectLabels[row.subject] ?? row.subject }}
                </template>
              </el-table-column>
              <el-table-column label="内容摘要" min-width="320" show-overflow-tooltip>
                <template #default="{ row }">{{ row.content || row.filePath || '—' }}</template>
              </el-table-column>
              <el-table-column label="更新时间" width="170">
                <template #default="{ row }">
                  <span class="mono">{{ row.updatedAt }}</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="230" align="center">
                <template #default="{ row }">
                  <el-button link type="primary" @click="viewResource(row)">查看</el-button>
                  <el-button
                    v-if="row.filePath"
                    link
                    type="primary"
                    @click="downloadResource(row)"
                  >
                    下载附件
                  </el-button>
                  <template v-if="canManage">
                    <el-button link type="primary" @click="openResourceEdit(row)">编辑</el-button>
                    <el-button link type="danger" @click="removeResource(row)">删除</el-button>
                  </template>
                </template>
              </el-table-column>
              <template #empty>
                <EmptyState
                  description="还没有教学资源"
                  hint="资源含教案模板、板书要点与评分细则，可供发布任务时参考。"
                  :action-label="canManage ? '新建资源' : undefined"
                  @action="openResourceCreate"
                />
              </template>
              </el-table>
            </div>

            <el-pagination
              v-model:current-page="resourcePage"
              v-model:page-size="resourcePageSize"
              class="pagination"
              :total="resourceTotal"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="loadResources"
              @size-change="searchResources"
            />
          </el-tab-pane>
        </el-tabs>
      </section>
    </main>

    <el-dialog
      v-model="questionDialogVisible"
      :title="questionEditingId ? '编辑题目' : '新建题目'"
      width="680px"
    >
      <el-form label-width="86px">
        <div class="form-grid">
          <el-form-item label="学科" required>
            <el-select v-model="questionForm.subject" class="full">
              <el-option
                v-for="item in subjectDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="学段" required>
            <el-select v-model="questionForm.stage" class="full">
              <el-option
                v-for="item in stageDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="题目类型" required>
            <el-select v-model="questionForm.type" class="full">
              <el-option
                v-for="item in questionTypeDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="题目内容" required>
          <el-input v-model="questionForm.content" type="textarea" :rows="5" maxlength="5000" />
        </el-form-item>
        <el-form-item label="答题要点">
          <el-input v-model="questionForm.answerHint" type="textarea" :rows="4" maxlength="5000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="questionDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="questionSaving" @click="saveQuestion">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="resourceDialogVisible"
      :title="resourceEditingId ? '编辑资源' : '新建资源'"
      width="720px"
    >
      <el-form label-width="86px">
        <div class="form-grid">
          <el-form-item label="资源类型" required>
            <el-select v-model="resourceForm.type" class="full">
              <el-option
                v-for="item in resourceTypeDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="学科" required>
            <el-select v-model="resourceForm.subject" class="full">
              <el-option
                v-for="item in subjectDict"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="标题" required>
          <el-input v-model="resourceForm.title" maxlength="100" />
        </el-form-item>
        <el-form-item label="内容">
          <el-input
            v-model="resourceForm.content"
            type="textarea"
            :rows="10"
            :placeholder="resourceForm.type === 'RUBRIC' ? rubricPlaceholder : '资源正文'"
          />
          <p v-if="resourceForm.type === 'RUBRIC'" class="form-hint">
            RUBRIC 必须是合法 JSON，包含非空 dimensions 数组（key 取 content / expression /
            posture / interaction / board / time，weight &gt; 0）。
          </p>
        </el-form-item>
        <el-form-item label="附件">
          <div class="attachment-box">
            <p v-if="resourceForm.filePath" class="attachment-current">
              当前附件：<span class="mono">{{ resourceForm.filePath }}</span>
              <el-button
                v-if="resourceEditingId"
                link
                type="primary"
                @click="
                  downloadResource({
                    id: resourceEditingId,
                    title: resourceForm.title || 'resource',
                    filePath: resourceForm.filePath,
                  })
                "
              >
                下载
              </el-button>
            </p>
            <label class="file-picker-inline">
              <input
                type="file"
                accept=".pdf,.doc,.docx,.ppt,.pptx,.xls,.xlsx,.txt,.md,.csv,.zip,.png,.jpg,.jpeg"
                @change="onResourceFilePick"
              />
              <span>{{ resourceFile?.name || '选择附件文件' }}</span>
            </label>
            <p class="form-hint">
              支持 pdf / word / ppt / excel / txt / md / csv / zip / 图片，≤50MB；保存资源时一并上传（编辑时上传会覆盖原附件）。
            </p>
            <el-input
              v-model="resourceForm.filePath"
              maxlength="255"
              placeholder="或手工填写附件路径（可选）"
            />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resourceDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="resourceSaving" @click="saveResource">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="viewVisible" :title="viewTitle" size="620px">
      <p class="view-meta">{{ viewMeta }}</p>
      <pre class="view-content">{{ viewContent }}</pre>
    </el-drawer>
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

.main-panel {
  padding: 8px 18px 18px;
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin: 4px 0 14px;
}

.filter-select {
  width: 140px;
}

.filter-keyword {
  width: 240px;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 18px;
}

.full {
  width: 100%;
}

.form-hint {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #8aa0b3;
}

.attachment-box {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.attachment-current {
  margin: 0;
  font-size: 12px;
  color: #4a647b;
  word-break: break-all;
}

.file-picker-inline {
  display: inline-flex;
  gap: 8px;
  align-items: center;
  align-self: flex-start;
  padding: 6px 12px;
  cursor: pointer;
  background: #f7fafc;
  border: 1px dashed #c8d8e6;
  border-radius: 8px;
}

.file-picker-inline input {
  display: none;
}

.file-picker-inline span {
  font-size: 12px;
  color: #35516b;
}

.view-meta {
  margin: 0 0 12px;
  font-size: 12px;
  color: #8aa0b3;
}

.view-content {
  padding: 16px;
  overflow: auto;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  line-height: 1.75;
  color: #35516b;
  white-space: pre-wrap;
  word-break: break-word;
  background: #f7fafc;
  border: 1px solid #e6eef5;
  border-radius: 10px;
}

/* md：资源面板留白收紧，表格获得更多横向空间 */
@media (max-width: 900px) {
  .main-panel {
    padding: 8px 12px 14px;
  }
}

/* sm：筛选逐行占满、弹窗表单单列、分页居中 */
@media (max-width: 640px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .main-panel {
    padding: 6px 10px 12px;
  }

  .filter-select,
  .filter-keyword {
    width: 100%;
  }

  .form-grid {
    grid-template-columns: 1fr;
  }

  .pagination {
    justify-content: center;
  }

  .view-content {
    padding: 12px;
  }
}
</style>
