import http, { type ApiResult } from './http'

/** 字典项：value 为业务值，label 为中文标签 */
export interface DictItem {
  value: string
  label: string
  sortNo: number
}

/** 字典类型 */
export interface DictType {
  dictType: string
  dictName: string
  remark?: string
}

/** 某本字典的启用项 */
export async function listDictItems(dictType: string): Promise<DictItem[]> {
  const response = await http.get<ApiResult<DictItem[]>>(`/dicts/${dictType}`)
  return response.data.data
}

/** 全部字典类型 */
export async function listDictTypes(): Promise<DictType[]> {
  const response = await http.get<ApiResult<DictType[]>>('/dicts')
  return response.data.data
}

/** 把字典项转成 value → label 的映射，便于表格渲染 */
export function toLabelMap(items: DictItem[]): Record<string, string> {
  return Object.fromEntries(items.map((item) => [item.value, item.label]))
}

/* ---------------- 字典管理（后台维护） ---------------- */

/** 后台字典项：含停用项，enabled 1 启用 / 0 停用 */
export interface DictItemManage extends DictItem {
  id: number
  enabled: number
}

/** 字典类型的新增 / 编辑请求体 */
export interface DictTypeSaveRequest {
  dictType: string
  dictName: string
  remark?: string
}

/** 字典项的新增 / 编辑请求体，itemValue 同时作为路径参数 */
export interface DictItemSaveRequest {
  itemValue: string
  itemLabel: string
  sortNo: number
  enabled: number
}

/** 后台：某字典的全部字典项（含停用），需 dict:read */
export async function listDictManageItems(dictType: string): Promise<DictItemManage[]> {
  const response = await http.get<ApiResult<DictItemManage[]>>(`/dicts/${dictType}/items`)
  return response.data.data ?? []
}

/** 后台：新增字典类型，需 dict:manage */
export async function createDictType(payload: DictTypeSaveRequest): Promise<void> {
  await http.post<ApiResult<null>>('/dicts', payload)
}

/** 后台：编辑字典类型，需 dict:manage */
export async function updateDictType(
  dictType: string,
  payload: DictTypeSaveRequest,
): Promise<void> {
  await http.put<ApiResult<null>>(`/dicts/${dictType}`, payload)
}

/** 后台：删除字典类型及其字典项，需 dict:manage */
export async function deleteDictType(dictType: string): Promise<void> {
  await http.delete<ApiResult<null>>(`/dicts/${dictType}`)
}

/** 后台：新增字典项，需 dict:manage */
export async function createDictItem(
  dictType: string,
  payload: DictItemSaveRequest,
): Promise<void> {
  await http.post<ApiResult<null>>(`/dicts/${dictType}/items`, payload)
}

/** 后台：编辑字典项，需 dict:manage */
export async function updateDictItem(
  dictType: string,
  itemValue: string,
  payload: DictItemSaveRequest,
): Promise<void> {
  await http.put<ApiResult<null>>(`/dicts/${dictType}/items/${itemValue}`, payload)
}

/** 后台：删除字典项，需 dict:manage */
export async function deleteDictItem(dictType: string, itemValue: string): Promise<void> {
  await http.delete<ApiResult<null>>(`/dicts/${dictType}/items/${itemValue}`)
}
