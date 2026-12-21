/* 代码导读（前端统一 HTTP 层）：
 * - baseURL 为 /api/v1；请求拦截器从 localStorage 读取 auth_token 并加 Bearer；
 * - 响应拦截器统一处理 code != 0、401 会话过期跳转登录、403 权限提示等；
 * - 某些可选增强请求可在配置里传 silent: true，跳过全局错误提示，由页面自行降级；
 * - 其他 api/*.ts 都通过此实例发请求，不能直接绕过它访问后端。
 */
import axios, { type AxiosError } from 'axios'
import { ElMessage } from 'element-plus'

declare module 'axios' {
  export interface AxiosRequestConfig {
    /** 为 true 时不弹全局错误提示，由调用方自行做静默降级（如可选的直播观摩区块） */
    silent?: boolean
  }
}

/** 后端统一响应体：{ code, message, data } */
export interface ApiResult<T> {
  code: number
  message: string
  data: T
}

const http = axios.create({
  baseURL: '/api/v1',
  timeout: 15000,
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('auth_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    const body = response.data as ApiResult<unknown> | undefined
    // 业务错误（HTTP 200 + code != 0）：统一提示后中断
    if (body && typeof body.code === 'number' && body.code !== 0) {
      if (!response.config.silent) {
        ElMessage.error(body.message || '请求失败')
      }
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return response
  },
  (error: AxiosError<ApiResult<unknown>>) => {
    const status = error.response?.status
    const message = error.response?.data?.message
    const silent = error.config?.silent === true
    const onAuthPage = ['/login', '/register', '/forgot-password', '/sso-callback'].some((path) =>
      window.location.pathname.startsWith(path),
    )

    if (status === 401) {
      // 登录态失效是全局问题，即使请求声明 silent 也需要引导重新登录
      if (!onAuthPage) {
        localStorage.removeItem('auth_token')
        localStorage.removeItem('auth_user')
        ElMessage.warning('登录已过期，请重新登录')
        const redirect = encodeURIComponent(window.location.pathname + window.location.search)
        window.location.href = `/login?redirect=${redirect}`
      } else {
        ElMessage.error(message || '账号或凭证错误')
      }
    } else if (silent) {
      // 调用方会自行展示兜底，不打扰用户
    } else if (status === 403) {
      ElMessage.error(message || '无权限访问')
    } else {
      ElMessage.error(message || '网络异常，请稍后重试')
    }
    return Promise.reject(error)
  },
)

export default http
