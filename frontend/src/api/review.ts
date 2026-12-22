/* 接口映射（教师语音点评）：
 * - listReviews / createReview；uploadReviewAudio（multipart，字段名 file）；
 * - fetchReviewAudioBlob：用 responseType=blob 读取音频，供页面生成 object URL 播放；
 * - 后端入口 ReviewController；音频接口需要 Authorization 并支持 Range。
 */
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
  /** 板书字迹评分（0~100，教师未单独评分时为 null） */
  boardScore?: number | null
  /** 板书字迹评语 */
  boardComment?: string | null
  /** 是否附有教师语音点评 */
  hasAudio?: boolean
  /** 语音播放地址（形如 /api/v1/reviews/12/audio，需带 Authorization 头，不能直接作为 audio src） */
  audioUrl?: string | null
  createdAt: string
}

export interface ReviewCreateRequest {
  trialId: number
  score: number
  comment?: string | null
  /** 板书字迹评分（可留空表示本次不单独评分） */
  boardScore?: number | null
  /** 板书字迹评语（可留空） */
  boardComment?: string | null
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

/** 上传 / 覆盖教师语音点评（multipart，字段名 file；后端限制 20MB 与音频扩展名） */
export async function uploadReviewAudio(reviewId: number, file: File): Promise<Review> {
  const form = new FormData()
  form.append('file', file)
  const response = await http.post<ApiResult<Review>>(`/reviews/${reviewId}/audio`, form, {
    // 音频最大 20MB，适当放宽上传超时
    timeout: 300000,
  })
  return response.data.data
}

/**
 * 拉取语音点评音频流。
 *
 * 接口需要 Authorization 头，因此只能走 axios 以 blob 方式取回，
 * 再由页面 URL.createObjectURL 生成可播放地址（不能直接写进 audio 的 src）。
 */
export async function fetchReviewAudioBlob(reviewId: number): Promise<Blob> {
  const response = await http.get(`/reviews/${reviewId}/audio`, {
    responseType: 'blob',
    timeout: 120000,
  })
  return response.data as Blob
}
