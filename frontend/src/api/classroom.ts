import http, { type ApiResult } from './http'

export interface ClassroomSession {
  id: number
  trialId: number
  taskId: number | null
  taskTitle: string | null
  studentId: number | null
  studentName: string | null
  studentCount: number
  mode: string
  status: 'RUNNING' | 'ENDED'
  startedAt: string
  endedAt: string | null
  eventCount: number
}

export interface ClassroomEvent {
  id: number
  sessionId: number
  studentNo: number
  behavior: string
  occurredAt: string
  payload: { content?: string } | null
}

export interface ClassroomCreateRequest {
  trialId: number
  studentCount: number
  mode: string
}

export async function createClassroom(
  payload: ClassroomCreateRequest,
): Promise<ClassroomSession> {
  const response = await http.post<ApiResult<ClassroomSession>>('/classrooms', payload)
  return response.data.data
}

export async function getClassroom(id: number): Promise<ClassroomSession> {
  const response = await http.get<ApiResult<ClassroomSession>>(`/classrooms/${id}`)
  return response.data.data
}

export async function listClassroomEvents(id: number): Promise<ClassroomEvent[]> {
  const response = await http.get<ApiResult<ClassroomEvent[]>>(`/classrooms/${id}/events`)
  return response.data.data
}

export async function endClassroom(id: number): Promise<ClassroomSession> {
  const response = await http.post<ApiResult<ClassroomSession>>(`/classrooms/${id}/end`)
  return response.data.data
}

export function classroomWebSocketUrl(sessionId: number, token: string): string {
  const base =
    (import.meta.env.VITE_WS_BASE as string | undefined) ||
    `${window.location.protocol === 'https:' ? 'wss' : 'ws'}://${window.location.hostname}:8080`
  return `${base}/ws/classroom?sessionId=${sessionId}&token=${encodeURIComponent(token)}`
}
