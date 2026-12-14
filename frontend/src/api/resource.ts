import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

export interface Resource {
  id: number
  type: string
  subject: string
  title: string
  content: string | null
  filePath: string | null
  createdAt: string
  updatedAt: string
}

export interface Question {
  id: number
  subject: string
  stage: string
  type: string
  content: string
  answerHint: string | null
  createdAt: string
}

export interface ResourceSaveRequest {
  type: string
  subject: string
  title: string
  content?: string | null
  filePath?: string | null
}

export interface QuestionSaveRequest {
  subject: string
  stage: string
  type: string
  content: string
  answerHint?: string | null
}

export async function listResources(params: {
  type?: string
  subject?: string
  keyword?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Resource>> {
  const response = await http.get<ApiResult<PageResult<Resource>>>('/resources', { params })
  return response.data.data
}

export async function createResource(payload: ResourceSaveRequest): Promise<number> {
  const response = await http.post<ApiResult<number>>('/resources', payload)
  return response.data.data
}

export async function updateResource(id: number, payload: ResourceSaveRequest): Promise<void> {
  await http.put<ApiResult<null>>(`/resources/${id}`, payload)
}

export async function deleteResource(id: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/resources/${id}`)
}

/** 上传 / 覆盖资源附件（管理员） */
export async function uploadResourceFile(id: number, file: File): Promise<Resource> {
  const form = new FormData()
  form.append('file', file)
  const response = await http.post<ApiResult<Resource>>(`/resources/${id}/file`, form, {
    timeout: 120000,
  })
  return response.data.data
}

/** 带令牌拉取资源附件 blob（下载用） */
export async function fetchResourceFileBlob(id: number): Promise<Blob> {
  const response = await http.get<Blob>(`/resources/${id}/file`, {
    responseType: 'blob',
    timeout: 120000,
  })
  return response.data
}

export async function listQuestions(params: {
  subject?: string
  stage?: string
  type?: string
  keyword?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Question>> {
  const response = await http.get<ApiResult<PageResult<Question>>>('/question-bank', { params })
  return response.data.data
}

export async function createQuestion(payload: QuestionSaveRequest): Promise<number> {
  const response = await http.post<ApiResult<number>>('/question-bank', payload)
  return response.data.data
}

export async function updateQuestion(id: number, payload: QuestionSaveRequest): Promise<void> {
  await http.put<ApiResult<null>>(`/question-bank/${id}`, payload)
}

export async function deleteQuestion(id: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/question-bank/${id}`)
}
