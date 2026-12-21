<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import {
  fetchUnreadCount,
  listNotifications,
  markAllNotificationsRead,
  markNotificationRead,
  type AppNotification,
} from '../api/notification'
import HelpDrawer from './HelpDrawer.vue'

defineProps<{
  subtitle?: string
  /** 工作台本身不需要"返回工作台" */
  homeLink?: boolean
  /** 当前就在日志中心时隐藏自身入口 */
  showLogLink?: boolean
  /** 当前就在权限管理时隐藏自身入口 */
  showPermissionLink?: boolean
  /** 当前就在用户管理时隐藏自身入口 */
  showUserLink?: boolean
  /** 当前就在数据字典时隐藏自身入口 */
  showDictLink?: boolean
  /** 当前就在全文检索页时隐藏自身入口 */
  hideSearchLink?: boolean
}>()

const router = useRouter()
const auth = useAuthStore()
const helpVisible = ref(false)
const notifyVisible = ref(false)
const notifyLoading = ref(false)
const notifications = ref<AppNotification[]>([])
const unread = ref(0)

const roleLabels: Record<string, string> = {
  ADMIN: '管理员',
  TEACHER: '教师',
  STUDENT: '师范生',
}

const roles = computed(() => (auth.user?.roles ?? []).map((role) => roleLabels[role] ?? role))

async function loadUnread() {
  try {
    unread.value = await fetchUnreadCount()
  } catch {
    // 未登录或接口异常时静默，不影响顶栏其它功能
  }
}

async function loadNotifications() {
  notifyLoading.value = true
  try {
    const result = await listNotifications({ pageNum: 1, pageSize: 20 })
    notifications.value = result.records
  } catch {
    ElMessage.warning('通知加载失败，请稍后重试')
  } finally {
    notifyLoading.value = false
  }
}

async function openNotifications() {
  notifyVisible.value = true
  await loadNotifications()
}

async function readOne(item: AppNotification) {
  if (item.readFlag === 0) {
    try {
      await markNotificationRead(item.id)
      item.readFlag = 1
      unread.value = Math.max(0, unread.value - 1)
    } catch {
      // 标记失败不阻塞跳转
    }
  }
  if (item.link) {
    notifyVisible.value = false
    router.push(item.link)
  }
}

async function readAll() {
  try {
    await markAllNotificationsRead()
    notifications.value = notifications.value.map((item) => ({ ...item, readFlag: 1 }))
    unread.value = 0
  } catch {
    ElMessage.warning('操作失败，请稍后重试')
  }
}

onMounted(loadUnread)

function logout() {
  auth.logout()
  router.replace('/login')
}
</script>

<template>
  <header class="app-header">
    <div
      class="brand-mini"
      title="返回工作台"
      role="link"
      tabindex="0"
      @click="router.push('/')"
      @keyup.enter="router.push('/')"
    >
      <div class="logo">AI</div>
      <div class="brand-copy">
        <strong>师范专业 AI 试讲台</strong>
        <span>{{ subtitle || '虚拟课堂 · 智能评测 · 达标认证' }}</span>
      </div>
    </div>

    <div class="user-menu">
      <el-button v-if="homeLink !== false" text type="primary" @click="router.push('/')">
        ← 返回工作台
      </el-button>
      <el-button
        v-if="!hideSearchLink && auth.hasPermission('resource:read')"
        text
        type="primary"
        @click="router.push('/search')"
      >
        全文检索
      </el-button>
      <el-button
        v-if="showPermissionLink !== false && auth.hasPermission('permission:manage')"
        text
        type="primary"
        @click="router.push('/admin/user-permissions')"
      >
        权限管理
      </el-button>
      <el-button
        v-if="showUserLink !== false && auth.hasPermission('user:manage')"
        text
        type="primary"
        @click="router.push('/admin/users')"
      >
        用户管理
      </el-button>
      <el-button
        v-if="showDictLink !== false && auth.hasPermission('dict:manage')"
        text
        type="primary"
        @click="router.push('/admin/dicts')"
      >
        数据字典
      </el-button>
      <el-button
        v-if="showLogLink !== false && auth.hasPermission('log:read')"
        text
        type="primary"
        @click="router.push('/admin/logs')"
      >
        系统日志
      </el-button>
      <el-popover
        v-model:visible="notifyVisible"
        placement="bottom-end"
        :width="360"
        :teleported="false"
        trigger="click"
        @show="openNotifications"
      >
        <template #reference>
          <el-badge :value="unread" :hidden="unread === 0" :max="99">
            <el-button text>通知</el-button>
          </el-badge>
        </template>
        <div v-loading="notifyLoading" class="notify-panel">
          <header>
            <strong>通知</strong>
            <el-button v-if="unread > 0" link type="primary" size="small" @click="readAll">
              全部已读
            </el-button>
          </header>
          <el-empty v-if="notifications.length === 0" description="暂无通知" :image-size="60" />
          <ul v-else>
            <li
              v-for="item in notifications"
              :key="item.id"
              :class="{ unread: item.readFlag === 0 }"
              @click="readOne(item)"
            >
              <div class="notify-title">
                <strong>{{ item.title }}</strong>
                <span>{{ item.createdAt?.slice(0, 16).replace('T', ' ') }}</span>
              </div>
              <p>{{ item.content }}</p>
            </li>
          </ul>
        </div>
      </el-popover>
      <el-button text @click="helpVisible = true">使用帮助</el-button>
      <el-tag v-for="role in roles" :key="role" effect="plain" round>{{ role }}</el-tag>
      <span class="user-name">{{ auth.user?.realName }}</span>
      <el-button text @click="logout">退出登录</el-button>
    </div>
  </header>
  <HelpDrawer v-model="helpVisible" />
</template>

<style scoped>
.app-header {
  position: sticky;
  top: 0;
  z-index: 10;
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
  cursor: pointer;
  border-radius: 10px;
}

.brand-mini:hover .brand-copy strong,
.brand-mini:focus-visible .brand-copy strong {
  color: var(--brand-500);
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
  min-width: 0;
  line-height: 1.35;
}

.brand-copy strong {
  font-size: 15px;
  color: #16324a;
}

.brand-copy span {
  font-size: 12px;
  color: #7d93a8;
}

.user-menu {
  display: flex;
  gap: 10px;
  align-items: center;
}

.user-name {
  font-size: 14px;
  color: #35516b;
}

.notify-panel header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 8px;
  margin-bottom: 6px;
  border-bottom: 1px solid #eef3f8;
}

.notify-panel ul {
  max-height: 340px;
  padding: 0;
  margin: 0;
  overflow-y: auto;
  list-style: none;
}

.notify-panel li {
  padding: 10px;
  cursor: pointer;
  border-radius: 8px;
}

.notify-panel li:hover {
  background: #f4f8fc;
}

.notify-panel li.unread {
  background: #eef7ff;
}

.notify-title {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.notify-title strong {
  font-size: 13px;
  color: #16324a;
}

.notify-title span {
  flex-shrink: 0;
  font-size: 11px;
  color: #94a8ba;
}

.notify-panel p {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #5b7186;
}

@media (max-width: 900px) {
  .app-header {
    padding: 0 18px;
  }

  .brand-copy span {
    display: none;
  }

  .user-menu {
    gap: 4px;
  }

  .user-menu .el-tag,
  .user-name {
    display: none;
  }
}

/* sm：操作项换行到第二行，避免文字按钮把页头撑出横向滚动 */
@media (max-width: 640px) {
  .app-header {
    height: auto;
    min-height: 68px;
    flex-wrap: wrap;
    gap: 4px 10px;
    padding: 8px 16px;
  }

  .brand-copy strong {
    overflow: hidden;
    font-size: 14px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .user-menu {
    flex: 1 1 auto;
    flex-wrap: wrap;
    justify-content: flex-end;
  }
}
</style>
