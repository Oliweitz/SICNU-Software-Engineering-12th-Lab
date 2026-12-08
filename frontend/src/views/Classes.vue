<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import {
  addClazzMembers,
  createClazz,
  deleteClazz,
  listClazzMembers,
  listClazzes,
  removeClazzMember,
  searchStudents,
  updateClazz,
  type Clazz,
  type ClazzMember,
  type StudentOption,
} from '../api/clazz'

const auth = useAuthStore()
const canManage = computed(() => auth.hasPermission('clazz:manage'))

const loading = ref(false)
const rows = ref<Clazz[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const keyword = ref('')
const course = ref('')

const subjectDict = ref<DictItem[]>([])
const majorDict = ref<DictItem[]>([])
const gradeDict = ref<DictItem[]>([])
const subjectLabels = computed(() => toLabelMap(subjectDict.value))
const majorLabels = computed(() => toLabelMap(majorDict.value))
const gradeLabels = computed(() => toLabelMap(gradeDict.value))

const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref<number | null>(null)
const form = reactive({ name: '', course: '' })

const drawerVisible = ref(false)
const currentClazz = ref<Clazz | null>(null)
const members = ref<ClazzMember[]>([])
const memberTotal = ref(0)
const memberPage = ref(1)
const memberPageSize = ref(8)
const memberKeyword = ref('')
const memberLoading = ref(false)

const addDialogVisible = ref(false)
const candidateLoading = ref(false)
const candidates = ref<StudentOption[]>([])
const selectedStudentIds = ref<number[]>([])

async function loadDicts() {
  try {
    const [subjects, majors, grades] = await Promise.all([
      listDictItems('subject'),
      listDictItems('major'),
      listDictItems('grade'),
    ])
    subjectDict.value = subjects
    majorDict.value = majors
    gradeDict.value = grades
  } catch {
    // 字典异常时退回显示编码
  }
}

async function loadRows() {
  loading.value = true
  try {
    const result = await listClazzes({
      keyword: keyword.value.trim() || undefined,
      course: course.value || undefined,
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

function openCreate() {
  editingId.value = null
  form.name = ''
  form.course = ''
  dialogVisible.value = true
}

function openEdit(row: Clazz) {
  editingId.value = row.id
  form.name = row.name
  form.course = row.course
  dialogVisible.value = true
}

async function saveClazz() {
  if (!form.name.trim() || !form.course) {
    ElMessage.warning('请填写班级名称并选择课程')
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await updateClazz(editingId.value, { name: form.name.trim(), course: form.course })
      ElMessage.success('班级已更新')
    } else {
      await createClazz({ name: form.name.trim(), course: form.course })
      ElMessage.success('班级已创建')
    }
    dialogVisible.value = false
    await loadRows()
  } finally {
    saving.value = false
  }
}

async function removeClazz(row: Clazz) {
  try {
    await ElMessageBox.confirm(
      `删除班级「${row.name}」后将解除全部成员关系，且不可恢复。`,
      '删除班级',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteClazz(row.id)
  ElMessage.success('班级已删除')
  await loadRows()
}

async function openMembers(row: Clazz) {
  currentClazz.value = row
  memberPage.value = 1
  memberKeyword.value = ''
  drawerVisible.value = true
  await loadMembers()
}

async function loadMembers() {
  if (!currentClazz.value) return
  memberLoading.value = true
  try {
    const result = await listClazzMembers(currentClazz.value.id, {
      keyword: memberKeyword.value.trim() || undefined,
      pageNum: memberPage.value,
      pageSize: memberPageSize.value,
    })
    members.value = result.records
    memberTotal.value = result.total
  } finally {
    memberLoading.value = false
  }
}

function searchMembers() {
  memberPage.value = 1
  void loadMembers()
}

async function openAddStudents() {
  selectedStudentIds.value = []
  candidates.value = []
  addDialogVisible.value = true
  await searchCandidates('')
}

async function searchCandidates(query: string) {
  candidateLoading.value = true
  try {
    candidates.value = await searchStudents(query.trim() || undefined)
  } finally {
    candidateLoading.value = false
  }
}

async function addStudents() {
  if (!currentClazz.value || selectedStudentIds.value.length === 0) {
    ElMessage.warning('请选择要加入班级的学生')
    return
  }
  await addClazzMembers(currentClazz.value.id, selectedStudentIds.value)
  ElMessage.success(`已添加 ${selectedStudentIds.value.length} 名学生`)
  addDialogVisible.value = false
  await Promise.all([loadMembers(), loadRows()])
}

async function removeMember(row: ClazzMember) {
  if (!currentClazz.value) return
  try {
    await ElMessageBox.confirm(
      `将「${row.realName}」移出班级「${currentClazz.value.name}」？`,
      '移出成员',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await removeClazzMember(currentClazz.value.id, row.studentId)
  ElMessage.success('已移出班级')
  await Promise.all([loadMembers(), loadRows()])
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadDicts()
  await loadRows()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="班级 · 课程 · 成员管理" />

    <main class="page-main">
      <PageHeader
        eyebrow="教学组织"
        title="班级管理"
        description="教师创建班级并维护学生名单；师范生可查看自己已加入的班级。课程取自数据字典，任务发布时只能选择班级课程对应的学科。"
      >
        <template #actions>
          <el-button v-if="canManage" type="primary" @click="openCreate">新建班级</el-button>
        </template>
      </PageHeader>

      <section class="panel filter-panel">
        <el-input
          v-model="keyword"
          placeholder="搜索班级名称"
          clearable
          class="filter-keyword"
          @keyup.enter="search"
          @clear="search"
        />
        <el-select v-model="course" placeholder="课程" clearable class="filter-select">
          <el-option
            v-for="item in subjectDict"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button
          @click="
            keyword = '';
            course = '';
            search()
          "
        >
          重置
        </el-button>
      </section>

      <section class="panel table-panel">
        <div class="table-scroll table-scroll--wide">
          <el-table v-loading="loading" :data="rows" row-key="id" size="default">
          <el-table-column label="班级名称" min-width="180">
            <template #default="{ row }">
              <strong>{{ row.name }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="课程" width="110">
            <template #default="{ row }">
              <el-tag size="small" effect="plain">{{ subjectLabels[row.course] ?? row.course }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="带班教师" width="140">
            <template #default="{ row }">{{ row.teacherName || '—' }}</template>
          </el-table-column>
          <el-table-column label="学生人数" width="100" align="center">
            <template #default="{ row }">
              <strong class="count">{{ row.studentCount }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.createdAt }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="250" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="openMembers(row)">成员</el-button>
              <el-button v-if="canManage" link type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button v-if="canManage" link type="danger" @click="removeClazz(row)">删除</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="还没有班级"
              :hint="
                canManage
                  ? '创建班级后即可发布试讲任务。'
                  : '请联系教师将你加入班级。'
              "
              :action-label="canManage ? '新建班级' : undefined"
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
      :title="editingId ? '编辑班级' : '新建班级'"
      width="460px"
    >
      <el-form label-width="86px">
        <el-form-item label="班级名称" required>
          <el-input v-model="form.name" maxlength="50" placeholder="如：2024 级数学 1 班" />
        </el-form-item>
        <el-form-item label="课程" required>
          <el-select v-model="form.course" placeholder="选择课程" class="full">
            <el-option
              v-for="item in subjectDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveClazz">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="drawerVisible" size="640px" :title="`班级成员 · ${currentClazz?.name ?? ''}`">
      <div class="drawer-toolbar">
        <el-input
          v-model="memberKeyword"
          placeholder="搜索学号 / 姓名"
          clearable
          class="member-search"
          @keyup.enter="searchMembers"
          @clear="searchMembers"
        />
        <el-button @click="searchMembers">搜索</el-button>
        <el-button v-if="canManage" type="primary" @click="openAddStudents">添加学生</el-button>
      </div>

      <div class="table-scroll">
        <el-table v-loading="memberLoading" :data="members" row-key="studentId" size="small">
          <el-table-column label="学号" prop="username" width="120" />
          <el-table-column label="姓名" prop="realName" width="100" />
          <el-table-column label="专业" min-width="120">
            <template #default="{ row }">
              {{ majorLabels[row.major ?? ''] ?? row.major ?? '—' }}
            </template>
          </el-table-column>
          <el-table-column label="年级" width="90">
            <template #default="{ row }">
              {{ gradeLabels[row.grade ?? ''] ?? row.grade ?? '—' }}
            </template>
          </el-table-column>
          <el-table-column label="入班时间" width="160">
            <template #default="{ row }">
              <span class="mono">{{ row.joinedAt }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="canManage" label="操作" width="80" align="center">
            <template #default="{ row }">
              <el-button link type="danger" @click="removeMember(row)">移出</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <EmptyState
              description="班级暂无成员"
              :hint="canManage ? '点击右上角「添加学生」按学号搜索并加入班级。' : ''"
            />
          </template>
        </el-table>
      </div>

      <el-pagination
        v-model:current-page="memberPage"
        class="pagination"
        :page-size="memberPageSize"
        :total="memberTotal"
        layout="total, prev, pager, next"
        background
        small
        @current-change="loadMembers"
      />
    </el-drawer>

    <el-dialog v-model="addDialogVisible" title="添加学生" width="520px">
      <el-select
        v-model="selectedStudentIds"
        multiple
        filterable
        remote
        reserve-keyword
        :remote-method="searchCandidates"
        :loading="candidateLoading"
        placeholder="输入学号 / 姓名搜索学生"
        class="full"
      >
        <el-option
          v-for="item in candidates"
          :key="item.id"
          :label="`${item.realName}（${item.username}）`"
          :value="item.id"
        />
      </el-select>
      <p class="dialog-hint">仅可添加拥有「师范生」角色的账号；已入班学生会被自动跳过。</p>
      <template #footer>
        <el-button @click="addDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="addStudents">加入班级</el-button>
      </template>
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

.count {
  color: #14506f;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

.full {
  width: 100%;
}

.drawer-toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
}

.member-search {
  flex: 1;
}

.dialog-hint {
  margin: 12px 0 0;
  font-size: 12px;
  color: #8aa0b3;
}

/* md：表格面板留白收紧，给滚动容器更多宽度 */
@media (max-width: 900px) {
  .table-panel {
    padding: 8px 10px 14px;
  }
}

/* sm：筛选与抽屉工具条改为整行换行，按钮不溢出 */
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

  .drawer-toolbar {
    flex-wrap: wrap;
  }

  .member-search {
    flex: 1 1 100%;
  }

  .pagination {
    justify-content: center;
  }
}
</style>
