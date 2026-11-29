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
