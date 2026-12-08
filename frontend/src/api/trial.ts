import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

export interface Trial {
  id: number
  taskId: number
  taskTitle: string | null
  studentId: number
  studentName: string | null
  status: string
  durationActual: number | null
  totalScore: number | null
  reviewCount: number
  latestReviewScore: number | null
  reviewAvgScore: number | null
  createdAt: string
}

export interface DimensionScore {
  key: string
  name: string
  score: number
  weight: number
}

export interface IssueItem {
  dimension: string
  level: 'INFO' | 'WARN' | 'ERROR'
  title: string
  detail: string
  suggestion: string
}

export interface Report {
  id: number
  trialId: number
  taskId: number
  taskTitle: string
  studentId: number
  studentName: string
  totalScore: number
  dimensions: DimensionScore[]
  issues: IssueItem[]
  evaluatorType: string
  createdAt: string
  audioUrl?: string | null
  videoUrl?: string | null
  asrTranscript?: string | null
  asrCer?: number | null
}

export interface TrialDetail {
  trial: Trial
  report: Report | null
}

export interface TrialSubmitRequest {
  taskId: number
  scriptText: string
  durationActual?: number | null
  stageTimes?: Record<string, number> | null
  selfAssessment?: Record<string, number> | null
}

export async function submitTrial(payload: TrialSubmitRequest): Promise<Report> {
  const response = await http.post<ApiResult<Report>>('/trials', payload)
  return response.data.data
}

export async function listTrials(params: {
  taskId?: number
  status?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Trial>> {
  const response = await http.get<ApiResult<PageResult<Trial>>>('/trials', { params })
  return response.data.data
}

export async function getTrial(id: number): Promise<TrialDetail> {
  const response = await http.get<ApiResult<TrialDetail>>(`/trials/${id}`)
  return response.data.data
}

export async function getReport(trialId: number): Promise<Report> {
  const response = await http.get<ApiResult<Report>>(`/reports/${trialId}`)
  return response.data.data
}

/** 上传试讲音视频（音频为 WAV 时会同步 ASR 并重新评测） */
export async function uploadTrialMedia(
  trialId: number,
  kind: 'audio' | 'video',
  file: File,
): Promise<Report> {
  const form = new FormData()
  form.append('kind', kind)
  form.append('file', file)
  const response = await http.post<ApiResult<Report>>(`/trials/${trialId}/media`, form, {
    // ASR 转写可能较慢，单独放宽超时
    timeout: 120000,
  })
  return response.data.data
}

/** 以 blob 方式拉取音视频（携带 JWT），供 <audio>/<video> 回放 */
export async function fetchTrialMedia(
  trialId: number,
  kind: 'audio' | 'video',
): Promise<Blob> {
  const response = await http.get(`/trials/${trialId}/media/${kind}`, {
    responseType: 'blob',
    timeout: 120000,
  })
  return response.data as Blob
}
