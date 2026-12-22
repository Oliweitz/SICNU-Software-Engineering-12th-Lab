/* 接口映射（试讲与评测）：
 * - submitTrial / listTrials / getTrial / getReport；
 * - uploadTrialMedia（multipart，kind 在 query）/ fetchTrialMediaBlob（带 Authorization 的 Blob）；
 * - startAsrTask / getAsrTask：异步语音识别任务；fetchLiveRecordingBlob：直播录制回放；
 * - submitPostureFrames：浏览器姿态关键点上报；reEvaluateTrial：同步重评测（视频/板书）；
 * - MEDIA_TIMEOUT 单独放宽媒体上传、下载与重评测，避免 Axios 全局超时先打断。
 */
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

/** 逐句建议（含示范话术，前端可用语音合成朗读） */
export interface SentenceFeedback {
  index: number
  stage: string
  text: string
  level: 'INFO' | 'WARN' | 'ERROR'
  issue: string
  suggestion: string
  demoText: string
}

/** 板书截图客观指标（media_analysis_json.board） */
export interface BoardAnalysis {
  sharpness?: number
  inkRatio?: number
  alignment?: number
  bands?: number
  sharpScore?: number
  inkScore?: number
  alignScore?: number
  score?: number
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

/** 音量客观分析摘要（写回 media_analysis_json.volume） */
export interface VolumeSummary {
  /** 有效人声的平均响度（dBFS，负数） */
  averageDb?: number
  /** 响度标准差（dB），越小越稳定 */
  stabilityDb?: number
  /** 静音帧占比（0~1） */
  silenceRatio?: number
  /** 削波采样占比（0~1） */
  clippingRatio?: number
  /** 音量分（0~100） */
  score?: number
}

/** 教姿教态客观分析摘要（写回 media_analysis_json.posture，视频姿态分析后出现） */
export interface PostureSummary {
  upright?: number | null
  walking?: number | null
  gesture?: number | null
  facing?: number | null
  frames?: number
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
  boardUrl?: string | null
  sentenceFeedbacks?: SentenceFeedback[] | null
  boardAnalysis?: BoardAnalysis | null
  asrTranscript?: string | null
  asrCer?: number | null
  asrNote?: string | null
  volume?: VolumeSummary | null
  posture?: PostureSummary | null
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

export type TrialMediaKind = 'audio' | 'video' | 'board'

export type AsrTaskStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED'

/** 当前音频的最近一次 ASR 异步任务 */
export interface AsrTask {
  id: number
  trialId: number
  status: AsrTaskStatus
  transcriptText?: string | null
  audioSeconds?: number | null
  inferenceSeconds?: number | null
  language?: string | null
  errorMessage?: string | null
  reportRefreshed: boolean
  attempts: number
  createdAt: string
  startedAt?: string | null
  finishedAt?: string | null
}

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
  /** 学生本人推流地址（带临时令牌，仅本人可见），未部署或非本人时为 null */
  rtmpPushUrl: string | null
  /** 浏览器 WHIP 一键开播推流地址（WebRTC，带临时令牌，仅本人可见） */
  whipUrl?: string | null
  /** 观看页地址（/watch/index.html?stream=trial-{id}；公网前缀未配置时为 HLS 同源地址） */
  watchUrl?: string | null
  /** 面向用户的说明（未部署时为兜底提示） */
  note: string
  /** 当前是否有活跃直播流（SRS API 查询结果） */
  streaming?: boolean
  /** 直播录制回放地址（SRS DVR 归档后可播，无归档时为 null） */
  recordingUrl?: string | null
}

/** 浏览器提取的一帧姿态关键点（与后端 PostureFramesRequest 对应） */
export interface PostureFramePayload {
  timestampMs: number
  points: Record<string, { x: number; y: number; score: number }>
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
 * 带上传进度的试讲音视频上传。
 *
 * axios 的 onUploadProgress 在浏览器端依赖 XHR，但项目里没有暴露进度回调，
 * 因此这里直接用 XMLHttpRequest 实现，行为与 uploadTrialMedia 保持一致：
 * - 路径 / 方法与 axios 实例共用 http.defaults.baseURL（/api/v1）；
 * - 自带 Authorization: Bearer <token>（与 http 请求拦截器同一份 localStorage）；
 * - 响应按 { code, message, data } 解包，code !== 0 视为失败；
 * - 支持 AbortSignal 取消上传（浏览器端录制可能产生上百 MB 文件，必须可取消）。
 */
export function uploadTrialMediaWithProgress(
  trialId: number,
  kind: TrialMediaKind,
  file: File,
  onProgress?: (percent: number) => void,
  signal?: AbortSignal,
): Promise<TrialMedia> {
  const baseURL = http.defaults.baseURL ?? ''
  return new Promise<TrialMedia>((resolve, reject) => {
    if (signal?.aborted) {
      reject(new Error('已取消上传'))
      return
    }
    const xhr = new XMLHttpRequest()
    xhr.open('POST', `${baseURL}/trials/${trialId}/media?kind=${encodeURIComponent(kind)}`)
    const token = localStorage.getItem('auth_token')
    if (token) {
      xhr.setRequestHeader('Authorization', `Bearer ${token}`)
    }
    xhr.responseType = 'text'

    const onAbort = () => xhr.abort()
    signal?.addEventListener('abort', onAbort, { once: true })
    const cleanup = () => signal?.removeEventListener('abort', onAbort)

    // 上传进度最多推到 99%，服务端落盘成功后再置 100%（100% 留给 onload）
    xhr.upload.onprogress = (event) => {
      if (!onProgress || !event.lengthComputable || event.total <= 0) return
      onProgress(Math.min(99, Math.round((event.loaded / event.total) * 100)))
    }

    xhr.onload = () => {
      cleanup()
      if (xhr.status === 401) {
        reject(new Error('登录已过期，请重新登录后再上传'))
        return
      }
      let body: ApiResult<TrialMedia> | null
      try {
        body = JSON.parse(xhr.responseText) as ApiResult<TrialMedia>
      } catch {
        body = null
      }
      if (!body) {
        reject(
          new Error(
            xhr.status >= 200 && xhr.status < 300
              ? '服务端返回格式异常，上传结果未知'
              : `上传失败（HTTP ${xhr.status}）`,
          ),
        )
        return
      }
      if (body.code !== 0) {
        reject(new Error(body.message || '上传失败'))
        return
      }
      onProgress?.(100)
      resolve(body.data)
    }
    xhr.onerror = () => {
      cleanup()
      reject(new Error('网络异常，上传失败'))
    }
    xhr.onabort = () => {
      cleanup()
      reject(new Error('已取消上传'))
    }
    xhr.ontimeout = () => {
      cleanup()
      reject(new Error('上传超时，请重试'))
    }

    const formData = new FormData()
    formData.append('file', file)
    xhr.send(formData)
  })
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

/** 为当前音频创建 ASR 任务；等待中、执行中或已成功的相同任务会幂等复用。 */
export async function startAsrTask(trialId: number): Promise<AsrTask> {
  const response = await http.post<ApiResult<AsrTask>>(`/trials/${trialId}/asr-task`)
  return response.data.data
}

/** 查询当前音频的最新 ASR 任务；尚未创建时 data 为 null。 */
export async function getAsrTask(trialId: number): Promise<AsrTask | null> {
  const response = await http.get<ApiResult<AsrTask | null>>(`/trials/${trialId}/asr-task`, {
    silent: true,
  })
  return response.data.data
}

/** 以二进制方式拉取直播录制回放（鉴权接口，不能直接作为 video src） */
export async function fetchLiveRecordingBlob(trialId: number): Promise<Blob> {
  const response = await http.get<Blob>(`/trials/${trialId}/live-recording`, {
    responseType: 'blob',
    timeout: MEDIA_TIMEOUT,
  })
  return response.data
}

/**
 * 上报浏览器提取的视频姿态关键点帧并重新评测（教姿教态客观分析，仅试讲本人或管理员）。
 * 后端落库 trial.pose_frames_json 后由 PostureEvaluator 计算直立度 / 走动 / 手势 / 朝向。
 */
export async function submitPostureFrames(
  trialId: number,
  frames: PostureFramePayload[],
): Promise<Report> {
  const response = await http.post<ApiResult<Report>>(
    `/trials/${trialId}/posture-frames`,
    { frames },
    { timeout: MEDIA_TIMEOUT },
  )
  return response.data.data
}
