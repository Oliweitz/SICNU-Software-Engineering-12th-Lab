import http, { type ApiResult } from './http'
import type { PageResult } from './trial'

/** 站内通知（薄弱项主动推送，后端 user_notification） */
export interface AppNotification {
  id: number
  type: string
  title: string
  content: string
  link: string | null
  /** 0 未读 / 1 已读 */
  readFlag: number
  createdAt: string
}

export async function listNotifications(params: {
  unreadOnly?: boolean
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<AppNotification>> {
  const response = await http.get<ApiResult<PageResult<AppNotification>>>('/notifications', {
    params,
  })
  return response.data.data
}

export async function fetchUnreadCount(): Promise<number> {
  const response = await http.get<ApiResult<number>>('/notifications/unread-count', {
    silent: true,
  })
  return response.data.data
}

export async function markNotificationRead(id: number): Promise<void> {
  await http.post(`/notifications/${id}/read`)
}

export async function markAllNotificationsRead(): Promise<number> {
  const response = await http.post<ApiResult<number>>('/notifications/read-all')
  return response.data.data
}
