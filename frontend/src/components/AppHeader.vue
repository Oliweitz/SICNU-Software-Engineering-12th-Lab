<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import {
  fetchUnreadNoticeCount,
  listNotices,
  markAllNoticesRead,
  markNoticeRead,
  type Notice,
} from '../api/notice'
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
}>()

const router = useRouter()
const auth = useAuthStore()
const helpVisible = ref(false)

const roleLabels: Record<string, string> = {
  ADMIN: '管理员',
  TEACHER: '教师',
  STUDENT: '师范生',
}

const roles = computed(() => (auth.user?.roles ?? []).map((role) => roleLabels[role] ?? role))

function logout() {
  auth.logout()
  router.replace('/login')
}

/* ---------------- 站内通知（薄弱项推送，技术方案 §2.5 9.2） ---------------- */

const noticeVisible = ref(false)
const unreadCount = ref(0)
const notices = ref<Notice[]>([])

/** 未读数：顶栏角标，失败时静默归零，不打扰页面主体 */
async function loadUnreadCount() {
  if (!auth.user?.userId) return
  try {
    unreadCount.value = await fetchUnreadNoticeCount()
  } catch {
    unreadCount.value = 0
  }
}

/** 打开面板时拉取最近 10 条通知 */
async function loadNotices() {
  try {
    const result = await listNotices({ pageNum: 1, pageSize: 10 })
    notices.value = result.records
  } catch {
    notices.value = []
  }
  void loadUnreadCount()
}

/** 点击通知：先标已读，再跳到对应评测报告 */
async function openNotice(notice: Notice) {
  if (!notice.read) {
    try {
      await markNoticeRead(notice.id)
      notice.read = true
      unreadCount.value = Math.max(0, unreadCount.value - 1)
    } catch {
      // 标记失败不影响跳转，下次打开面板再重试
    }
  }
  noticeVisible.value = false
  if (notice.refId) {
    router.push(`/reports/${notice.refId}`)
  }
}

async function readAll() {
  try {
    await markAllNoticesRead()
    notices.value = notices.value.map((item) => ({ ...item, read: true }))
    unreadCount.value = 0
    ElMessage.success('通知已全部标记为已读')
  } catch {
    // 失败提示已由 http 拦截器统一给出
  }
}

onMounted(() => {
  void loadUnreadCount()
})

// 登录态异步刷新完成后再拉一次未读数
watch(
  () => auth.user?.userId,
  (userId) => {
    if (userId) void loadUnreadCount()
  },
)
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
        v-model:visible="noticeVisible"
        placement="bottom-end"
        :width="360"
        trigger="click"
        popper-class="notice-popper"
        @show="loadNotices"
      >
        <template #reference>
          <el-badge
            :value="unreadCount"
            :max="99"
            :hidden="unreadCount === 0"
            class="notice-badge"
          >
            <el-button text type="primary">通知</el-button>
          </el-badge>
        </template>
        <div class="notice-pop">
          <header class="notice-pop-head">
            <strong>我的通知</strong>
            <el-button link type="primary" :disabled="!notices.length" @click="readAll">
              全部已读
            </el-button>
          </header>
          <p v-if="!notices.length" class="notice-empty">暂无通知，评测后系统会推送薄弱项训练建议</p>
          <ul v-else class="notice-list">
            <li
              v-for="notice in notices"
              :key="notice.id"
              class="notice-item"
              :class="{ 'is-unread': !notice.read }"
              @click="openNotice(notice)"
            >
              <p class="notice-title">{{ notice.title }}</p>
              <p class="notice-content">{{ notice.content }}</p>
              <span class="notice-time">{{ notice.createdAt }}</span>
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

/* 通知铃铛：角标贴齐「通知」按钮右上角 */
.notice-badge {
  display: inline-flex;
  align-items: center;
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

<!-- 通知面板由 el-popover 渲染到 body 下，scoped 样式选不中，故单独用全局样式块 -->
<style>
.notice-popper .notice-pop-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 8px;
  margin-bottom: 8px;
  border-bottom: 1px solid #eef3f8;
}

.notice-popper .notice-pop-head strong {
  font-size: 13px;
  color: #16324a;
}

.notice-popper .notice-empty {
  margin: 0;
  padding: 14px 0;
  font-size: 12px;
  line-height: 1.6;
  color: #8aa0b3;
  text-align: center;
}

.notice-popper .notice-list {
  max-height: 360px;
  padding: 0;
  margin: 0;
  overflow-y: auto;
  list-style: none;
}

.notice-popper .notice-item {
  padding: 9px 10px;
  cursor: pointer;
  border-radius: 8px;
}

.notice-popper .notice-item + .notice-item {
  margin-top: 4px;
}

.notice-popper .notice-item:hover {
  background: #f4f8fc;
}

.notice-popper .notice-item.is-unread {
  background: #f2faf9;
}

.notice-popper .notice-title {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  color: #1f3a52;
}

.notice-popper .notice-content {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #5c7589;
}

.notice-popper .notice-time {
  display: block;
  margin-top: 4px;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
  color: #9aacbc;
}
</style>
