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
