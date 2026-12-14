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
  /** 是否已上传音频/视频；详情接口新增，列表接口可能暂未返回 */
  audioAvailable?: boolean
  videoAvailable?: boolean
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

/** 课堂讲解实时评测摘要（写回 media_analysis_json.liveEvaluation） */
export interface LiveEvaluationSummary {
  sessionId?: number
  transcript?: string | null
  speechScore?: number | null
  postureScore?: number | null
  totalScore?: number | null
  cer?: number | null
  charsPerMinute?: number
  charCount?: number
  audioSeconds?: number
  fillerCount?: number
  issues?: string[]
  posture?: {
    evaluated?: boolean
    upright?: number | null
    walking?: number | null
    gesture?: number | null
    facing?: number | null
    score?: number | null
    findings?: string[]
    frameCount?: number
  } | null
  finishedAt?: string
}

/** 虚拟课堂行为统计摘要（写回 media_analysis_json.classroomBehavior） */
export interface ClassroomBehaviorSummary {
  sessionCount?: number
  eventCount?: number
  focusCount?: number
  focusRate?: number
  interactionCount?: number
  distractCount?: number
  whisperCount?: number
  behaviorCounts?: Record<string, number>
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
  asrNote?: string | null
  liveEvaluation?: LiveEvaluationSummary | null
  classroomBehavior?: ClassroomBehaviorSummary | null
}

export interface TrialDetail {
  trial: Trial
  report: Report | null
  /** 后端可能尚未返回该字段，读取时按 false 兜底 */
  audioAvailable?: boolean
  videoAvailable?: boolean
}

export type TrialMediaKind = 'audio' | 'video'

/** 试讲音视频元信息（POST /trials/{id}/media 返回） */
export interface TrialMedia {
  trialId: number
  kind: TrialMediaKind
  fileName: string
  sizeBytes: number
  url: string
}

/** 试讲直播 / 观摩信息（题目需求 3.3） */
export interface LiveStream {
  trialId: number
  /** false 表示当前环境未部署 SRS/HLS 流媒体，前端走文字观摩兜底 */
  available: boolean
  /** 教师端 HLS 观看地址，未部署时为 null */
  hlsUrl: string | null
  /** 学生本人推流地址（仅本人可见），未部署或非本人时为 null */
  rtmpPushUrl: string | null
  /** 面向用户的说明（未部署时为兜底提示） */
  note: string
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

/**
 * 查询试讲的直播 / 观摩信息。
 * 直播属于可选增强能力：接口 404/403 或网络失败时不弹全局错误提示，由页面静默降级。
 */
export async function getTrialLive(trialId: number): Promise<LiveStream> {
  const response = await http.get<ApiResult<LiveStream>>(`/trials/${trialId}/live`, {
    silent: true,
  })
  return response.data.data
}

/** 音视频上传/下载与重评测可能远超普通接口耗时，单独放宽超时 */
const MEDIA_TIMEOUT = 5 * 60 * 1000

/** 上传试讲音频或视频（multipart，字段名 file；kind 走 query 参数） */
export async function uploadTrialMedia(
  trialId: number,
  kind: TrialMediaKind,
  file: File,
): Promise<TrialMedia> {
  const formData = new FormData()
  formData.append('file', file)
  const response = await http.post<ApiResult<TrialMedia>>(`/trials/${trialId}/media`, formData, {
    params: { kind },
    timeout: MEDIA_TIMEOUT,
  })
  return response.data.data
}

/**
 * 以二进制方式拉取试讲音视频。
 * 该接口需要 Authorization 头，因此不能把 URL 直接交给媒体元素，必须转成 blob URL 再播放。
 */
export async function fetchTrialMediaBlob(
  trialId: number,
  kind: TrialMediaKind,
): Promise<Blob> {
  const response = await http.get<Blob>(`/trials/${trialId}/media/${kind}`, {
    responseType: 'blob',
    timeout: MEDIA_TIMEOUT,
  })
  return response.data
}

/** 将已上传的音视频纳入评测并重新生成报告（仅试讲本人或管理员） */
export async function reEvaluateTrial(trialId: number): Promise<Report> {
  const response = await http.post<ApiResult<Report>>(`/trials/${trialId}/re-evaluate`, null, {
    timeout: MEDIA_TIMEOUT,
  })
  return response.data.data
}
