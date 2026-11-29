import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

export interface Review {
  id: number
  trialId: number
  taskId: number | null
  taskTitle: string | null
  studentId: number | null
  studentName: string | null
  teacherId: number
  teacherName: string | null
  score: number
  comment: string | null
  createdAt: string
}

export interface ReviewCreateRequest {
  trialId: number
  score: number
  comment?: string | null
}

export async function listReviews(params: {
  trialId?: number
  taskId?: number
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Review>> {
  const response = await http.get<ApiResult<PageResult<Review>>>('/reviews', { params })
  return response.data.data
}

export async function createReview(payload: ReviewCreateRequest): Promise<Review> {
  const response = await http.post<ApiResult<Review>>('/reviews', payload)
  return response.data.data
}
