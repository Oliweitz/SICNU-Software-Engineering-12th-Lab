import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

export interface Clazz {
  id: number
  name: string
  course: string
  teacherId: number
  teacherName: string | null
  studentCount: number
  createdAt: string
}

export interface ClazzMember {
  studentId: number
  username: string
  realName: string
  major: string | null
  grade: string | null
  joinedAt: string
}

export interface StudentOption {
  id: number
  username: string
  realName: string
  major: string | null
  grade: string | null
}

export interface ClazzSaveRequest {
  name: string
  course: string
  teacherId?: number | null
}

export async function listClazzes(params: {
  keyword?: string
  course?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Clazz>> {
  const response = await http.get<ApiResult<PageResult<Clazz>>>('/clazzes', { params })
  return response.data.data
}

export async function getClazz(id: number): Promise<Clazz> {
  const response = await http.get<ApiResult<Clazz>>(`/clazzes/${id}`)
  return response.data.data
}

export async function createClazz(payload: ClazzSaveRequest): Promise<number> {
  const response = await http.post<ApiResult<number>>('/clazzes', payload)
  return response.data.data
}

export async function updateClazz(id: number, payload: ClazzSaveRequest): Promise<void> {
  await http.put<ApiResult<null>>(`/clazzes/${id}`, payload)
}

export async function deleteClazz(id: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/clazzes/${id}`)
}

export async function listClazzMembers(
  id: number,
  params: { keyword?: string; pageNum?: number; pageSize?: number },
): Promise<PageResult<ClazzMember>> {
  const response = await http.get<ApiResult<PageResult<ClazzMember>>>(`/clazzes/${id}/students`, {
    params,
  })
  return response.data.data
}

export async function addClazzMembers(id: number, studentIds: number[]): Promise<void> {
  await http.post<ApiResult<null>>(`/clazzes/${id}/students`, { studentIds })
}

export async function removeClazzMember(id: number, studentId: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/clazzes/${id}/students/${studentId}`)
}

export async function searchStudents(keyword?: string): Promise<StudentOption[]> {
  const response = await http.get<ApiResult<StudentOption[]>>('/clazzes/student-candidates', {
    params: { keyword },
  })
  return response.data.data
}
