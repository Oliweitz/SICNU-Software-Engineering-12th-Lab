import http, { type ApiResult } from './http'

export interface PageResult<T> {
  total: number
  records: T[]
}

export interface Certificate {
  id: number
  studentId: number
  studentName: string
  taskId: number
  taskTitle: string
  type: string
  issuedAt: string
}

export async function listCertificates(params: {
  type?: string
  taskId?: number
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<Certificate>> {
  const response = await http.get<ApiResult<PageResult<Certificate>>>('/certs', { params })
  return response.data.data
}

export async function downloadCertificate(id: number): Promise<Blob> {
  const response = await http.get(`/certs/${id}/download`, { responseType: 'blob' })
  return response.data as Blob
}
