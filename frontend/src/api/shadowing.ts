import http, { type ApiResult } from './http'
import type { PageResult, SentenceFeedback } from './trial'

/** 音量指标摘要（跟读训练） */
export interface ShadowingVolume {
  averageDb?: number
  stabilityDb?: number
  silenceRatio?: number
  clippingRatio?: number
  score?: number
}

/** 语调 / 音高指标摘要（跟读训练） */
export interface ShadowingIntonation {
  meanHz?: number
  pitchRangeSemitones?: number
  pitchStdSemitones?: number
  voicedRatio?: number
  score?: number
}

/** 跟读训练评测结果（题目需求 7.1） */
export interface ShadowingResult {
  id: number
  referenceText: string
  transcript: string | null
  cer: number | null
  pronunciationScore: number | null
  volumeScore: number | null
  intonationScore: number | null
  fluencyScore: number | null
  totalScore: number
  charCount: number
  charsPerMinute: number
  audioSeconds: number
  sentenceFeedbacks: SentenceFeedback[]
  volume: ShadowingVolume | null
  intonation: ShadowingIntonation | null
  issues: string[]
  suggestions: string[]
  createdAt: string
}

/** 上传 WAV + 跟读原文进行跟读训练评测 */
export async function evaluateShadowing(
  wav: Blob,
  referenceText: string,
): Promise<ShadowingResult> {
  const form = new FormData()
  form.append('file', wav, `shadowing-${Date.now()}.wav`)
  form.append('referenceText', referenceText)
  const response = await http.post<ApiResult<ShadowingResult>>('/shadowing/evaluate', form, {
    timeout: 60000,
  })
  return response.data.data
}

/** 当前用户的跟读训练历史（分页，按时间倒序） */
export async function listShadowingRecords(
  pageNum = 1,
  pageSize = 10,
): Promise<PageResult<ShadowingResult>> {
  const response = await http.get<ApiResult<PageResult<ShadowingResult>>>('/shadowing/records', {
    params: { pageNum, pageSize },
  })
  return response.data.data
}
