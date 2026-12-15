<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import EmptyState from '../components/EmptyState.vue'
import PageHeader from '../components/PageHeader.vue'
import { useAuthStore } from '../stores/auth'
import {
  createDictItem,
  createDictType,
  deleteDictItem,
  deleteDictType,
  listDictManageItems,
  listDictTypes,
  updateDictItem,
  updateDictType,
  type DictItemManage,
  type DictType,
} from '../api/dict'

const router = useRouter()
const auth = useAuthStore()

const allowed = ref(true)
const canManage = computed(() => auth.hasPermission('dict:manage'))
const canRead = computed(() => auth.hasPermission('dict:read'))

const types = ref<DictType[]>([])
const typesLoading = ref(false)
const selectedType = ref('')
const currentType = computed(
  () => types.value.find((item) => item.dictType === selectedType.value) ?? null,
)

const items = ref<DictItemManage[]>([])
const itemsLoading = ref(false)
const enabledCount = computed(() => items.value.filter((item) => item.enabled === 1).length)

const typeDialogVisible = ref(false)
const typeEditing = ref(false)
const typeSaving = ref(false)
const typeForm = reactive({ dictType: '', dictName: '', remark: '' })

const itemDialogVisible = ref(false)
const itemEditing = ref(false)
const itemSaving = ref(false)
const itemForm = reactive({ itemValue: '', itemLabel: '', sortNo: 1, enabled: 1 })

let itemsSeq = 0

/** 载入字典类型；keepSelection 为 false 时回到第一个类型 */
async function loadTypes(keepSelection = true) {
  typesLoading.value = true
  try {
    const data = await listDictTypes()
    types.value = data
    if (!keepSelection || !data.some((item) => item.dictType === selectedType.value)) {
      selectedType.value = data[0]?.dictType ?? ''
    }
  } finally {
    typesLoading.value = false
  }
  await loadItems()
}

async function loadItems() {
  const dictType = selectedType.value
  if (!dictType || !canRead.value) {
    items.value = []
    return
  }
  const seq = ++itemsSeq
  itemsLoading.value = true
  try {
    const data = await listDictManageItems(dictType)
    if (seq !== itemsSeq || selectedType.value !== dictType) return
    items.value = data
  } finally {
    if (seq === itemsSeq) {
      itemsLoading.value = false
    }
  }
}

async function selectType(type: DictType) {
  if (type.dictType === selectedType.value) return
  selectedType.value = type.dictType
  await loadItems()
}

function openCreateType() {
  typeEditing.value = false
  typeForm.dictType = ''
  typeForm.dictName = ''
  typeForm.remark = ''
  typeDialogVisible.value = true
}

function openEditType(type: DictType) {
  typeEditing.value = true
  typeForm.dictType = type.dictType
  typeForm.dictName = type.dictName
  typeForm.remark = type.remark ?? ''
  typeDialogVisible.value = true
}

async function saveType() {
  const dictType = typeForm.dictType.trim()
  const dictName = typeForm.dictName.trim()
  if (!dictType || !dictName) {
    ElMessage.warning('请填写字典类型编码与名称')
    return
  }
  if (!/^[a-z][a-z0-9_]{1,49}$/.test(dictType)) {
    ElMessage.warning('字典类型编码须以小写字母开头，仅含小写字母、数字与下划线，长度 2-50')
    return
  }
  const payload = { dictType, dictName, remark: typeForm.remark.trim() }
  typeSaving.value = true
  try {
    if (typeEditing.value) {
      await updateDictType(typeForm.dictType, payload)
      ElMessage.success('字典类型已更新')
    } else {
      await createDictType(payload)
      selectedType.value = dictType
      ElMessage.success('字典类型已创建')
    }
    typeDialogVisible.value = false
    await loadTypes()
  } finally {
    typeSaving.value = false
  }
}

async function removeType(type: DictType) {
  try {
    await ElMessageBox.confirm(
      `删除字典「${type.dictName}」（${type.dictType}）会同时删除其下全部字典项，且不可恢复。`,
      '删除字典类型',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteDictType(type.dictType)
  ElMessage.success('字典类型已删除')
  await loadTypes(false)
}

function openCreateItem() {
  if (!selectedType.value) return
  const last = items.value[items.value.length - 1]
  itemEditing.value = false
  itemForm.itemValue = ''
  itemForm.itemLabel = ''
  itemForm.sortNo = (last?.sortNo ?? 0) + 1
  itemForm.enabled = 1
  itemDialogVisible.value = true
}

function openEditItem(row: DictItemManage) {
  itemEditing.value = true
  itemForm.itemValue = row.value
  itemForm.itemLabel = row.label
  itemForm.sortNo = row.sortNo
  itemForm.enabled = row.enabled
  itemDialogVisible.value = true
}

async function saveItem() {
  const dictType = selectedType.value
  if (!dictType) return
  const itemValue = itemForm.itemValue.trim()
  const itemLabel = itemForm.itemLabel.trim()
  if (!itemValue || !itemLabel) {
    ElMessage.warning('请填写字典值与显示标签')
    return
  }
  const payload = {
    itemValue,
    itemLabel,
    sortNo: Number(itemForm.sortNo) || 0,
    enabled: itemForm.enabled === 1 ? 1 : 0,
  }
  itemSaving.value = true
  try {
    if (itemEditing.value) {
      await updateDictItem(dictType, itemForm.itemValue, payload)
      ElMessage.success('字典项已更新')
    } else {
      await createDictItem(dictType, payload)
      ElMessage.success('字典项已新增')
    }
    itemDialogVisible.value = false
    await loadItems()
  } finally {
    itemSaving.value = false
  }
}

async function toggleItem(row: DictItemManage) {
  const dictType = selectedType.value
  if (!dictType) return
  const enabled = row.enabled
  try {
    await updateDictItem(dictType, row.value, {
      itemValue: row.value,
      itemLabel: row.label,
      sortNo: row.sortNo,
      enabled,
    })
    ElMessage.success(enabled === 1 ? '字典项已启用' : '字典项已停用')
  } catch {
    // 失败提示由 http 拦截器统一弹出，这里只负责回滚开关状态
  } finally {
    await loadItems()
  }
}

async function removeItem(row: DictItemManage) {
  const dictType = selectedType.value
  if (!dictType) return
  try {
    await ElMessageBox.confirm(
      `删除字典项「${row.label}」（${row.value}）后，使用该值的业务数据将退回显示原始编码。`,
      '删除字典项',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteDictItem(dictType, row.value)
  ElMessage.success('字典项已删除')
  await loadItems()
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  if (!auth.hasPermission('dict:manage')) {
    allowed.value = false
    return
  }
  await loadTypes()
})
</script>

<template>
  <div class="admin-page">
    <AppHeader subtitle="管理员 · 数据字典维护" :show-dict-link="false" />

    <main v-if="allowed" class="admin-main">
      <PageHeader
        eyebrow="系统配置"
        title="数据字典管理"
        description="专业、年级、课程等枚举统一由字典维护。停用的字典项不再出现在业务下拉框中，但历史数据仍按原值展示。"
      >
        <template #actions>
          <el-button v-if="canManage" type="primary" @click="openCreateType">
            新建字典类型
          </el-button>
        </template>
      </PageHeader>

      <div class="admin-grid">
        <aside v-loading="typesLoading" class="panel type-panel">
          <div class="panel-head">
            <h2>字典类型</h2>
            <span>共 {{ types.length }} 个</span>
          </div>

          <div class="type-list">
            <div
              v-for="type in types"
              :key="type.dictType"
              class="type-item"
              :class="{ active: type.dictType === selectedType }"
            >
              <div
                class="type-main"
                role="button"
                tabindex="0"
                @click="selectType(type)"
                @keyup.enter="selectType(type)"
              >
                <strong>{{ type.dictName }}</strong>
                <code>{{ type.dictType }}</code>
                <small v-if="type.remark">{{ type.remark }}</small>
              </div>
              <div v-if="canManage" class="type-actions">
                <el-button link type="primary" size="small" @click.stop="openEditType(type)">
                  编辑
                </el-button>
                <el-button link type="danger" size="small" @click.stop="removeType(type)">
                  删除
                </el-button>
              </div>
            </div>
            <el-empty
              v-if="!typesLoading && types.length === 0"
              description="还没有字典类型"
              :image-size="60"
            />
          </div>
        </aside>

        <section v-loading="itemsLoading" class="panel items-panel">
          <template v-if="currentType">
            <div class="items-head">
              <div class="items-title">
                <h2>
                  {{ currentType.dictName }}
                  <code>{{ currentType.dictType }}</code>
                </h2>
                <p>{{ currentType.remark || '暂无备注' }}</p>
              </div>
              <div class="items-head-right">
                <span class="muted">
                  共 {{ items.length }} 项 · 启用 {{ enabledCount }}
                </span>
                <el-button v-if="canManage" type="primary" @click="openCreateItem">
                  新增字典项
                </el-button>
              </div>
            </div>

            <el-alert
              v-if="!canRead"
              type="warning"
              :closable="false"
              show-icon
              title="缺少 dict:read 权限"
              description="查看含停用项的字典项需要 dict:read 权限，请联系另一位管理员为你补充授权。"
            />

            <div v-else class="table-scroll table-scroll--compact">
              <el-table :data="items" row-key="id" size="default">
                <el-table-column label="字典值" width="180">
                  <template #default="{ row }">
                    <code class="mono">{{ row.value }}</code>
                  </template>
                </el-table-column>
                <el-table-column label="显示标签" prop="label" min-width="180" />
                <el-table-column label="排序号" width="100" align="center">
                  <template #default="{ row }">{{ row.sortNo }}</template>
                </el-table-column>
                <el-table-column label="状态" width="150" align="center">
                  <template #default="{ row }">
                    <el-switch
                      v-model="row.enabled"
                      :active-value="1"
                      :inactive-value="0"
                      :disabled="!canManage || itemsLoading"
                      @change="toggleItem(row)"
                    />
                    <span class="status-text" :class="{ off: row.enabled === 0 }">
                      {{ row.enabled === 1 ? '启用' : '停用' }}
                    </span>
                  </template>
                </el-table-column>
                <el-table-column v-if="canManage" label="操作" width="130" align="center">
                  <template #default="{ row }">
                    <el-button link type="primary" @click="openEditItem(row)">编辑</el-button>
                    <el-button link type="danger" @click="removeItem(row)">删除</el-button>
                  </template>
                </el-table-column>
                <template #empty>
                  <EmptyState
                    description="该字典还没有字典项"
                    :hint="
                      canManage
                        ? '新增字典项后，业务表单中的下拉框即可选择。'
                        : '请联系管理员补充字典项。'
                    "
                    :action-label="canManage ? '新增字典项' : undefined"
                    @action="openCreateItem"
                  />
                </template>
              </el-table>
            </div>
          </template>

          <div v-else class="items-empty">
            <el-empty description="从左侧选择一个字典类型，查看并维护其字典项" />
          </div>
        </section>
      </div>
    </main>

    <main v-else class="admin-main">
      <el-result
        icon="warning"
        title="无权限访问"
        sub-title="仅拥有 dict:manage 权限的管理员可以进入数据字典管理页面。"
      >
        <template #extra>
          <el-button type="primary" @click="router.replace('/')">返回工作台</el-button>
        </template>
      </el-result>
    </main>

    <el-dialog
      v-model="typeDialogVisible"
      :title="typeEditing ? '编辑字典类型' : '新建字典类型'"
      width="460px"
    >
      <el-form label-width="96px">
        <el-form-item label="类型编码" required>
          <el-input
            v-model="typeForm.dictType"
            :disabled="typeEditing"
            maxlength="50"
            placeholder="小写字母开头，如：major"
          />
        </el-form-item>
        <el-form-item label="类型名称" required>
          <el-input v-model="typeForm.dictName" maxlength="50" placeholder="如：专业" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="typeForm.remark" type="textarea" :rows="2" maxlength="200" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="typeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="typeSaving" @click="saveType">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="itemDialogVisible"
      :title="itemEditing ? '编辑字典项' : '新增字典项'"
      width="460px"
    >
      <el-form label-width="96px">
        <el-form-item label="字典值" required>
          <el-input
            v-model="itemForm.itemValue"
            :disabled="itemEditing"
            maxlength="20"
            placeholder="如：2024"
          />
        </el-form-item>
        <el-form-item label="显示标签" required>
          <el-input v-model="itemForm.itemLabel" maxlength="50" placeholder="如：2024 级" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number
            v-model="itemForm.sortNo"
            :min="0"
            :max="9999"
            controls-position="right"
            class="full"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch
            v-model="itemForm.enabled"
            :active-value="1"
            :inactive-value="0"
            inline-prompt
            active-text="启用"
            inactive-text="停用"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-hint">排序号越小越靠前；停用后业务下拉框不再出现该项。</p>
      <template #footer>
        <el-button @click="itemDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="itemSaving" @click="saveItem">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-page {
  min-height: 100vh;
  background:
    radial-gradient(circle at 8% 0%, rgba(47, 165, 165, 0.12), transparent 34%),
    #f4f7fa;
}

.admin-main {
  width: min(var(--page-standard), calc(100% - var(--page-inline)));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.admin-grid {
  display: grid;
  grid-template-columns: 330px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

/* 表格滚动容器的 min-content 不应把栅格列撑出视口 */
.admin-grid > * {
  min-width: 0;
}

.panel {
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.type-panel {
  position: sticky;
  top: 88px;
  padding: 20px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #17324d;
}

.panel-head span {
  font-size: 12px;
  color: #a1adba;
}

.type-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.type-item {
  display: flex;
  gap: 8px;
  align-items: center;
  padding: 9px 11px;
  border: 1px solid #eef2f6;
  border-radius: 10px;
  transition:
    background 0.15s,
    border-color 0.15s;
}

.type-item:hover {
  background: #f8fbfd;
}

.type-item.active {
  background: #edf7fb;
  border-color: #b9dede;
}

.type-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  cursor: pointer;
  border-radius: 8px;
}

.type-main:focus-visible {
  outline: 2px solid var(--brand-400);
  outline-offset: 2px;
}

.type-main strong {
  font-size: 13px;
  color: #33475b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.type-main code {
  font-size: 11px;
  color: #9aa7b4;
}

.type-main small {
  font-size: 11px;
  color: #b3bfca;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.type-actions {
  display: flex;
  flex: none;
  gap: 2px;
  align-items: center;
  margin-left: auto;
}

/* 侧栏较窄，行内按钮间距收紧 */
.type-actions :deep(.el-button + .el-button) {
  margin-left: 2px;
}

.items-panel {
  display: flex;
  flex-direction: column;
  min-height: 560px;
  padding: 22px 24px;
}

.items-head {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 16px;
  margin-bottom: 16px;
  border-bottom: 1px solid #eef2f6;
}

.items-title h2 {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: #17324d;
}

.items-title h2 code {
  font-size: 12px;
  font-weight: 400;
  color: #9aa7b4;
}

.items-title p {
  margin: 6px 0 0;
  font-size: 12px;
  color: #8a99a8;
}

.items-head-right {
  display: flex;
  gap: 12px;
  align-items: center;
}

.muted {
  font-size: 12px;
  color: #a1adba;
}

.mono {
  font-size: 12px;
  color: #4a647b;
}

.status-text {
  margin-left: 8px;
  font-size: 12px;
  color: #2f8f5b;
}

.status-text.off {
  color: #b3bfca;
}

.items-empty {
  display: grid;
  flex: 1;
  min-height: 400px;
  place-items: center;
}

.full {
  width: 100%;
}

.dialog-hint {
  margin: 4px 0 0;
  font-size: 12px;
  color: #8aa0b3;
}

/* lg：类型列表与字典项上下排 */
@media (max-width: 1200px) {
  .admin-grid {
    grid-template-columns: 1fr;
  }

  .type-panel {
    position: static;
  }

  .type-list {
    display: grid;
    grid-template-columns: 1fr 1fr;
  }
}

/* sm：单列，收紧留白 */
@media (max-width: 640px) {
  .admin-main {
    padding: 20px 0 36px;
  }

  .type-panel {
    padding: 16px;
  }

  .type-list {
    grid-template-columns: 1fr;
  }

  .items-panel {
    min-height: auto;
    padding: 16px 14px;
  }

  .items-head-right {
    width: 100%;
    justify-content: space-between;
  }
}
</style>
