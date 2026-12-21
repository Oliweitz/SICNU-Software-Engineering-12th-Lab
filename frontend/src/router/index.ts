import { createRouter, createWebHistory } from 'vue-router'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      name: 'home',
      component: () => import('../views/Home.vue'),
      meta: { requiresAuth: true, title: '工作台' },
    },
    {
      path: '/login',
      name: 'login',
      component: () => import('../views/Login.vue'),
      meta: { title: '登录' },
    },
    {
      path: '/register',
      name: 'register',
      component: () => import('../views/Register.vue'),
      meta: { title: '注册' },
    },
    {
      path: '/forgot-password',
      name: 'forgot-password',
      component: () => import('../views/ForgotPassword.vue'),
      meta: { title: '找回密码' },
    },
    {
      path: '/admin/user-permissions',
      name: 'admin-user-permissions',
      component: () => import('../views/UserPermissions.vue'),
      meta: {
        requiresAuth: true,
        permission: 'permission:manage',
        title: '权限管理',
      },
    },
    {
      path: '/admin/logs',
      name: 'admin-logs',
      component: () => import('../views/SystemLogs.vue'),
      meta: {
        requiresAuth: true,
        permission: 'log:read',
        title: '系统日志',
      },
    },
    {
      path: '/admin/users',
      name: 'admin-users',
      component: () => import('../views/UserManage.vue'),
      meta: {
        requiresAuth: true,
        permission: 'user:manage',
        title: '用户管理',
      },
    },
    {
      path: '/admin/dicts',
      name: 'admin-dicts',
      component: () => import('../views/DictManage.vue'),
      meta: {
        requiresAuth: true,
        permission: 'dict:manage',
        title: '数据字典',
      },
    },
    {
      path: '/classes',
      name: 'classes',
      component: () => import('../views/Classes.vue'),
      meta: { requiresAuth: true, title: '班级管理' },
    },
    {
      path: '/tasks',
      name: 'tasks',
      component: () => import('../views/Tasks.vue'),
      meta: { requiresAuth: true, title: '试讲任务' },
    },
    {
      path: '/tasks/:id/submit',
      name: 'trial-submit',
      component: () => import('../views/TrialSubmit.vue'),
      meta: {
        requiresAuth: true,
        permission: 'trial:submit',
        title: '提交试讲',
      },
    },
    {
      path: '/trials',
      name: 'trials',
      component: () => import('../views/Trials.vue'),
      meta: { requiresAuth: true, title: '试讲记录' },
    },
    {
      path: '/reviews',
      name: 'reviews',
      component: () => import('../views/Reviews.vue'),
      meta: { requiresAuth: true, title: '教师批阅' },
    },
    {
      path: '/resources',
      name: 'resources',
      component: () => import('../views/Resources.vue'),
      meta: { requiresAuth: true, title: '题库资源' },
    },
    {
      path: '/stats',
      name: 'stats',
      component: () => import('../views/Stats.vue'),
      meta: { requiresAuth: true, title: '统计分析' },
    },
    {
      path: '/certs',
      name: 'certs',
      component: () => import('../views/Certificates.vue'),
      meta: { requiresAuth: true, permission: 'cert:read', title: '达标证书' },
    },
    {
      path: '/classroom',
      name: 'classroom',
      component: () => import('../views/Classroom.vue'),
      meta: { requiresAuth: true, title: '虚拟课堂' },
    },
    {
      path: '/demo/realtime',
      name: 'demo-realtime',
      component: () => import('../views/DemoRealtime.vue'),
      meta: { requiresAuth: true, title: '实时学情演示' },
    },
    {
      path: '/live-eval',
      name: 'live-eval',
      component: () => import('../views/LiveLectureEval.vue'),
      meta: { requiresAuth: true, title: '课堂讲解评测' },
    },
    {
      path: '/shadowing',
      name: 'shadowing',
      component: () => import('../views/Shadowing.vue'),
      meta: { requiresAuth: true, title: '跟读训练' },
    },
    {
      path: '/search',
      name: 'search',
      component: () => import('../views/Search.vue'),
      meta: {
        requiresAuth: true,
        permission: 'resource:read',
        title: '全文检索',
      },
    },
    {
      path: '/reports/:trialId',
      name: 'report-detail',
      component: () => import('../views/ReportDetail.vue'),
      meta: {
        requiresAuth: true,
        permission: 'report:read',
        title: '评测报告',
      },
    },
    {
      path: '/profile',
      name: 'profile',
      component: () => import('../views/Profile.vue'),
      meta: { requiresAuth: true, title: '个人资料' },
    },
    {
      path: '/sso-callback',
      name: 'sso-callback',
      component: () => import('../views/SsoCallback.vue'),
      meta: { title: '统一身份认证' },
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach((to) => {
  const hasToken = Boolean(localStorage.getItem('auth_token'))
  if (to.meta.requiresAuth && !hasToken) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (hasToken && ['login', 'register', 'forgot-password'].includes(String(to.name))) {
    return { name: 'home' }
  }
  // 前端只做入口引导，最终以后端 @PreAuthorize 为准；缓存缺失时放行，由页面再拉 /rbac/me 判定
  if (to.meta.permission) {
    const rawUser = localStorage.getItem('auth_user')
    if (rawUser) {
      try {
        const cached = JSON.parse(rawUser) as { permissions?: string[] }
        if (!cached.permissions?.includes(to.meta.permission)) {
          return { name: 'home' }
        }
      } catch {
        // 缓存损坏时不拦截，页面会刷新授权并展示无权限兜底
      }
    }
  }
  return true
})

router.afterEach((to) => {
  document.title = to.meta.title
    ? `${to.meta.title} · 师范专业 AI 试讲台系统`
    : '师范专业 AI 试讲台系统'
})

export default router
