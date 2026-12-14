import http, { type ApiResult } from './http'

/** 单个课堂的 Flink 窗口统计（与后端 RealtimeSessionStat 对应） */
export interface RealtimeSessionStat {
  sessionId: number
  windowStart: string | null
  windowEnd: string | null
  eventCount: number
  focusRate: number
  interactionCount: number
  distractCount: number
}

/** 连续走神等实时告警 */
export interface RealtimeAlert {
  sessionId: number
  studentNo: number
  type: string
  count: number
  time: string
}

export interface RealtimeStats {
  sessions: RealtimeSessionStat[]
  alerts: RealtimeAlert[]
  updatedAt: string | null
}

/** 查询 Flink 输出的实时学情统计（仅后端 demo-kafka profile 下存在） */
export async function getRealtimeStats(): Promise<RealtimeStats> {
  const response = await http.get<ApiResult<RealtimeStats>>('/demo/realtime-stats', {
    silent: true,
  })
  return response.data.data
}

/** 演示用：向 Kafka 注入连续走神事件以触发 Flink 告警 */
export async function simulateDistract(
  sessionId: number,
  studentNo: number,
  count = 3,
): Promise<void> {
  await http.post('/demo/simulate-distract', null, {
    params: { sessionId, studentNo, count },
  })
}
