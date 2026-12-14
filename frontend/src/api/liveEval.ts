import http, { type ApiResult } from './http'

/** 实时语音识别片段返回 + 累计语音指标 */
export interface LiveTranscript {
  sessionId: number
  segmentText: string
  transcript: string
  segments: number
  audioSeconds: number
  inferenceSeconds: number
  language: string
  charCount: number
  charsPerMinute: number
  fillerCount: number
  fillerCounts: Record<string, number>
  cer: number | null
  speechScore: number | null
}

/** 实时教姿教态指标 */
export interface LivePosture {
  evaluated: boolean
  upright: number | null
  walking: number | null
  gesture: number | null
  facing: number | null
  score: number | null
  findings: string[]
  frameCount: number
}

/** 课堂讲解评测汇总报告 */
export interface LiveReport {
  sessionId: number
  transcript: string
  speechScore: number | null
  postureScore: number | null
  totalScore: number | null
  cer: number | null
  charsPerMinute: number
  charCount: number
  audioSeconds: number
  fillerCount: number
  issues: string[]
  posture: LivePosture | null
  finishedAt: string
}

export interface PosePointPayload {
  x: number
  y: number
  score: number
}

export interface PoseFramePayload {
  timestampMs: number
  points: Record<string, PosePointPayload>
}

/** 课堂讲解实时评测历史记录 */
export interface LiveEvalRecord {
  id: number
  trialId: number | null
  transcript: string | null
  speechScore: number | null
  postureScore: number | null
  totalScore: number | null
  cer: number | null
  charsPerMinute: number
  charCount: number
  audioSeconds: number
  fillerCount: number
  issues: string[]
  posture: LivePosture | null
  finishedAt: string
}

export interface LiveEvalRecordPage {
  total: number
  records: LiveEvalRecord[]
}

export async function createLiveEvalSession(
  scriptText?: string,
  trialId?: number | null,
): Promise<number> {
  const response = await http.post<ApiResult<{ sessionId: number }>>('/live-eval/sessions', {
    scriptText: scriptText?.trim() || undefined,
    trialId: trialId ?? undefined,
  })
  return response.data.data.sessionId
}

export async function listLiveEvalRecords(
  pageNum = 1,
  pageSize = 10,
): Promise<LiveEvalRecordPage> {
  const response = await http.get<ApiResult<LiveEvalRecordPage>>('/live-eval/records', {
    params: { pageNum, pageSize },
  })
  return response.data.data
}

export async function transcribeLiveChunk(
  sessionId: number,
  wav: Blob,
  language = 'zh',
): Promise<LiveTranscript> {
  const form = new FormData()
  form.append('file', wav, `chunk-${Date.now()}.wav`)
  const response = await http.post<ApiResult<LiveTranscript>>(
    `/live-eval/sessions/${sessionId}/transcribe`,
    form,
    { params: { language }, timeout: 30000 },
  )
  return response.data.data
}

export async function submitLivePosture(
  sessionId: number,
  frames: PoseFramePayload[],
): Promise<LivePosture> {
  const response = await http.post<ApiResult<LivePosture>>(
    `/live-eval/sessions/${sessionId}/posture`,
    { frames },
    { timeout: 10000 },
  )
  return response.data.data
}

export async function finishLiveEval(sessionId: number): Promise<LiveReport> {
  const response = await http.post<ApiResult<LiveReport>>(`/live-eval/sessions/${sessionId}/finish`)
  return response.data.data
}
