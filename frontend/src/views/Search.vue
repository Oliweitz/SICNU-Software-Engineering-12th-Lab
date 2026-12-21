<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import { reindexSearch, searchDocuments, type SearchItem } from '../api/search'

const auth = useAuthStore()
const canManage = computed(() => auth.hasPermission('resource:manage'))

const filters = reactive({
  keyword: '',
  bizType: '',
  subject: '',
  stage: '',
  category: '',
})

const subjectDict = ref<DictItem[]>([])
const stageDict = ref<DictItem[]>([])
const questionTypeDict = ref<DictItem[]>([])
const resourceTypeDict = ref<DictItem[]>([])
const subjectLabels = computed(() => toLabelMap(subjectDict.value))
const stageLabels = computed(() => toLabelMap(stageDict.value))
const questionTypeLabels = computed(() => toLabelMap(questionTypeDict.value))
const resourceTypeLabels = computed(() => toLabelMap(resourceTypeDict.value))
const categoryOptions = computed(() => {
  if (filters.bizType === 'QUESTION') return questionTypeDict.value
  if (filters.bizType === 'RESOURCE') return resourceTypeDict.value
  return []
})

const loading = ref(false)
const reindexing = ref(false)
const items = ref<SearchItem[]>([])
const total = ref(0)
const hasMore = ref(false)
const searchAfter = ref<string | null>(null)
const engine = ref('')
const tookMillis = ref(0)
const searched = ref(false)
const PAGE_SIZE = 10

async function runSearch(reset = true) {
  loading.value = true
  try {
    const res = await searchDocuments({
      keyword: filters.keyword.trim() || undefined,
      bizType: filters.bizType || undefined,
      subject: filters.subject || undefined,
      stage: filters.stage || undefined,
      category: filters.category || undefined,
      pageSize: PAGE_SIZE,
      searchAfter: reset ? undefined : (searchAfter.value ?? undefined),
    })
    items.value = reset ? res.items : [...items.value, ...res.items]
    total.value = res.total
    hasMore.value = res.hasMore
    searchAfter.value = res.searchAfter ?? null
    engine.value = res.engine
    tookMillis.value = res.tookMillis
    searched.value = true
  } catch {
    // 错误提示由 http 拦截器统一展示
  } finally {
    loading.value = false
  }
}

function onSearch() {
  void runSearch(true)
}

function loadMore() {
  if (!loading.value && hasMore.value) {
    void runSearch(false)
  }
}

function resetFilters() {
  filters.keyword = ''
  filters.bizType = ''
  filters.subject = ''
  filters.stage = ''
  filters.category = ''
  void runSearch(true)
}

function onBizTypeChange() {
  filters.category = ''
}

async function reindex() {
  reindexing.value = true
  try {
    const res = await reindexSearch()
    ElMessage.success(
      `索引重建完成：题库 ${res.questionCount} 条、资源 ${res.resourceCount} 条，共 ${res.totalCount} 条（${res.tookMillis}ms）`,
    )
    await runSearch(true)
  } catch {
    // 错误提示由 http 拦截器统一展示
  } finally {
    reindexing.value = false
  }
}

function typeText(item: SearchItem) {
  return item.bizType === 'QUESTION' ? '题库' : '资源'
}

function categoryText(item: SearchItem) {
  const labels =
    item.bizType === 'QUESTION' ? questionTypeLabels.value : resourceTypeLabels.value
  return labels[item.category ?? ''] ?? item.category ?? '—'
}

onMounted(async () => {
  try {
    const [subjects, stages, questionTypes, resourceTypes] = await Promise.all([
      listDictItems('subject'),
      listDictItems('stage'),
      listDictItems('question_type'),
      listDictItems('resource_type'),
    ])
    subjectDict.value = subjects
    stageDict.value = stages
    questionTypeDict.value = questionTypes
    resourceTypeDict.value = resourceTypes
  } catch {
    // 字典加载失败仅影响筛选项展示
  }
  await runSearch(true)
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="全文检索 · Elasticsearch" :hide-search-link="true" />

    <main class="page-main">
      <PageHeader
        eyebrow="智能检索"
        title="全文检索"
        description="基于 Elasticsearch 的题库与教学资源统一检索：标题、正文与答题要点多字段相关性排序，search_after 游标深分页，索引与数据库增量同步 + 定时对账。"
      >
        <template #actions>
          <el-button
            v-if="canManage"
            type="primary"
            plain
            :loading="reindexing"
            @click="reindex"
          >
            重建索引
          </el-button>
        </template>
      </PageHeader>

      <section class="panel search-panel">
        <div class="search-bar">
          <el-input
            v-model="filters.keyword"
            placeholder="输入题目关键词 / 知识点 / 资源标题"
            clearable
            size="large"
            @keyup.enter="onSearch"
          />
          <el-select
            v-model="filters.bizType"
            placeholder="类型"
            size="large"
            class="filter-select"
            @change="onBizTypeChange"
          >
            <el-option label="全部类型" value="" />
            <el-option label="题库" value="QUESTION" />
            <el-option label="教学资源" value="RESOURCE" />
          </el-select>
          <el-select
            v-model="filters.subject"
            placeholder="学科"
            clearable
            size="large"
            class="filter-select"
          >
            <el-option
              v-for="item in subjectDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-select
            v-if="filters.bizType !== 'RESOURCE'"
            v-model="filters.stage"
            placeholder="学段"
            clearable
            size="large"
            class="filter-select"
          >
            <el-option
              v-for="item in stageDict"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-select
            v-if="filters.bizType"
            v-model="filters.category"
            placeholder="类别"
            clearable
            size="large"
            class="filter-select"
          >
            <el-option
              v-for="item in categoryOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-button type="primary" size="large" :loading="loading" @click="onSearch">
            搜索
          </el-button>
          <el-button size="large" @click="resetFilters">重置</el-button>
        </div>
        <div class="search-meta">
          <span>共 {{ total }} 条 · 耗时 {{ tookMillis }} ms</span>
          <el-tag
            v-if="engine === 'ELASTICSEARCH'"
            type="success"
            effect="plain"
          >
            引擎：Elasticsearch
          </el-tag>
          <el-tag
            v-else-if="engine === 'DB_FALLBACK'"
            type="warning"
            effect="plain"
          >
            引擎：数据库降级（ES 不可用）
          </el-tag>
        </div>
      </section>

      <el-alert
        v-if="engine === 'DB_FALLBACK'"
        class="fallback-alert"
        type="warning"
        :closable="false"
        show-icon
        title="Elasticsearch 暂不可用，当前展示数据库 LIKE 降级结果"
        description="启动 deploy/es/docker-compose.yml 并重启后即可恢复相关性检索与 search_after 深分页。"
      />

      <section v-loading="loading" class="result-list">
        <article v-for="item in items" :key="item.id" class="result-card">
          <div class="result-head">
            <div class="result-title">
              <el-tag
                :type="item.bizType === 'QUESTION' ? 'primary' : 'success'"
                effect="light"
              >
                {{ typeText(item) }}
              </el-tag>
              <h3>{{ item.title }}</h3>
            </div>
            <span v-if="item.score != null" class="score">相关度 {{ item.score }}</span>
          </div>
          <p class="snippet">{{ item.snippet }}</p>
          <div class="result-meta">
            <span>学科：{{ subjectLabels[item.subject ?? ''] ?? item.subject ?? '—' }}</span>
            <span v-if="item.stage">
              学段：{{ stageLabels[item.stage] ?? item.stage }}
            </span>
            <span>类别：{{ categoryText(item) }}</span>
            <span v-if="item.updatedAt">更新：{{ item.updatedAt }}</span>
            <span class="doc-id">{{ item.id }}</span>
          </div>
        </article>

        <EmptyState
          v-if="searched && !loading && items.length === 0"
          description="没有找到匹配内容"
          hint="换个关键词，或减少筛选条件后再试。"
        />

        <div v-if="hasMore" class="more-row">
          <el-button :loading="loading" @click="loadMore">
            加载更多（search_after）
          </el-button>
        </div>
        <div v-else-if="searched && items.length > 0" class="more-row muted">
          已加载全部 {{ items.length }} / {{ total }} 条
        </div>
      </section>
    </main>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f7fa;
}

.page-main {
  width: min(var(--page-wide), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.search-panel {
  padding: 18px 20px 14px;
  margin-bottom: 16px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.search-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.search-bar .el-input {
  flex: 1 1 280px;
  min-width: 220px;
}

.filter-select {
  width: 132px;
}

.search-meta {
  display: flex;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  margin-top: 12px;
  font-size: 12px;
  color: #7d93a8;
}

.fallback-alert {
  margin-bottom: 16px;
  border-radius: 10px;
}

.result-list {
  min-height: 160px;
}

.result-card {
  padding: 16px 18px;
  margin-bottom: 12px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 12px;
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}

.result-card:hover {
  border-color: var(--brand-400);
  box-shadow: 0 6px 18px rgb(20 80 111 / 8%);
}

.result-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
}

.result-title {
  display: flex;
  gap: 9px;
  align-items: flex-start;
  min-width: 0;
}

.result-title h3 {
  margin: 0;
  overflow: hidden;
  font-size: 15px;
  line-height: 1.5;
  color: #17324d;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.score {
  flex: none;
  font-size: 12px;
  color: #2fa56a;
}

.snippet {
  display: -webkit-box;
  margin: 10px 0 10px;
  overflow: hidden;
  font-size: 13px;
  line-height: 1.75;
  color: #4a647b;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.result-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
  font-size: 12px;
  color: #8a99a8;
}

.doc-id {
  margin-left: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: #a9b6c3;
}

.more-row {
  display: flex;
  justify-content: center;
  padding: 14px 0 6px;
}

.more-row.muted {
  font-size: 12px;
  color: #9aa7b4;
}

@media (max-width: 720px) {
  .page-main {
    padding: 20px 0 40px;
  }

  .filter-select {
    width: calc(50% - 5px);
  }

  .result-title h3 {
    white-space: normal;
  }
}
</style>
