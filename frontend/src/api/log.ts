import http, { type ApiResult } from './http'

/** 与后端 PageResult 对应 */
export interface PageResult<T> {
  total: number
  records: T[]
}

/** 日志类型（字典 log_type） */
export type LogType = 'OPERATION' | 'LOGIN' | 'EXCEPTION' | 'SYSTEM'

/** 日志级别（字典 log_level） */
export type LogLevel = 'INFO' | 'WARN' | 'ERROR'

/** 一行系统日志 */
export interface SystemLog {
  id: number
  logType: LogType
  logLevel: LogLevel
  module: string | null
  action: string | null
  traceId: string | null
  instanceId: string | null
  userId: number | null
  username: string | null
  ip: string | null
  method: string | null
  uri: string | null
  params: string | null
  httpStatus: number | null
  resultCode: number | null
  success: boolean
  durationMs: number | null
  errorMessage: string | null
  userAgent: string | null
  createdAt: string
}

/** 日志中心统计卡片 */
export interface LogSummary {
  total: number
  today: number
  error24h: number
  loginFail24h: number
  operation24h: number
}

/** 单个接口的耗时统计 */
export interface SlowEndpoint {
  uri: string
  requestCount: number
  avgMs: number | null
  maxMs: number | null
  p95: number | null
  p99: number | null
}

/** 慢接口统计（近 N 小时） */
export interface SlowApiStats {
  hours: number
  totalRequests: number
  avgMs: number | null
  maxMs: number | null
  p50: number | null
  p95: number | null
  p99: number | null
  endpoints: SlowEndpoint[]
}

export interface LogQueryParams {
  logType?: string
  logLevel?: string
  module?: string
  keyword?: string
  username?: string
  instanceId?: string
  success?: boolean
  startTime?: string
  endTime?: string
  pageNum?: number
  pageSize?: number
}

/** 管理员：分页查询系统日志 */
export async function listLogs(params: LogQueryParams): Promise<PageResult<SystemLog>> {
  const response = await http.get<ApiResult<PageResult<SystemLog>>>('/logs', { params })
  return response.data.data
}

/** 管理员：日志详情 */
export async function getLogDetail(id: number): Promise<SystemLog> {
  const response = await http.get<ApiResult<SystemLog>>(`/logs/${id}`)
  return response.data.data
}

/** 管理员：日志统计卡片 */
export async function getLogSummary(): Promise<LogSummary> {
  const response = await http.get<ApiResult<LogSummary>>('/logs/summary')
  return response.data.data
}

/** 管理员：慢接口统计（近 N 小时 P50/P95/P99 与最慢接口 TopN） */
export async function getSlowApiStats(hours = 24, top = 10): Promise<SlowApiStats> {
  const response = await http.get<ApiResult<SlowApiStats>>('/logs/slow-stats', {
    params: { hours, top },
  })
  return response.data.data
}

/** 管理员：按当前筛选条件导出 Excel（最多 10000 条） */
export async function exportLogs(params: LogQueryParams): Promise<Blob> {
  const response = await http.get('/logs/export', {
    params,
    responseType: 'blob',
  })
  return response.data as Blob
}
