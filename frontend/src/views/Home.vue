<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listTasks } from '../api/task'
import { listTrials } from '../api/trial'
import { listCertificates } from '../api/cert'
import { listClazzes } from '../api/clazz'
import { getLogSummary } from '../api/log'
import { getGlobalStats } from '../api/stats'

const router = useRouter()
const auth = useAuthStore()

const roleLabels: Record<string, string> = {
  ADMIN: '管理员',
  TEACHER: '教师',
  STUDENT: '师范生',
}

const permissionLabels: Record<string, string> = {
  'user:read': '查看用户',
  'user:manage': '管理用户',
  'clazz:read': '查看班级',
  'clazz:manage': '管理班级',
  'task:read': '查看任务',
  'task:manage': '发布任务',
  'trial:submit': '提交试讲',
  'trial:read': '查看试讲',
  'report:read': '查看报告',
  'review:manage': '批阅点评',
  'resource:read': '查看资源',
  'resource:manage': '维护资源',
  'dict:read': '查看字典',
  'dict:manage': '维护字典',
  'stats:self': '个人统计',
  'stats:class': '班级统计',
  'stats:global': '全局统计',
  'cert:read': '查看证书',
  'permission:manage': '权限管理',
  'log:read': '查看系统日志',
}

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 9) return '早上好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const roleTags = computed(() =>
  (auth.user?.roles ?? []).map((role) => roleLabels[role] ?? role),
)

/** 按当前身份说明"我可以用系统做什么"，替代原来的技术实现说明 */
const roleHint = computed(() => {
  const roles = auth.user?.roles ?? []
  if (roles.includes('ADMIN')) {
    return '管理员：在这里维护班级、任务与权限，并通过系统日志和全局统计掌握平台运行状态。'
  }
  if (roles.includes('TEACHER')) {
    return '教师：从建班、发布任务开始，批阅学生试讲，并用班级看板跟踪每位学生的进展。'
  }
  return '师范生：从任务列表领取试讲，提交讲稿后查看 AI 报告与教师点评，达标后下载证书。'
})

const permissionTags = computed(() =>
  (auth.user?.permissions ?? []).map((code) => ({
    code,
    label: permissionLabels[code] ?? code,
  })),
)

const roleSet = computed(() => new Set(auth.user?.roles ?? []))
const isTeacher = computed(() => roleSet.value.has('TEACHER'))
const isAdmin = computed(() => roleSet.value.has('ADMIN'))

interface TodoItem {
  label: string
  value: string | number
  hint: string
  to: string
  tone: 'normal' | 'warning' | 'danger'
}

const todos = ref<TodoItem[]>([])
const todosLoading = ref(false)

function isOverdue(deadline: string | null): boolean {
  if (!deadline) return false
  return new Date(deadline.replace(' ', 'T')).getTime() < Date.now()
}

async function loadTodos() {
  todosLoading.value = true
  try {
    if (isAdmin.value) {
      const [logs, stats] = await Promise.allSettled([getLogSummary(), getGlobalStats()])
      const summary = logs.status === 'fulfilled' ? logs.value : null
      const global = stats.status === 'fulfilled' ? stats.value : null
      todos.value = [
        {
          label: '近 24h 错误',
          value: summary ? summary.error24h : '—',
          hint: !summary
            ? '暂时无法加载日志统计'
            : summary.error24h
              ? '建议进入日志中心排查异常'
              : '当前没有 ERROR 级别日志',
          to: '/admin/logs',
          tone: summary?.error24h ? 'danger' : 'normal',
        },
        {
          label: '近 24h 登录失败',
          value: summary ? summary.loginFail24h : '—',
          hint: !summary
            ? '暂时无法加载日志统计'
            : summary.loginFail24h
              ? '关注账号安全与暴力破解风险'
              : '登录状态正常',
          to: '/admin/logs',
          tone: summary?.loginFail24h ? 'warning' : 'normal',
        },
        {
          label: '平台试讲总数',
          value: global ? global.trialCount : '—',
          hint: global
            ? `平均分 ${global.avgScore.toFixed(1)} · 及格率 ${global.passRate}%`
            : '暂时无法加载全局统计',
          to: '/stats',
          tone: 'normal',
        },
      ]
    } else if (isTeacher.value) {
      const [tasks, trials, clazzes] = await Promise.allSettled([
        listTasks({ pageNum: 1, pageSize: 100 }),
        listTrials({ pageNum: 1, pageSize: 100 }),
        listClazzes({ pageNum: 1, pageSize: 1 }),
      ])
      const taskTotal = tasks.status === 'fulfilled' ? tasks.value.total : null
      const pendingReviews =
        trials.status === 'fulfilled'
          ? trials.value.records.filter((trial) => trial.reviewCount === 0).length
          : null
      const classTotal = clazzes.status === 'fulfilled' ? clazzes.value.total : null
      todos.value = [
        {
          label: '待批阅试讲',
          value: pendingReviews ?? '—',
          hint:
            pendingReviews == null
              ? '暂时无法加载试讲数据'
              : pendingReviews
                ? '学生已提交，等待你的评分与点评'
                : '暂无待批阅的试讲',
          to: '/reviews',
          tone: pendingReviews ? 'warning' : 'normal',
        },
        {
          label: '我发布的任务',
          value: taskTotal ?? '—',
          hint:
            taskTotal == null
              ? '暂时无法加载任务数据'
              : taskTotal
                ? '可继续发布任务或查看学生完成情况'
                : '还没有发布试讲任务',
          to: '/tasks',
          tone: 'normal',
        },
        {
          label: '我的班级',
          value: classTotal ?? '—',
          hint:
            classTotal == null
              ? '暂时无法加载班级数据'
              : classTotal
                ? '查看班级成员与班级看板'
                : '先创建班级并添加学生',
          to: '/classes',
          tone: 'normal',
        },
      ]
    } else {
      const [tasks, trials, certs] = await Promise.allSettled([
        listTasks({ status: 'PUBLISHED', pageNum: 1, pageSize: 100 }),
        listTrials({ pageNum: 1, pageSize: 1 }),
        listCertificates({ pageNum: 1, pageSize: 1 }),
      ])
      const pendingTasks =
        tasks.status === 'fulfilled'
          ? tasks.value.records.filter(
              (task) => !task.myTrialId && task.status === 'PUBLISHED' && !isOverdue(task.deadline),
            ).length
          : null
      const latest = trials.status === 'fulfilled' ? trials.value.records[0] : undefined
      const certTotal = certs.status === 'fulfilled' ? certs.value.total : null
      todos.value = [
        {
          label: '待完成任务',
          value: pendingTasks ?? '—',
          hint:
            pendingTasks == null
              ? '暂时无法加载任务数据'
              : pendingTasks
                ? '从任务列表领取并提交试讲'
                : '当前没有待完成的任务',
          to: '/tasks',
          tone: pendingTasks ? 'warning' : 'normal',
        },
        {
          label: '最近一次得分',
          value: latest && latest.totalScore != null ? latest.totalScore.toFixed(1) : '—',
          hint:
            trials.status !== 'fulfilled'
              ? '暂时无法加载试讲记录'
              : latest
                ? `《${latest.taskTitle ?? '试讲'}》`
                : '完成第一次试讲后显示',
          to: latest ? `/reports/${latest.id}` : '/tasks',
          tone: 'normal',
        },
        {
          label: '已获证书',
          value: certTotal ?? '—',
          hint:
            certTotal == null
              ? '暂时无法加载证书数据'
              : certTotal
                ? '查看并下载达标证书'
                : '相关维度达到 85 分自动颁发',
          to: '/certs',
          tone: 'normal',
        },
      ]
    }
  } finally {
    todosLoading.value = false
  }
}

async function refreshPermissions() {
  await auth.refreshMe()
  ElMessage.success('权限已刷新，授权调整即时生效')
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    // 401 由 axios 拦截器统一跳转登录
    return
  }
  void loadTodos()
})
</script>

<template>
  <div class="home-page">
    <AppHeader subtitle="工作台 · 训练入口与流程" :home-link="false" />

    <main class="home-main">
      <section class="hero">
        <div>
          <p class="eyebrow">工作台</p>
          <h1>{{ greeting }}，{{ auth.user?.realName }}</h1>
          <p class="hero-desc">{{ roleHint }}</p>
        </div>
        <div class="hero-badge">
          <span class="badge-label">当前身份</span>
          <span class="badge-value">{{ roleTags.join(' / ') || '未分配角色' }}</span>
        </div>
      </section>

      <section v-loading="todosLoading" class="panel todo-panel">
        <div class="panel-head">
          <h2>我的待办</h2>
          <span class="panel-sub">按当前身份实时汇总</span>
        </div>
        <div class="todo-grid">
          <button
            v-for="item in todos"
            :key="item.label"
            type="button"
            class="todo-card"
            :class="item.tone"
            @click="router.push(item.to)"
          >
            <span class="todo-label">{{ item.label }}</span>
            <strong>{{ item.value }}</strong>
            <small>{{ item.hint }}</small>
            <span class="todo-arrow">→</span>
          </button>
        </div>
      </section>

      <section class="panel nav-panel">
        <div class="panel-head">
          <h2>功能入口</h2>
          <span class="panel-sub">按一次训练流程排列</span>
        </div>
        <div class="nav-grid">
          <button class="nav-card" @click="router.push('/classes')">
            <span class="nav-index">01</span>
            <strong>班级管理</strong>
            <small>建班、课程与成员维护</small>
          </button>
          <button class="nav-card" @click="router.push('/tasks')">
            <span class="nav-index">02</span>
            <strong>试讲任务</strong>
            <small>按班级发布 / 领取任务</small>
          </button>
          <button class="nav-card" @click="router.push('/resources')">
            <span class="nav-index">03</span>
            <strong>题库资源</strong>
            <small>试讲题、教案与评分细则模板</small>
          </button>
          <button class="nav-card" @click="router.push('/trials')">
            <span class="nav-index">04</span>
            <strong>试讲记录</strong>
            <small>提交记录与历史成绩</small>
          </button>
          <button class="nav-card" @click="router.push('/shadowing')">
            <span class="nav-index">05</span>
            <strong>跟读训练</strong>
            <small>入门模式：跟读纠音与语音语调</small>
          </button>
          <button class="nav-card" @click="router.push('/reviews')">
            <span class="nav-index">06</span>
            <strong>
              {{ auth.hasPermission('review:manage') ? '教师批阅' : '我的点评' }}
            </strong>
            <small>
              {{
                auth.hasPermission('review:manage')
                  ? '打分与文字点评'
                  : '查看教师反馈'
              }}
            </small>
          </button>
          <button class="nav-card" @click="router.push('/stats')">
            <span class="nav-index">07</span>
            <strong>统计分析</strong>
            <small>班级看板 / 排行 / 进步曲线</small>
          </button>
          <button class="nav-card" @click="router.push('/certs')">
            <span class="nav-index">08</span>
            <strong>达标证书</strong>
            <small>技能达标认证与证书下载</small>
          </button>
          <button class="nav-card" @click="router.push('/classroom')">
            <span class="nav-index">09</span>
            <strong>虚拟课堂</strong>
            <small>虚拟学生行为与实时互动</small>
          </button>
          <button class="nav-card" @click="router.push('/profile')">
            <span class="nav-index">10</span>
            <strong>个人资料</strong>
            <small>专业、年级与账号信息</small>
          </button>
          <button
            v-if="auth.hasPermission('log:read')"
            class="nav-card"
            @click="router.push('/admin/logs')"
          >
            <span class="nav-index">11</span>
            <strong>系统日志</strong>
            <small>全项目接口审计与排障</small>
          </button>
          <button
            v-if="auth.hasPermission('permission:manage')"
            class="nav-card"
            @click="router.push('/admin/user-permissions')"
          >
            <span class="nav-index">12</span>
            <strong>权限管理</strong>
            <small>角色基线与用户级覆盖</small>
          </button>
          <button
            v-if="auth.hasPermission('user:manage')"
            class="nav-card"
            @click="router.push('/admin/users')"
          >
            <span class="nav-index">13</span>
            <strong>用户管理</strong>
            <small>账号、角色与密码维护</small>
          </button>
          <button
            v-if="auth.hasPermission('dict:manage')"
            class="nav-card"
            @click="router.push('/admin/dicts')"
          >
            <span class="nav-index">14</span>
            <strong>数据字典</strong>
            <small>专业、年级等枚举维护</small>
          </button>
        </div>
      </section>

      <div class="content-grid">
        <section class="panel account-panel">
          <div class="panel-head">
            <h2>账号信息</h2>
            <span class="panel-sub">登录账号</span>
          </div>
          <dl class="info-list">
            <div>
              <dt>登录名</dt>
              <dd>{{ auth.user?.username }}</dd>
            </div>
            <div>
              <dt>真实姓名</dt>
              <dd>{{ auth.user?.realName }}</dd>
            </div>
            <div>
              <dt>手机号</dt>
              <dd>{{ auth.user?.phoneMasked || '未绑定' }}</dd>
            </div>
            <div>
              <dt>邮箱</dt>
              <dd>{{ auth.user?.emailMasked || '未绑定' }}</dd>
            </div>
            <div>
              <dt>用户 ID</dt>
              <dd>#{{ auth.user?.userId }}</dd>
            </div>
            <div>
              <dt>登录有效期</dt>
              <dd>{{ auth.user?.expiresIn ? `${auth.user.expiresIn / 3600} 小时` : '—' }}</dd>
            </div>
          </dl>
        </section>

        <section class="panel permission-panel">
          <div class="panel-head">
            <h2>我的权限</h2>
            <el-button size="small" :loading="false" @click="refreshPermissions">
              刷新权限
            </el-button>
          </div>
          <p class="panel-sub permission-sub">
            共 {{ permissionTags.length }} 项功能权限；菜单与按钮会按你的权限自动显示，
            调整后点「刷新权限」立即生效。
          </p>
          <div class="permission-tags">
            <el-tag
              v-for="item in permissionTags"
              :key="item.code"
              :title="item.code"
              effect="plain"
              class="permission-tag"
            >
              {{ item.label }}
            </el-tag>
            <el-empty v-if="permissionTags.length === 0" description="暂无权限点" :image-size="60" />
          </div>
        </section>
      </div>

      <section class="panel flow-panel">
        <div class="panel-head">
          <h2>一次完整的训练流程</h2>
          <span class="panel-sub">从班级到证书</span>
        </div>
        <div class="ability-grid">
          <div class="ability">
            <span class="ability-index">01</span>
            <strong>加入班级</strong>
            <p>教师建班并添加学生；班级课程决定任务可选的学科。</p>
          </div>
          <div class="ability">
            <span class="ability-index">02</span>
            <strong>领取任务</strong>
            <p>教师按班级发布任务，配置学段、教材、训练模式与评分权重。</p>
          </div>
          <div class="ability">
            <span class="ability-index">03</span>
            <strong>提交试讲</strong>
            <p>用 [导入][新授][练习][小结][作业] 标记环节，用 [板书] 标记板书内容。</p>
          </div>
          <div class="ability">
            <span class="ability-index">04</span>
            <strong>查看反馈</strong>
            <p>AI 生成维度报告与改进建议；教师批阅后补充评分和文字点评。</p>
          </div>
          <div class="ability">
            <span class="ability-index">05</span>
            <strong>获得证书</strong>
            <p>教学表达、课堂互动（含控场）、时间管理达到 85 分自动颁发证书。</p>
          </div>
        </div>
      </section>
    </main>
  </div>
</template>

<style scoped>
.home-page {
  min-height: 100vh;
  background:
    radial-gradient(circle at 8% 0%, rgba(47, 165, 165, 0.12), transparent 34%),
    #f4f7fa;
}

.home-main {
  width: 100%;
  max-width: 1120px;
  padding: 34px 24px 60px;
  margin: 0 auto;
}

.hero {
  display: flex;
  gap: 30px;
  align-items: center;
  justify-content: space-between;
  padding: 34px 38px;
  margin-bottom: 22px;
  color: #eaf6ff;
  background:
    radial-gradient(circle at 92% 20%, rgba(47, 165, 165, 0.32), transparent 40%),
    linear-gradient(140deg, #0d2b43, #14506f 58%, #1b6b93);
  border-radius: 18px;
  box-shadow: 0 16px 36px rgba(20, 55, 80, 0.16);
}

.eyebrow {
  margin: 0 0 10px;
  font-size: 12px;
  letter-spacing: 3px;
  color: rgba(234, 246, 255, 0.55);
}

.hero h1 {
  margin: 0;
  font-size: 28px;
  font-weight: 600;
}

.hero-desc {
  max-width: 580px;
  margin: 12px 0 0;
  font-size: 13px;
  line-height: 1.8;
  color: rgba(234, 246, 255, 0.72);
}

.hero-badge {
  display: flex;
  flex: none;
  flex-direction: column;
  gap: 6px;
  padding: 16px 22px;
  text-align: right;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.14);
  border-radius: 14px;
}

.badge-label {
  font-size: 11px;
  letter-spacing: 1px;
  color: rgba(234, 246, 255, 0.55);
}

.badge-value {
  font-size: 16px;
  font-weight: 600;
}

.todo-panel {
  margin-bottom: 22px;
}

.todo-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-top: 16px;
}

.todo-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px 18px;
  text-align: left;
  cursor: pointer;
  background: #f7fafc;
  border: 1px solid #e8eef4;
  border-radius: 12px;
  transition: all 0.18s ease;
}

.todo-card:hover {
  background: #eef7f7;
  border-color: #b9dede;
  transform: translateY(-1px);
}

.todo-label {
  font-size: 12px;
  color: #8aa0b3;
  letter-spacing: 0.08em;
}

.todo-card strong {
  font-size: 28px;
  line-height: 1.2;
  color: #17324d;
}

.todo-card small {
  font-size: 12px;
  line-height: 1.6;
  color: #8aa0b3;
}

.todo-card.warning strong {
  color: #b7791f;
}

.todo-card.danger strong {
  color: #c0392b;
}

.todo-arrow {
  position: absolute;
  right: 16px;
  bottom: 14px;
  font-size: 14px;
  color: #b6c4d1;
  transition:
    transform 0.18s ease,
    color 0.18s ease;
}

.todo-card:hover .todo-arrow {
  color: #2fa5a5;
  transform: translateX(3px);
}

.nav-panel {
  margin-bottom: 22px;
}

.nav-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-top: 16px;
}

.nav-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px 18px;
  text-align: left;
  cursor: pointer;
  background: #f7fafc;
  border: 1px solid #e8eef4;
  border-radius: 12px;
  transition: all 0.18s ease;
}

.nav-card:hover {
  background: #eef7f7;
  border-color: #b9dede;
  transform: translateY(-1px);
}

.nav-index {
  font-size: 11px;
  font-weight: 700;
  color: #2fa5a5;
  letter-spacing: 0.12em;
}

.nav-card strong {
  font-size: 14px;
  color: #17324d;
}

.nav-card small {
  font-size: 12px;
  color: #8aa0b3;
}

.content-grid {
  display: grid;
  grid-template-columns: 1fr 1.15fr;
  gap: 22px;
  margin-bottom: 22px;
}

.panel {
  padding: 26px 28px;
  background: #fff;
  border: 1px solid #e8eef4;
  border-radius: 16px;
  box-shadow: 0 8px 24px rgba(20, 55, 80, 0.04);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #17324d;
}

.panel-sub {
  font-size: 12px;
  color: #a1adba;
}

.info-list {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px 24px;
  margin: 22px 0 0;
}

.info-list dt {
  margin-bottom: 5px;
  font-size: 12px;
  color: #9aa7b4;
}

.info-list dd {
  margin: 0;
  font-size: 14px;
  color: #33475b;
}

.permission-sub {
  margin: 10px 0 0;
}

.permission-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.permission-tag {
  margin: 0;
}

.ability-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 18px;
  margin-top: 22px;
}

.ability {
  padding: 18px;
  background: #f8fbfd;
  border: 1px solid #edf2f6;
  border-radius: 12px;
}

.ability-index {
  display: block;
  margin-bottom: 12px;
  font-size: 12px;
  letter-spacing: 1px;
  color: var(--accent);
}

.ability strong {
  display: block;
  font-size: 14px;
  color: #17324d;
}

.ability p {
  margin: 7px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #8a99a8;
}

@media (max-width: 900px) {
  .hero {
    flex-direction: column;
    align-items: flex-start;
    padding: 28px 24px;
  }

  .hero-badge {
    text-align: left;
  }

  .content-grid {
    grid-template-columns: 1fr;
  }

  .todo-grid {
    grid-template-columns: 1fr 1fr;
  }

  .nav-grid {
    grid-template-columns: 1fr 1fr;
  }

  .ability-grid {
    grid-template-columns: 1fr 1fr;
  }
}

/* sm：单列卡片 + 收紧页面留白 */
@media (max-width: 640px) {
  .home-main {
    padding: 20px 16px 40px;
  }

  .hero {
    gap: 16px;
    padding: 24px 18px;
    border-radius: 14px;
  }

  .hero h1 {
    font-size: 23px;
  }

  .panel {
    padding: 20px 18px;
  }

  .panel-head {
    flex-wrap: wrap;
    gap: 6px 10px;
  }

  .info-list {
    grid-template-columns: 1fr;
  }

  .ability-grid {
    grid-template-columns: 1fr;
  }

  .todo-grid {
    grid-template-columns: 1fr;
  }

  .nav-grid {
    grid-template-columns: 1fr;
  }

  .todo-card strong {
    font-size: 24px;
  }
}
</style>
