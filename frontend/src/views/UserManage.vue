<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import {
  createUser,
  deleteUser,
  listUsers,
  resetUserPassword,
  restoreUser,
  updateUser,
  updateUserRoles,
  type AdminUser,
} from '../api/user'

const router = useRouter()
const auth = useAuthStore()

const roleLabels: Record<string, string> = {
  ADMIN: '管理员',
  TEACHER: '教师',
  STUDENT: '师范生',
}

const roleOptions = [
  { value: 'ADMIN', label: '管理员' },
  { value: 'TEACHER', label: '教师' },
  { value: 'STUDENT', label: '师范生' },
]

const allowed = ref(true)
const canManage = computed(() => auth.hasPermission('user:manage'))

const loading = ref(false)
const rows = ref<AdminUser[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const keyword = ref('')
/** 是否在列表中包含已逻辑删除的账号（后端 includeDeleted） */
const includeDeleted = ref(false)

const majorDict = ref<DictItem[]>([])
const gradeDict = ref<DictItem[]>([])
const majorLabels = computed(() => toLabelMap(majorDict.value))
const gradeLabels = computed(() => toLabelMap(gradeDict.value))

const dialogVisible = ref(false)
const saving = ref(false)
const editingRow = ref<AdminUser | null>(null)
const form = reactive({
  username: '',
  realName: '',
  password: '',
  major: '',
  grade: '',
  phone: '',
  email: '',
  roles: [] as string[],
})
const phonePlaceholder = computed(() =>
  editingRow.value ? editingRow.value.phoneMasked || '未绑定' : '如：13800000000',
)
const emailPlaceholder = computed(() =>
  editingRow.value ? editingRow.value.emailMasked || '未绑定' : '如：student@example.com',
)

const passwordVisible = ref(false)
const passwordSaving = ref(false)
const passwordTarget = ref<AdminUser | null>(null)
const passwordForm = reactive({ newPassword: '', confirmPassword: '' })

const rolesVisible = ref(false)
const rolesSaving = ref(false)
const rolesTarget = ref<AdminUser | null>(null)
const rolesDraft = ref<string[]>([])

let rowsSeq = 0

/** 与后端 PasswordPolicy 对齐：6-32 位且同时包含字母与数字 */
function isValidPassword(value: string): boolean {
  return /^(?=.*[A-Za-z])(?=.*\d).{6,32}$/.test(value)
}

async function loadDicts() {
  try {
    const [majors, grades] = await Promise.all([
      listDictItems('major'),
      listDictItems('grade'),
    ])
    majorDict.value = majors
    gradeDict.value = grades
  } catch {
    // 字典异常时退回显示原始编码，不影响用户列表
  }
}

async function loadRows() {
  const seq = ++rowsSeq
  loading.value = true
  try {
    const result = await listUsers({
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      includeDeleted: includeDeleted.value || undefined,
    })
    if (seq !== rowsSeq) return
    rows.value = result.records
    total.value = result.total
  } finally {
    if (seq === rowsSeq) {
      loading.value = false
    }
  }
}

function search() {
  pageNum.value = 1
  void loadRows()
}

function reset() {
  keyword.value = ''
  includeDeleted.value = false
  search()
}

/** 切换「包含已删除」后回到第一页重新查询 */
function toggleIncludeDeleted() {
  pageNum.value = 1
  void loadRows()
}

/** 已逻辑删除的账号：后端对其角色关系已清理，仅允许恢复 */
function isDeleted(row: AdminUser): boolean {
  return row.deleted === true
}

/** 当前登录用户：禁止对自己改角色与删除 */
function isSelf(row: AdminUser): boolean {
  return row.id === auth.user?.userId
}

function openCreate() {
  editingRow.value = null
  form.username = ''
  form.realName = ''
  form.password = ''
  form.major = ''
  form.grade = ''
  form.phone = ''
  form.email = ''
  form.roles = []
  dialogVisible.value = true
}

function openEdit(row: AdminUser) {
  editingRow.value = row
  form.username = row.username
  form.realName = row.realName
  form.password = ''
  form.major = row.major ?? ''
  form.grade = row.grade ?? ''
  form.phone = ''
  form.email = ''
  form.roles = [...row.roles]
  dialogVisible.value = true
}

async function saveUser() {
  const realName = form.realName.trim()
  if (!realName) {
    ElMessage.warning('请填写真实姓名')
    return
  }
  const username = form.username.trim()
  if (!editingRow.value) {
    if (!/^[A-Za-z0-9_]{4,50}$/.test(username)) {
      ElMessage.warning('登录名只能包含字母、数字、下划线，长度 4-50')
      return
    }
    if (!isValidPassword(form.password)) {
      ElMessage.warning('初始密码需为 6-32 位并同时包含字母和数字')
      return
    }
  }
  saving.value = true
  try {
    if (editingRow.value) {
      await updateUser(editingRow.value.id, {
        realName,
        major: form.major || null,
        grade: form.grade || null,
        phone: form.phone.trim() || null,
        email: form.email.trim() || null,
      })
      ElMessage.success('用户信息已更新')
    } else {
      await createUser({
        username,
        realName,
        password: form.password,
        major: form.major || null,
        grade: form.grade || null,
        phone: form.phone.trim() || null,
        email: form.email.trim() || null,
        roles: form.roles,
      })
      ElMessage.success('用户已创建')
    }
    dialogVisible.value = false
    await loadRows()
  } finally {
    saving.value = false
  }
}

function openPassword(row: AdminUser) {
  passwordTarget.value = row
  passwordForm.newPassword = ''
  passwordForm.confirmPassword = ''
  passwordVisible.value = true
}

async function savePassword() {
  if (!passwordTarget.value) return
  if (!isValidPassword(passwordForm.newPassword)) {
    ElMessage.warning('新密码需为 6-32 位并同时包含字母和数字')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  passwordSaving.value = true
  try {
    await resetUserPassword(passwordTarget.value.id, passwordForm.newPassword)
    ElMessage.success('密码已重置')
    passwordVisible.value = false
  } finally {
    passwordSaving.value = false
  }
}

function openRoles(row: AdminUser) {
  if (isSelf(row)) return
  rolesTarget.value = row
  rolesDraft.value = [...row.roles]
  rolesVisible.value = true
}

async function saveRoles() {
  if (!rolesTarget.value) return
  if (rolesDraft.value.length === 0) {
    ElMessage.warning('至少保留一个角色')
    return
  }
  rolesSaving.value = true
  try {
    await updateUserRoles(rolesTarget.value.id, rolesDraft.value)
    ElMessage.success('角色已更新，该用户下一次请求立即生效')
    rolesVisible.value = false
    await loadRows()
  } finally {
    rolesSaving.value = false
  }
}

async function removeUser(row: AdminUser) {
  if (isSelf(row)) return
  try {
    await ElMessageBox.confirm(
      `删除账号「${row.username}」后该用户将无法登录，其班级与试讲数据按后端规则处理。如需找回，可开启「包含已删除」后恢复（角色会重置为师范生）。`,
      '删除用户',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteUser(row.id)
  ElMessage.success('用户已删除')
  await loadRows()
}

/** 恢复已删除账号：后端按最小权限重置角色为 STUDENT */
async function restore(row: AdminUser) {
  try {
    await ElMessageBox.confirm(
      `恢复账号「${row.username}」后将重新允许登录，角色按最小权限重置为师范生；若原为教师或管理员，请恢复后重新分配角色。`,
      '恢复用户',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await restoreUser(row.id)
  ElMessage.success('用户已恢复')
  await loadRows()
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  if (!auth.hasPermission('user:manage')) {
    allowed.value = false
    return
  }
  await Promise.all([loadDicts(), loadRows()])
})
</script>

<template>
  <div class="admin-page">
    <AppHeader subtitle="管理员 · 账号与角色维护" :show-user-link="false" />

    <main v-if="allowed" class="admin-main">
      <PageHeader
        eyebrow="用户中心"
        title="用户管理"
        description="维护账号的基本信息、角色与密码。手机号与邮箱统一脱敏展示，角色变更后该用户下一次请求即按新权限执行。"
      >
        <template #actions>
          <el-button v-if="canManage" type="primary" @click="openCreate">新建用户</el-button>
        </template>
      </PageHeader>

      <section class="panel filter-panel">
        <el-input
          v-model="keyword"
          placeholder="搜索学号 / 工号或姓名"
          clearable
          class="filter-keyword"
          @keyup.enter="search"
          @clear="search"
        />
        <el-switch
          v-model="includeDeleted"
          active-text="包含已删除"
          class="filter-switch"
          @change="toggleIncludeDeleted"
        />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </section>

      <section class="panel table-panel">
        <div class="table-scroll table-scroll--wide">
          <el-table v-loading="loading" :data="rows" row-key="id" size="default">
            <el-table-column label="账号" min-width="200">
              <template #default="{ row }">
                <div class="user-cell">
                  <span class="avatar">{{ row.realName?.charAt(0) || row.username.charAt(0) }}</span>
                  <div class="user-cell-text">
                    <strong>{{ row.realName }}</strong>
                    <span>{{ row.username }}</span>
                  </div>
                  <el-tag v-if="isDeleted(row)" size="small" type="info" effect="plain">
                    已删除
                  </el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="专业" width="130">
              <template #default="{ row }">
                {{ majorLabels[row.major ?? ''] ?? row.major ?? '—' }}
              </template>
            </el-table-column>
            <el-table-column label="年级" width="100">
              <template #default="{ row }">
                {{ gradeLabels[row.grade ?? ''] ?? row.grade ?? '—' }}
              </template>
            </el-table-column>
            <el-table-column label="手机号" width="140">
              <template #default="{ row }">{{ row.phoneMasked || '—' }}</template>
            </el-table-column>
            <el-table-column label="邮箱" min-width="170">
              <template #default="{ row }">{{ row.emailMasked || '—' }}</template>
            </el-table-column>
            <el-table-column label="角色" min-width="170">
              <template #default="{ row }">
                <div class="role-cell">
                  <el-tag v-for="role in row.roles" :key="role" size="small" effect="plain">
                    {{ roleLabels[role] ?? role }}
                  </el-tag>
                  <span v-if="!row.roles.length" class="muted">无角色</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="创建时间" width="170">
              <template #default="{ row }">
                <span class="mono">{{ row.createdAt }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="260" align="center">
              <template #default="{ row }">
                <!-- 已删除账号：角色关系已被清理，只提供「恢复」 -->
                <el-button v-if="isDeleted(row)" link type="primary" @click="restore(row)">
                  恢复
                </el-button>
                <template v-else>
                  <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
                  <el-button link type="primary" @click="openPassword(row)">重置密码</el-button>
                  <el-tooltip
                    :disabled="!isSelf(row)"
                    content="不能修改自己的角色"
                    placement="top"
                  >
                    <span class="tip-wrap">
                      <el-button
                        link
                        type="primary"
                        :disabled="isSelf(row)"
                        @click="openRoles(row)"
                      >
                        分配角色
                      </el-button>
                    </span>
                  </el-tooltip>
                  <el-tooltip :disabled="!isSelf(row)" content="不能删除自己" placement="top">
                    <span class="tip-wrap">
                      <el-button link type="danger" :disabled="isSelf(row)" @click="removeUser(row)">
                        删除
                      </el-button>
                    </span>
                  </el-tooltip>
                </template>
              </template>
            </el-table-column>
            <template #empty>
              <EmptyState
                description="没有匹配的用户"
                :hint="
                  canManage ? '可以调整搜索条件，或直接新建账号。' : '请联系管理员创建账号。'
                "
                :action-label="canManage ? '新建用户' : undefined"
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

    <main v-else class="admin-main">
      <el-result
        icon="warning"
        title="无权限访问"
        sub-title="仅拥有 user:manage 权限的管理员可以进入用户管理页面。"
      >
        <template #extra>
          <el-button type="primary" @click="router.replace('/')">返回工作台</el-button>
        </template>
      </el-result>
    </main>

    <el-dialog
      v-model="dialogVisible"
      :title="editingRow ? '编辑用户' : '新建用户'"
      width="520px"
    >
      <el-form label-width="96px">
        <el-form-item label="登录账号" required>
          <el-input
            v-model="form.username"
            :disabled="Boolean(editingRow)"
            maxlength="50"
            placeholder="学号 / 工号，字母数字下划线 4-50 位"
          />
        </el-form-item>
        <el-form-item label="真实姓名" required>
          <el-input v-model="form.realName" maxlength="50" placeholder="如：张三" />
        </el-form-item>
        <el-form-item v-if="!editingRow" label="初始密码" required>
          <el-input
            v-model="form.password"
            type="password"
            show-password
            maxlength="50"
            placeholder="6-32 位，同时包含字母和数字"
          />
        </el-form-item>
        <el-form-item label="专业">
          <el-select v-model="form.major" clearable placeholder="选择专业" class="full">
            <el-option
              v-for="item in majorDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="年级">
          <el-select v-model="form.grade" clearable placeholder="选择入学年份" class="full">
            <el-option
              v-for="item in gradeDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="form.phone" maxlength="20" :placeholder="phonePlaceholder" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="form.email" maxlength="100" :placeholder="emailPlaceholder" />
        </el-form-item>
        <el-form-item v-if="!editingRow" label="角色">
          <el-checkbox-group v-model="form.roles">
            <el-checkbox v-for="role in roleOptions" :key="role.value" :value="role.value">
              {{ role.label }}
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>
      </el-form>
      <p v-if="editingRow" class="dialog-hint">
        手机号与邮箱仅回显脱敏结果，留空提交表示解绑；角色请使用列表中的「分配角色」。
      </p>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveUser">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="passwordVisible"
      :title="`重置密码 · ${passwordTarget?.realName ?? ''}`"
      width="440px"
    >
      <el-form label-width="96px">
        <el-form-item label="新密码" required>
          <el-input
            v-model="passwordForm.newPassword"
            type="password"
            show-password
            maxlength="50"
            placeholder="6-32 位，同时包含字母和数字"
          />
        </el-form-item>
        <el-form-item label="确认密码" required>
          <el-input
            v-model="passwordForm.confirmPassword"
            type="password"
            show-password
            maxlength="50"
            placeholder="再次输入新密码"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">重置后该用户的旧密码立即失效，请通过安全渠道告知本人。</p>
      <template #footer>
        <el-button @click="passwordVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSaving" @click="savePassword">
          确认重置
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="rolesVisible"
      :title="`分配角色 · ${rolesTarget?.realName ?? ''}`"
      width="440px"
    >
      <el-checkbox-group v-model="rolesDraft" class="role-group">
        <el-checkbox v-for="role in roleOptions" :key="role.value" :value="role.value">
          {{ role.label }}
        </el-checkbox>
      </el-checkbox-group>
      <p class="dialog-hint">角色决定权限基线，保存后该用户下一次请求立即生效。</p>
      <template #footer>
        <el-button @click="rolesVisible = false">取消</el-button>
        <el-button type="primary" :loading="rolesSaving" @click="saveRoles">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-page {
  min-height: 100vh;
  background:
    radial-gradient(circle at 8% 0%, rgba(47, 165, 165, 0.12), transparent 34%),
    #f4f7fa;
}

.admin-main {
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
  width: 280px;
}

.table-panel {
  padding: 8px 14px 16px;
}

.user-cell {
  display: flex;
  gap: 9px;
  align-items: center;
}

.avatar {
  display: grid;
  flex: none;
  width: 30px;
  height: 30px;
  font-size: 13px;
  font-weight: 600;
  color: #14506f;
  background: linear-gradient(135deg, #d7f2ef, #b9e3e0);
  border-radius: 9px;
  place-items: center;
}

.user-cell-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.user-cell-text strong {
  font-size: 13px;
  color: #33475b;
}

.user-cell-text span {
  font-size: 11px;
  color: #9aa7b4;
}

.role-cell {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}

.muted {
  font-size: 12px;
  color: #b3bfca;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.tip-wrap {
  display: inline-flex;
  margin-left: 12px;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}

.full {
  width: 100%;
}

.dialog-hint {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8aa0b3;
}

.role-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

/* md：表格面板留白收紧，给滚动容器更多宽度 */
@media (max-width: 900px) {
  .table-panel {
    padding: 8px 10px 14px;
  }
}

/* sm：筛选整行换行，分页居中 */
@media (max-width: 640px) {
  .admin-main {
    padding: 20px 0 36px;
  }

  .filter-panel {
    padding: 14px;
  }

  .filter-keyword {
    width: 100%;
  }

  .table-panel {
    padding: 6px 8px 12px;
  }

  .pagination {
    justify-content: center;
  }
}
</style>
