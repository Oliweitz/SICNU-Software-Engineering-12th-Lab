import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

/** 站内通知（技术方案 §2.5 9.2 薄弱项主动推送） */
export interface Notice {
  id: number
  title: string
  content: string
  /** 关联试讲 id，点击可跳转评测报告 */
  refId: number | null
  read: boolean
  createdAt: string
}

export async function listNotices(params: {
  unreadOnly?: boolean
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Notice>> {
  const response = await http.get<ApiResult<PageResult<Notice>>>('/notices', { params })
  return response.data.data
}

/** 未读通知数（顶栏角标） */
export async function fetchUnreadNoticeCount(): Promise<number> {
  const response = await http.get<ApiResult<number>>('/notices/unread-count')
  return response.data.data ?? 0
}

export async function markNoticeRead(id: number): Promise<void> {
  await http.post(`/notices/${id}/read`)
}

/** 全部标记已读，返回本次更新条数 */
export async function markAllNoticesRead(): Promise<number> {
  const response = await http.post<ApiResult<number>>('/notices/read-all')
  return response.data.data ?? 0
}
