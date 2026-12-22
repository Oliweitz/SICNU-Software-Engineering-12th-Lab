/* 接口映射（统计）：
 * - getClassStats / getStudentStats / getGlobalStats / exportClassScores（Blob）；
 * - 薄弱项与推荐题由 StatsServiceImpl 生成，前端直接展示 weakDimensions / recommendedQuestions；
 * - 学生个人统计只能看自己，数据范围由后端 ensureStudentAccess 校验。
 */
import http, { type ApiResult } from './http'

export interface DimensionAvg {
  key: string
  name: string
  avgScore: number
}

export interface LeaderboardItem {
  rank: number
  studentId: number
  username: string
  studentName: string
  trialCount: number
  avgScore: number
  bestScore: number
  latestScore: number
  passRate: number
}

export interface ClassStats {
  clazzId: number
  clazzName: string
  teacherName: string | null
  studentCount: number
  taskCount: number
  trialCount: number
  evaluatedCount: number
  avgScore: number
  passRate: number
  excellentRate: number
  reviewCount: number
  reviewAvgScore: number
  dimensions: DimensionAvg[]
  leaderboard: LeaderboardItem[]
}

export interface ProgressPoint {
  trialId: number
  taskId: number
  taskTitle: string | null
  score: number
  createdAt: string
}

export interface WeakDimension {
  key: string
  name: string
  avgScore: number
  reason: string
}

export interface RecommendedQuestion {
  id: number
  subject: string
  stage: string
  type: string
  content: string
  reason: string
}

export interface StudentStats {
  studentId: number
  username: string
  studentName: string
  classNames: string[]
  trialCount: number
  avgScore: number
  bestScore: number
  latestScore: number
  passRate: number
  dimensions: DimensionAvg[]
  progress: ProgressPoint[]
  weakDimensions?: WeakDimension[]
  recommendedQuestions?: RecommendedQuestion[]
}

export interface GlobalStats {
  userCount: number
  clazzCount: number
  taskCount: number
  trialCount: number
  evaluatedCount: number
  avgScore: number
  passRate: number
  excellentRate: number
}

export async function getClassStats(clazzId: number): Promise<ClassStats> {
  const response = await http.get<ApiResult<ClassStats>>(`/stats/class/${clazzId}`)
  return response.data.data
}

export async function getStudentStats(studentId: number): Promise<StudentStats> {
  const response = await http.get<ApiResult<StudentStats>>(`/stats/student/${studentId}`)
  return response.data.data
}

export async function getGlobalStats(): Promise<GlobalStats> {
  const response = await http.get<ApiResult<GlobalStats>>('/stats/global')
  return response.data.data
}

export async function exportClassScores(clazzId: number): Promise<Blob> {
  const response = await http.get(`/stats/class/${clazzId}/export`, {
    responseType: 'blob',
  })
  return response.data as Blob
}
