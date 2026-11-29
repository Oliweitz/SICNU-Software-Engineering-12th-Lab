import http, { type ApiResult } from './http'

/** 与后端 PageResult 对应 */
export interface PageResult<T> {
  total: number
  records: T[]
}

/** 用户级权限覆盖效果（字典 user_perm_effect） */
export type PermissionEffect = 'GRANT' | 'DENY'

/** 管理员用户列表的授权摘要 */
export interface UserPermissionSummary {
  userId: number
  username: string
  realName: string
  roles: string[]
  rolePermissionCount: number
  permissionCount: number
  grantCount: number
  denyCount: number
}

/** 单条权限点的授权明细 */
export interface UserPermissionItem {
  id: number
  permCode: string
  permName: string
  module: string
  permType: string
  sortNo: number
  /** 角色基线是否已授予 */
  roleGranted: boolean
  /** 用户级覆盖：GRANT / DENY / null（继承角色） */
  effect: PermissionEffect | null
  /** 最终是否生效 */
  effective: boolean
}

/** 某用户的完整权限视图 */
export interface UserPermissionDetail {
  userId: number
  username: string
  realName: string
  roles: string[]
  rolePermissionCount: number
  permissionCount: number
  grantCount: number
  denyCount: number
  permissions: UserPermissionItem[]
}

export interface UserPermissionOverride {
  permissionId: number
  effect: PermissionEffect
}

/** 管理员：分页查询用户及授权摘要 */
export async function listUserAuthorities(params: {
  keyword?: string
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<UserPermissionSummary>> {
  const response = await http.get<ApiResult<PageResult<UserPermissionSummary>>>('/rbac/users', {
    params,
  })
  return response.data.data
}

/** 管理员：某用户逐权限点授权详情 */
export async function getUserPermissions(userId: number): Promise<UserPermissionDetail> {
  const response = await http.get<ApiResult<UserPermissionDetail>>(
    `/rbac/users/${userId}/permissions`,
  )
  return response.data.data
}

/** 管理员：整体替换某用户的权限覆盖（空数组 = 清空覆盖、恢复继承角色） */
export async function updateUserPermissions(
  userId: number,
  overrides: UserPermissionOverride[],
): Promise<void> {
  await http.put<ApiResult<null>>(`/rbac/users/${userId}/permissions`, { overrides })
}
