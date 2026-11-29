<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import {
  getUserPermissions,
  listUserAuthorities,
  updateUserPermissions,
  type PermissionEffect,
  type UserPermissionDetail,
  type UserPermissionItem,
  type UserPermissionSummary,
} from '../api/rbac'

interface EditablePermission extends UserPermissionItem {
  /** 服务端原始覆盖效果，用于计算未保存的改动 */
  originalEffect: PermissionEffect | null
}

interface PermissionGroup {
  module: string
  label: string
  items: EditablePermission[]
  effectiveCount: number
  dirty: boolean
}

const router = useRouter()
const auth = useAuthStore()

const roleLabels: Record<string, string> = {
  ADMIN: '管理员',
  TEACHER: '教师',
  STUDENT: '师范生',
}

const moduleLabels: Record<string, string> = {
  user: '用户与权限',
  clazz: '班级',
  task: '试讲任务',
  trial: '试讲',
  report: '评测报告',
  review: '批阅点评',
  resource: '题库与资源',
  dict: '数据字典',
  stats: '统计',
  cert: '达标证书',
  log: '日志中心',
  system: '系统',
}

const allowed = ref(true)
const keyword = ref('')
const pageNum = ref(1)
const pageSize = ref(8)
const total = ref(0)
const users = ref<UserPermissionSummary[]>([])
const usersLoading = ref(false)
const selectedId = ref<number | null>(null)
const detail = ref<UserPermissionDetail | null>(null)
const detailLoading = ref(false)
const saving = ref(false)
const draft = ref<EditablePermission[]>([])

const isSelf = computed(() => detail.value?.userId === auth.user?.userId)
const dirtyCount = computed(
  () => draft.value.filter((item) => item.effect !== item.originalEffect).length,
)
const isDirty = computed(() => dirtyCount.value > 0)
const livePermissionCount = computed(() => draft.value.filter((item) => item.effective).length)
const liveGrantCount = computed(
  () => draft.value.filter((item) => item.effect === 'GRANT').length,
)
const liveDenyCount = computed(
  () => draft.value.filter((item) => item.effect === 'DENY').length,
)

const groupedPermissions = computed<PermissionGroup[]>(() => {
  const groups = new Map<string, EditablePermission[]>()
  for (const item of draft.value) {
    const list = groups.get(item.module)
    if (list) {
      list.push(item)
    } else {
      groups.set(item.module, [item])
    }
  }
  return Array.from(groups, ([module, items]) => ({
    module,
    label: moduleLabels[module] ?? module,
    items,
    effectiveCount: items.filter((item) => item.effective).length,
    dirty: items.some((item) => item.effect !== item.originalEffect),
  }))
})

async function loadUsers() {
  usersLoading.value = true
  try {
    const result = await listUserAuthorities({
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    users.value = result.records
    total.value = result.total
  } finally {
    usersLoading.value = false
  }
}

function search() {
  pageNum.value = 1
  void loadUsers()
}

async function loadDetail(userId: number) {
  detailLoading.value = true
  try {
    const data = await getUserPermissions(userId)
    detail.value = data
    draft.value = data.permissions.map((item) => ({
      ...item,
      originalEffect: item.effect,
    }))
  } finally {
    detailLoading.value = false
  }
}

async function selectUser(row: UserPermissionSummary) {
  if (row.userId === selectedId.value) {
    return
  }
  if (isDirty.value) {
    try {
      await ElMessageBox.confirm(
        '当前用户有未保存的权限调整，切换用户后这些修改将丢失。',
        '未保存的修改',
        {
          type: 'warning',
          confirmButtonText: '丢弃并切换',
          cancelButtonText: '继续编辑',
        },
      )
    } catch {
      return
    }
  }
  selectedId.value = row.userId
  await loadDetail(row.userId)
}

function onToggle(item: EditablePermission) {
  if (item.effective) {
    item.effect = item.roleGranted ? null : 'GRANT'
  } else {
    item.effect = item.roleGranted ? 'DENY' : null
  }
}

function resetItem(item: EditablePermission) {
  item.effect = null
  item.effective = item.roleGranted
}

function resetModule(group: PermissionGroup) {
  group.items.forEach(resetItem)
}

function discardChanges() {
  draft.value.forEach((item) => {
    item.effect = item.originalEffect
    item.effective = item.roleGranted
      ? item.originalEffect !== 'DENY'
      : item.originalEffect === 'GRANT'
  })
  ElMessage.info('已放弃未保存的调整')
}

async function save() {
  if (!detail.value || isSelf.value) {
    return
  }
  saving.value = true
  try {
    const overrides = draft.value.flatMap((item) =>
      item.effect ? [{ permissionId: item.id, effect: item.effect }] : [],
    )
    await updateUserPermissions(detail.value.userId, overrides)
    ElMessage.success('权限调整已保存，下一次请求立即生效')
    await Promise.all([loadDetail(detail.value.userId), loadUsers()])
  } finally {
    saving.value = false
  }
}

function rowClassName({ row }: { row: UserPermissionSummary }) {
  return row.userId === selectedId.value ? 'selected-user-row' : ''
}

function logout() {
  auth.logout()
  router.replace('/login')
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  if (!auth.hasPermission('permission:manage')) {
    allowed.value = false
    return
  }
  await loadUsers()
  if (users.value.length > 0) {
    selectedId.value = users.value[0].userId
    await loadDetail(users.value[0].userId)
  }
})
</script>

<template>
  <div class="admin-page">
    <header class="app-header">
      <div class="brand-mini">
        <div class="logo">AI</div>
        <div class="brand-copy">
          <strong>师范专业 AI 试讲台</strong>
          <span>管理员 · 用户权限管理</span>
        </div>
      </div>

      <div class="user-menu">
        <el-button text type="primary" @click="router.push('/')">返回工作台</el-button>
        <el-tag v-for="role in auth.roles" :key="role" effect="plain" round>
          {{ roleLabels[role] ?? role }}
        </el-tag>
        <span class="user-name">{{ auth.user?.realName }}</span>
        <el-button text @click="logout">退出登录</el-button>
      </div>
    </header>

    <main v-if="allowed" class="admin-main">
      <section class="page-head">
        <div>
          <p class="eyebrow">权限管理</p>
          <h1>按用户调整权限</h1>
          <p class="page-desc">
            在角色基线之上，为某个具体用户额外授予（GRANT）或单独收回（DENY）权限点。
            保存后由后端每次请求实时回查，下一次请求立即生效。
          </p>
        </div>
        <div class="formula">
          <span>有效权限</span>
          <strong>（角色权限 ∪ 额外授予）− 单独收回</strong>
        </div>
      </section>

      <div class="admin-grid">
        <aside class="panel user-panel">
          <div class="panel-head">
            <h2>用户列表</h2>
            <span>共 {{ total }} 人</span>
          </div>

          <el-input
            v-model="keyword"
            placeholder="搜索学号 / 工号或姓名"
            clearable
            @keyup.enter="search"
            @clear="search"
          >
            <template #append>
              <el-button :loading="usersLoading" @click="search">搜索</el-button>
            </template>
          </el-input>

          <el-table
            v-loading="usersLoading"
            :data="users"
            row-key="userId"
            :row-class-name="rowClassName"
            size="small"
            class="user-table"
            @row-click="selectUser"
          >
            <el-table-column label="账号" min-width="150">
              <template #default="{ row }">
                <div class="user-cell">
                  <span class="avatar">{{ row.realName?.charAt(0) || row.username?.charAt(0) }}</span>
                  <div class="user-cell-text">
                    <strong>{{ row.realName }}</strong>
                    <span>{{ row.username }}</span>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="角色" min-width="100">
              <template #default="{ row }">
                <div class="role-cell">
                  <el-tag
                    v-for="role in row.roles"
                    :key="role"
                    size="small"
                    effect="plain"
                  >
                    {{ roleLabels[role] ?? role }}
                  </el-tag>
                  <span v-if="!row.roles.length" class="muted">无角色</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="权限" width="84" align="center">
              <template #default="{ row }">
                <div
                  class="perm-count"
                  :title="`角色基线 ${row.rolePermissionCount}，额外授予 ${row.grantCount}，单独收回 ${row.denyCount}`"
                >
                  <strong>{{ row.permissionCount }}</strong>
                  <small v-if="row.grantCount || row.denyCount">
                    +{{ row.grantCount }}/-{{ row.denyCount }}
                  </small>
                </div>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="没有匹配的用户" :image-size="60" />
            </template>
          </el-table>

          <el-pagination
            v-model:current-page="pageNum"
            class="pagination"
            :page-size="pageSize"
            :total="total"
            layout="prev, pager, next"
            small
            background
            @current-change="loadUsers"
          />
        </aside>

        <section v-loading="detailLoading" class="panel detail-panel">
          <template v-if="detail">
            <div class="detail-head">
              <div class="detail-person">
                <span class="avatar large">{{ detail.realName.charAt(0) }}</span>
                <div>
                  <h2>
                    {{ detail.realName }}
                    <small>@{{ detail.username }}</small>
                  </h2>
                  <div class="role-cell">
                    <el-tag
                      v-for="role in detail.roles"
                      :key="role"
                      size="small"
                      effect="plain"
                    >
                      {{ roleLabels[role] ?? role }}
                    </el-tag>
                    <span v-if="!detail.roles.length" class="muted">未分配角色</span>
                  </div>
                </div>
              </div>

              <div class="stat-row">
                <div class="stat">
                  <span>角色基线</span>
                  <strong>{{ detail.rolePermissionCount }}</strong>
                </div>
                <div class="stat">
                  <span>有效权限</span>
                  <strong>{{ livePermissionCount }}</strong>
                </div>
                <div class="stat accent">
                  <span>额外授予</span>
                  <strong>+{{ liveGrantCount }}</strong>
                </div>
                <div class="stat danger">
                  <span>单独收回</span>
                  <strong>-{{ liveDenyCount }}</strong>
                </div>
              </div>
            </div>

            <el-alert
              v-if="isSelf"
              class="self-alert"
              type="warning"
              :closable="false"
              show-icon
              title="不能调整自己的权限"
              description="为避免误操作导致自己失去权限管理能力，请让另一位管理员调整你的权限。"
            />

            <div class="legend">
              <span><i class="dot baseline"></i>角色基线已授予</span>
              <span><i class="dot grant"></i>额外授予</span>
              <span><i class="dot deny"></i>单独收回</span>
              <span class="legend-hint">开关表示该用户最终是否拥有该权限</span>
            </div>

            <div v-if="groupedPermissions.length" class="module-list">
              <section
                v-for="group in groupedPermissions"
                :key="group.module"
                class="module-block"
              >
                <header class="module-head">
                  <div class="module-title">
                    <h3>{{ group.label }}</h3>
                    <span>{{ group.items.length }} 个权限点 · 生效 {{ group.effectiveCount }}</span>
                  </div>
                  <el-button
                    link
                    type="primary"
                    size="small"
                    :disabled="isSelf || !group.dirty"
                    @click="resetModule(group)"
                  >
                    恢复本模块继承
                  </el-button>
                </header>

                <div class="perm-list">
                  <div
                    v-for="item in group.items"
                    :key="item.id"
                    class="perm-row"
                    :class="{ overridden: item.effect, denied: !item.effective }"
                  >
                    <div class="perm-info">
                      <strong>{{ item.permName }}</strong>
                      <code>{{ item.permCode }}</code>
                    </div>

                    <div class="perm-tags">
                      <el-tag
                        size="small"
                        effect="plain"
                        :type="item.roleGranted ? 'primary' : 'info'"
                      >
                        角色基线：{{ item.roleGranted ? '有' : '无' }}
                      </el-tag>
                      <el-tag v-if="item.effect === 'GRANT'" size="small" type="success">
                        额外授予
                      </el-tag>
                      <el-tag v-else-if="item.effect === 'DENY'" size="small" type="danger">
                        单独收回
                      </el-tag>
                      <span v-else class="inherit-note">继承角色</span>
                    </div>

                    <div class="perm-actions">
                      <el-switch
                        v-model="item.effective"
                        :disabled="isSelf || saving"
                        inline-prompt
                        active-text="允许"
                        inactive-text="禁止"
                        @change="onToggle(item)"
                      />
                      <el-button
                        v-if="item.effect"
                        link
                        size="small"
                        :disabled="isSelf || saving"
                        @click="resetItem(item)"
                      >
                        恢复继承
                      </el-button>
                      <span v-else class="reset-placeholder">—</span>
                    </div>
                  </div>
                </div>
              </section>
            </div>
            <el-empty v-else description="暂无可配置的权限点" />

            <footer class="save-bar">
              <div class="save-summary">
                <strong>{{ dirtyCount }}</strong> 项调整待保存
                <span v-if="isDirty">，保存后下一次请求立即生效</span>
                <span v-else>，所有权限均与角色基线一致</span>
              </div>
              <div class="save-actions">
                <el-button :disabled="!isDirty || saving" @click="discardChanges">
                  放弃修改
                </el-button>
                <el-button
                  type="primary"
                  :loading="saving"
                  :disabled="isSelf || !isDirty"
                  @click="save"
                >
                  保存调整
                </el-button>
              </div>
            </footer>
          </template>

          <div v-else class="detail-empty">
            <el-empty description="从左侧选择一名用户，查看并调整其权限" />
          </div>
        </section>
      </div>
    </main>

    <main v-else class="admin-main">
      <el-result
        icon="warning"
        title="无权限访问"
        sub-title="仅拥有 permission:manage 权限的管理员可以进入用户权限管理页面。"
      >
        <template #extra>
          <el-button type="primary" @click="router.replace('/')">返回工作台</el-button>
        </template>
      </el-result>
    </main>
  </div>
</template>

<style scoped>
.admin-page {
  min-height: 100vh;
  background:
    radial-gradient(circle at 8% 0%, rgba(47, 165, 165, 0.12), transparent 34%),
    #f4f7fa;
}

.app-header {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 68px;
  padding: 0 42px;
  background: rgba(255, 255, 255, 0.92);
  border-bottom: 1px solid #e8eef4;
  backdrop-filter: blur(10px);
}

.brand-mini {
  display: flex;
  gap: 12px;
  align-items: center;
}

.brand-mini .logo {
  display: grid;
  width: 38px;
  height: 38px;
  font-size: 14px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, #14506f, #2fa5a5);
  border-radius: 10px;
  place-items: center;
}

.brand-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.brand-copy strong {
  font-size: 15px;
  color: #17324d;
}

.brand-copy span {
  font-size: 11px;
  color: #9aa7b4;
  letter-spacing: 0.5px;
}

.user-menu {
  display: flex;
  gap: 10px;
  align-items: center;
}

.user-name {
  margin-left: 6px;
  font-size: 14px;
  font-weight: 600;
  color: #33475b;
}

.admin-main {
  width: 100%;
  max-width: 1280px;
  padding: 28px 24px 48px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  gap: 28px;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 20px;
}

.eyebrow {
  margin: 0 0 8px;
  font-size: 12px;
  letter-spacing: 3px;
  color: #7c9bb0;
}

.page-head h1 {
  margin: 0;
  font-size: 27px;
  font-weight: 600;
  color: #17324d;
}

.page-desc {
  max-width: 720px;
  margin: 10px 0 0;
  font-size: 13px;
  line-height: 1.8;
  color: #8a99a8;
}

.formula {
  flex: none;
  padding: 14px 20px;
  text-align: right;
  background: linear-gradient(140deg, #0d2b43, #14506f 62%, #1b6b93);
  border-radius: 14px;
  box-shadow: 0 12px 28px rgba(20, 55, 80, 0.16);
}

.formula span {
  display: block;
  font-size: 11px;
  letter-spacing: 1px;
  color: rgba(234, 246, 255, 0.55);
}

.formula strong {
  display: block;
  margin-top: 5px;
  font-size: 13px;
  font-weight: 500;
  color: #cdeff0;
}

.admin-grid {
  display: grid;
  grid-template-columns: 370px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

.panel {
  background: #fff;
  border: 1px solid #e8eef4;
  border-radius: 16px;
  box-shadow: 0 8px 24px rgba(20, 55, 80, 0.04);
}

.user-panel {
  position: sticky;
  top: 88px;
  padding: 20px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #17324d;
}

.panel-head span {
  font-size: 12px;
  color: #a1adba;
}

.user-table {
  margin-top: 14px;
}

.user-table :deep(.el-table__row) {
  cursor: pointer;
}

.user-table :deep(.selected-user-row) {
  background: #edf7fb;
}

.user-table :deep(.selected-user-row td.el-table__cell) {
  background: #edf7fb;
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

.avatar.large {
  width: 46px;
  height: 46px;
  font-size: 18px;
  border-radius: 13px;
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

.perm-count {
  display: flex;
  flex-direction: column;
  align-items: center;
  line-height: 1.2;
}

.perm-count strong {
  font-size: 14px;
  color: #17324d;
}

.perm-count small {
  font-size: 10px;
  color: #2f8f5b;
}

.pagination {
  justify-content: center;
  margin-top: 14px;
}

.detail-panel {
  display: flex;
  flex-direction: column;
  min-height: 660px;
  padding: 24px 26px 0;
}

.detail-head {
  display: flex;
  gap: 24px;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 18px;
  border-bottom: 1px solid #eef2f6;
}

.detail-person {
  display: flex;
  gap: 14px;
  align-items: center;
  min-width: 0;
}

.detail-person h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  color: #17324d;
}

.detail-person h2 small {
  margin-left: 6px;
  font-size: 12px;
  font-weight: 400;
  color: #9aa7b4;
}

.detail-person .role-cell {
  margin-top: 7px;
}

.stat-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: flex-end;
}

.stat {
  min-width: 70px;
  padding: 8px 12px;
  text-align: right;
  background: #f7fafc;
  border-radius: 10px;
}

.stat span {
  display: block;
  font-size: 11px;
  color: #9aa7b4;
}

.stat strong {
  display: block;
  margin-top: 2px;
  font-size: 18px;
  color: #17324d;
}

.stat.accent strong {
  color: #2f8f5b;
}

.stat.danger strong {
  color: #c45656;
}

.self-alert {
  margin-top: 16px;
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: center;
  margin: 16px 0;
  font-size: 12px;
  color: #8a99a8;
}

.legend .dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-right: 6px;
  border-radius: 50%;
}

.dot.baseline {
  background: #8db4c8;
}

.dot.grant {
  background: #2f9e6f;
}

.dot.deny {
  background: #d36b6b;
}

.legend-hint {
  margin-left: auto;
  color: #b3bfca;
}

.module-list {
  display: flex;
  flex-direction: column;
}

.module-block {
  margin-bottom: 14px;
  overflow: hidden;
  border: 1px solid #eef2f6;
  border-radius: 12px;
}

.module-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 11px 16px;
  background: #f8fbfd;
  border-bottom: 1px solid #eef2f6;
}

.module-title {
  display: flex;
  gap: 10px;
  align-items: baseline;
}

.module-title h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: #17324d;
}

.module-title span {
  font-size: 12px;
  color: #9aa7b4;
}

.perm-list {
  display: flex;
  flex-direction: column;
}

.perm-row {
  display: grid;
  grid-template-columns: minmax(150px, 1fr) minmax(250px, 1.5fr) auto;
  gap: 14px;
  align-items: center;
  padding: 11px 16px;
  border-top: 1px solid #f1f5f8;
  transition: background 0.15s;
}

.perm-row:first-child {
  border-top: none;
}

.perm-row:hover {
  background: #fbfdfe;
}

.perm-row.overridden {
  box-shadow: inset 3px 0 0 #c9d8e2;
}

.perm-row.denied .perm-info strong {
  color: #9aa7b4;
}

.perm-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.perm-info strong {
  font-size: 13px;
  color: #33475b;
}

.perm-info code {
  font-size: 11px;
  color: #a1adba;
}

.perm-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.inherit-note {
  font-size: 12px;
  color: #b3bfca;
}

.perm-actions {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: flex-end;
  min-width: 132px;
}

.reset-placeholder {
  width: 56px;
  text-align: center;
  color: #d8e0e8;
}

.save-bar {
  position: sticky;
  bottom: 0;
  z-index: 2;
  display: flex;
  gap: 16px;
  align-items: center;
  justify-content: space-between;
  padding: 14px 0 18px;
  margin-top: auto;
  background: linear-gradient(to top, #fff 78%, rgba(255, 255, 255, 0));
  border-top: 1px solid #eef2f6;
}

.save-summary {
  font-size: 12px;
  color: #8a99a8;
}

.save-summary strong {
  margin-right: 3px;
  font-size: 16px;
  color: var(--brand-500);
}

.save-actions {
  display: flex;
  gap: 10px;
}

.detail-empty {
  display: grid;
  flex: 1;
  min-height: 480px;
  place-items: center;
}

@media (max-width: 1080px) {
  .page-head {
    flex-direction: column;
    align-items: flex-start;
  }

  .formula {
    text-align: left;
  }

  .admin-grid {
    grid-template-columns: 1fr;
  }

  .user-panel {
    position: static;
  }

  .detail-panel {
    padding: 20px 18px 0;
  }

  .perm-row {
    grid-template-columns: 1fr;
    gap: 8px;
  }

  .perm-actions {
    justify-content: flex-start;
  }
}

@media (max-width: 720px) {
  .app-header {
    padding: 0 16px;
  }

  .brand-copy span {
    display: none;
  }

  .user-menu .el-tag {
    display: none;
  }

  .admin-main {
    padding: 20px 14px 36px;
  }

  .detail-head {
    flex-direction: column;
    align-items: flex-start;
  }

  .stat-row {
    width: 100%;
    justify-content: flex-start;
  }

  .stat {
    flex: 1;
    text-align: left;
  }

  .legend-hint {
    margin-left: 0;
  }

  .save-bar {
    flex-direction: column;
    align-items: stretch;
  }

  .save-actions {
    justify-content: flex-end;
  }
}
</style>
