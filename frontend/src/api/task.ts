/* 接口映射（任务）：
 * - listTasks / getTask / createTask / updateTask / closeTask / deleteTask；
 * - TaskSaveRequest.groupId 为空表示全班任务，非空表示只发给该小组；
 * - 后端入口 TaskController → TaskServiceImpl：校验小组归属，并决定学生是否可见。
 */
import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

export interface DimensionWeight {
  key: string
  name: string
  weight: number
}

export interface Rubric {
  dimensions: DimensionWeight[]
  knowledgePoints?: string[]
}

export interface Task {
  id: number
  title: string
  clazzId: number
  clazzName: string | null
  /** 指定小组 id；为空表示发给全班 */
  groupId: number | null
  groupName: string | null
  subject: string
  stage: string
  textbookVersion: string | null
  mode: string
  durationMinutes: number
  deadline: string | null
  rubric: Rubric | null
  status: string
  createdBy: number
  creatorName: string | null
  createdAt: string
  myTrialId: number | null
  trialCount: number
}

export interface TaskSaveRequest {
  title: string
  clazzId: number
  subject: string
  stage: string
  textbookVersion?: string | null
  mode: string
  durationMinutes: number
  deadline?: string | null
  /** 仅发给指定小组；null / 不传表示发给全班 */
  groupId?: number | null
  rubric: Rubric
}

export async function listTasks(params: {
  keyword?: string
  clazzId?: number
  status?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Task>> {
  const response = await http.get<ApiResult<PageResult<Task>>>('/tasks', { params })
  return response.data.data
}

export async function getTask(id: number): Promise<Task> {
  const response = await http.get<ApiResult<Task>>(`/tasks/${id}`)
  return response.data.data
}

export async function createTask(payload: TaskSaveRequest): Promise<number> {
  const response = await http.post<ApiResult<number>>('/tasks', payload)
  return response.data.data
}

export async function updateTask(id: number, payload: TaskSaveRequest): Promise<void> {
  await http.put<ApiResult<null>>(`/tasks/${id}`, payload)
}

export async function closeTask(id: number): Promise<void> {
  await http.post<ApiResult<null>>(`/tasks/${id}/close`)
}

export async function deleteTask(id: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/tasks/${id}`)
}
