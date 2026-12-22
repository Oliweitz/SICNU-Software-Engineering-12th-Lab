/* 接口映射（小组训练）：
 * 均经 http.ts 发往 /api/v1；后端入口 ClazzGroupController → ClazzGroupServiceImpl。
 * - listClazzGroups / createClazzGroup / updateClazzGroup / deleteClazzGroup；
 * - listGroupStudents / addGroupStudents / removeGroupStudent；
 * - 班内小组可见性和成员操作权限由后端校验，前端只发请求和展示结果。
 */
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

/** 班级内的小组（分组训练） */
export interface GroupVO {
  id: number
  name: string
  memberCount: number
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

/* ---------------- 小组（分组训练） ---------------- */

/** 某班级的全部小组 */
export async function listClazzGroups(clazzId: number): Promise<GroupVO[]> {
  const response = await http.get<ApiResult<GroupVO[]>>(`/clazzes/${clazzId}/groups`)
  return response.data.data ?? []
}

/** 新建小组，返回新建的小组 id */
export async function createClazzGroup(clazzId: number, name: string): Promise<number> {
  const response = await http.post<ApiResult<number>>(`/clazzes/${clazzId}/groups`, { name })
  return response.data.data
}

/** 重命名小组 */
export async function updateClazzGroup(groupId: number, name: string): Promise<void> {
  await http.put<ApiResult<null>>(`/groups/${groupId}`, { name })
}

/** 删除小组（组内成员关系一并解除） */
export async function deleteClazzGroup(groupId: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/groups/${groupId}`)
}

/** 小组内学生（分页，字段与班级成员一致） */
export async function listGroupStudents(
  groupId: number,
  params: { keyword?: string; pageNum?: number; pageSize?: number },
): Promise<PageResult<ClazzMember>> {
  const response = await http.get<ApiResult<PageResult<ClazzMember>>>(
    `/groups/${groupId}/students`,
    { params },
  )
  return response.data.data
}

/** 向小组批量添加本班学生，已在组内的学生由后端自动跳过 */
export async function addGroupStudents(groupId: number, studentIds: number[]): Promise<void> {
  await http.post<ApiResult<null>>(`/groups/${groupId}/students`, { studentIds })
}

/** 将学生移出小组 */
export async function removeGroupStudent(groupId: number, studentId: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/groups/${groupId}/students/${studentId}`)
}
