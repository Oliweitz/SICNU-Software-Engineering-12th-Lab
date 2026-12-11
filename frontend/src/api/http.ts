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
