import http, { type ApiResult } from './http'

export interface SearchItem {
  id: string
  bizType: 'QUESTION' | 'RESOURCE'
  bizId: number
  title: string
  snippet: string
  subject?: string | null
  stage?: string | null
  category?: string | null
  score?: number | null
  updatedAtMillis?: number | null
  updatedAt?: string | null
}

export interface SearchResponse {
  total: number
  pageSize: number
  items: SearchItem[]
  hasMore: boolean
  searchAfter?: string | null
  engine: 'ELASTICSEARCH' | 'DB_FALLBACK'
  tookMillis: number
}

export interface SearchParams {
  keyword?: string
  bizType?: string
  subject?: string
  stage?: string
  category?: string
  pageSize?: number
  searchAfter?: string
}

export interface ReindexResult {
  questionCount: number
  resourceCount: number
  totalCount: number
  tookMillis: number
  indexName: string
}

/** 全文检索（Elasticsearch）：search_after 游标深分页，首页不传 searchAfter */
export async function searchDocuments(params: SearchParams): Promise<SearchResponse> {
  const response = await http.get<ApiResult<SearchResponse>>('/search', { params })
  return response.data.data
}

/** 全量重建索引（管理员 resource:manage） */
export async function reindexSearch(): Promise<ReindexResult> {
  const response = await http.post<ApiResult<ReindexResult>>('/search/reindex')
  return response.data.data
}
