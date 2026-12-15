import http, { type ApiResult } from './http'

export interface UserProfile {
  id: number
  username: string
  realName: string
  major: string | null
  grade: string | null
  phoneMasked: string | null
  emailMasked: string | null
  createdAt: string
}

export async function getProfile(): Promise<UserProfile> {
  const response = await http.get<ApiResult<UserProfile>>('/users/me')
  return response.data.data
}

export async function updateProfile(payload: {
  realName: string
  major: string | null
  grade: string | null
}): Promise<UserProfile> {
  const response = await http.put<ApiResult<UserProfile>>('/users/me', payload)
  return response.data.data
}

/* ---------------- 用户管理（后台维护） ---------------- */

/** 与后端 PageResult 对应 */
export interface PageResult<T> {
  total: number
  records: T[]
}

/** 后台用户列表记录，手机号与邮箱为脱敏值 */
export interface AdminUser {
  id: number
  username: string
  realName: string
  major: string | null
  grade: string | null
  phoneMasked: string | null
  emailMasked: string | null
  roles: string[]
  /** 是否已逻辑删除（仅在 includeDeleted=true 的列表中可能为 true） */
  deleted?: boolean | null
  createdAt: string
}

/** 新建用户请求体（phone / email 为空时传 null，后端按未绑定处理） */
export interface UserCreateRequest {
  username: string
  realName: string
  password: string
  major: string | null
  grade: string | null
  phone: string | null
  email: string | null
  roles: string[]
}

/** 编辑用户请求体（不含账号与密码；phone / email 传 null 表示解绑） */
export interface UserUpdateRequest {
  realName: string
  major: string | null
  grade: string | null
  phone: string | null
  email: string | null
}

/** 后台：分页查询用户，需 user:read；includeDeleted=true 时同时返回已删除账号 */
export async function listUsers(params: {
  keyword?: string
  pageNum?: number
  pageSize?: number
  includeDeleted?: boolean
}): Promise<PageResult<AdminUser>> {
  const response = await http.get<ApiResult<PageResult<AdminUser>>>('/users', { params })
  return response.data.data
}

/** 后台：新建用户，需 user:manage */
export async function createUser(payload: UserCreateRequest): Promise<void> {
  await http.post<ApiResult<null>>('/users', payload)
}

/** 后台：编辑用户基本信息，需 user:manage */
export async function updateUser(id: number, payload: UserUpdateRequest): Promise<void> {
  await http.put<ApiResult<null>>(`/users/${id}`, payload)
}

/** 后台：重置用户密码，需 user:manage */
export async function resetUserPassword(id: number, newPassword: string): Promise<void> {
  await http.put<ApiResult<null>>(`/users/${id}/password`, { newPassword })
}

/** 后台：整体替换用户角色，需 user:manage */
export async function updateUserRoles(id: number, roles: string[]): Promise<void> {
  await http.put<ApiResult<null>>(`/users/${id}/roles`, { roles })
}

/** 后台：删除用户，需 user:manage */
export async function deleteUser(id: number): Promise<void> {
  await http.delete<ApiResult<null>>(`/users/${id}`)
}

/** 后台：恢复已逻辑删除的用户，需 user:manage（角色关系按最小权限恢复为 STUDENT） */
export async function restoreUser(id: number): Promise<void> {
  await http.post<ApiResult<null>>(`/users/${id}/restore`)
}
