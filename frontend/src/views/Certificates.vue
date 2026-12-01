<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import { downloadCertificate, listCertificates, type Certificate } from '../api/cert'

const auth = useAuthStore()
const isStudent = computed(() => (auth.user?.roles ?? []).includes('STUDENT'))

const loading = ref(false)
const downloadingId = ref<number | null>(null)
const rows = ref<Certificate[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const filters = reactive({ type: '' })
const typeDict = ref<DictItem[]>([])
const typeLabels = computed(() => toLabelMap(typeDict.value))

async function loadDicts() {
  try {
    typeDict.value = await listDictItems('cert_type')
  } catch {
    // 字典异常时展示编码
  }
}

async function loadRows() {
  loading.value = true
  try {
    const result = await listCertificates({
      type: filters.type || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    rows.value = result.records
    total.value = result.total
  } finally {
    loading.value = false
  }
}

function search() {
  pageNum.value = 1
  void loadRows()
}

async function download(row: Certificate) {
  downloadingId.value = row.id
  try {
    const blob = await downloadCertificate(row.id)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `达标证书_${row.studentName}_${typeLabels.value[row.type] ?? row.type}.html`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('证书已下载')
  } finally {
    downloadingId.value = null
  }
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await loadDicts()
  await loadRows()
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="达标证书 · 技能认证" />

    <main class="page-main">
      <section class="page-head">
        <div>
          <p class="eyebrow">达标与认证</p>
          <h1>{{ isStudent ? '我的达标证书' : '达标证书' }}</h1>
          <p class="page-desc">
            试讲提交后会自动生成评测报告并判定证书资格：教学表达、课堂互动、时间管理三项得分达到
            85 分即颁发对应证书，其中「课堂控场」按课堂互动维度计分。
            证书为可打印的 HTML 文件，下载后可打印或另存为 PDF。
          </p>
        </div>
        <el-button @click="loadRows">刷新</el-button>
      </section>

      <section class="panel filter-panel">
        <el-select v-model="filters.type" placeholder="证书类型" clearable class="filter-select">
          <el-option
            v-for="item in typeDict"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button
          @click="
            filters.type = '';
            search()
          "
        >
          重置
        </el-button>
      </section>

      <section class="panel table-panel">
        <el-table v-loading="loading" :data="rows" row-key="id">
          <el-table-column label="证书类型" width="130">
            <template #default="{ row }">
              <el-tag type="success" effect="plain">
                {{ typeLabels[row.type] ?? row.type }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isStudent" label="学生" width="120">
            <template #default="{ row }">{{ row.studentName }}</template>
          </el-table-column>
          <el-table-column label="试讲任务" min-width="260">
            <template #default="{ row }">
              <strong>{{ row.taskTitle || '—' }}</strong>
            </template>
          </el-table-column>
          <el-table-column label="颁发时间" width="180">
            <template #default="{ row }">
              <span class="mono">{{ row.issuedAt }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center">
            <template #default="{ row }">
              <el-button
                link
                type="primary"
                :loading="downloadingId === row.id"
                @click="download(row)"
              >
                下载证书
              </el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty
              description="暂无达标证书：教学表达 / 课堂互动 / 时间管理达到 85 分会自动颁发"
              :image-size="70"
            />
          </template>
        </el-table>

        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          class="pagination"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="loadRows"
          @size-change="search"
        />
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
  width: min(1200px, calc(100% - 64px));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 20px;
}

.eyebrow {
  margin: 0 0 6px;
  font-size: 12px;
  font-weight: 600;
  color: #2fa5a5;
  letter-spacing: 0.16em;
  text-transform: uppercase;
}

.page-head h1 {
  margin: 0 0 8px;
  font-size: 28px;
  color: #142d43;
}

.page-desc {
  max-width: 860px;
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #6a8095;
}

.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.filter-panel {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 16px 18px;
  margin-bottom: 16px;
}

.filter-select {
  width: 160px;
}

.table-panel {
  padding: 8px 14px 16px;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  color: #4a647b;
}

.pagination {
  justify-content: flex-end;
  margin-top: 14px;
}
</style>
