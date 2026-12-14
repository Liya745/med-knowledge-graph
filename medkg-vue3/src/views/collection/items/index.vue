<template>
  <div class="app-container">
    <el-form inline @submit.prevent="search">
      <el-form-item label="原件"><el-input v-model.trim="filters.keyword" clearable placeholder="标题或文件名" /></el-form-item>
      <el-form-item label="来源"><el-input v-model.trim="filters.source" clearable placeholder="来源名称" style="width: 155px" /></el-form-item>
      <el-form-item label="批次"><el-input v-model.trim="filters.batchNo" clearable placeholder="批次编号" style="width: 220px" /></el-form-item>
      <el-form-item label="格式">
        <el-select v-model="filters.format" clearable filterable allow-create placeholder="全部" style="width: 125px">
          <el-option v-for="f in formats" :key="f" :value="f" :label="f" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" clearable placeholder="全部" style="width: 125px">
          <el-option v-for="s in ['PENDING','RUNNING','STORED','FAILED']"
              :key="s" :value="s" :label="s === 'PENDING' ? '待处理' : statusNames[s]" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" native-type="submit" icon="Search">搜索</el-button>
        <el-button icon="Refresh" @click="clearFilters">重置</el-button>
      </el-form-item>
    </el-form>
    <el-tag v-if="filters.parentId" class="mb8" closable @close="clearFilters">原件 #{{ filters.parentId }} 的附件</el-tag>
    <div v-if="canDelete" class="delete-tools">
      <el-button type="danger" plain icon="Delete" :disabled="loading || !selectedCount" @click="preview()">批量删除</el-button>
      <el-button @click="openHistory">删除任务</el-button>
      <span v-if="selectedCount">已选择 {{ selectedCount }} 条</span>
      <el-button v-if="!allPages && total > rows.length" link type="primary" @click="selectAll">全选查询结果（{{ total }} 条）</el-button>
      <el-button v-if="selectedCount || allPages" link @click="clearSelection">清空选择</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" row-key="itemId">
      <el-table-column v-if="canDelete" width="52" align="center">
        <template #header>
          <el-checkbox aria-label="全选当前页" :model-value="pageAll" :indeterminate="pageSome" @change="togglePage" />
        </template>
        <template #default="{ row }">
          <el-checkbox :aria-label="'选择原件 ' + row.itemId" :model-value="selected(row.itemId)" @change="toggle(row.itemId)" />
        </template>
      </el-table-column>
      <el-table-column label="标题 / 文件名" min-width="245" show-overflow-tooltip>
        <template #default="{ row }">{{ row.title || row.originalName || row.originUrl }}</template>
      </el-table-column>
      <el-table-column label="来源" prop="sourceName" min-width="160" show-overflow-tooltip />
      <el-table-column label="栏目" prop="category" min-width="125" show-overflow-tooltip />
      <el-table-column label="格式" prop="rawFormat" width="85" />
      <el-table-column label="大小" width="95" align="right">
        <template #default="{ row }">{{ size(row.fileSize) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }"><StateTag :value="row.itemStatus" pending="待处理" /></template>
      </el-table-column>
      <el-table-column label="质量提示" width="105">
        <template #default="{ row }"><el-tag v-if="row.qualityWarning" type="warning">待核查</el-tag><span v-else>—</span></template>
      </el-table-column>
      <el-table-column label="入库时间" width="172"><template #default="{ row }">{{ time(row.storedAt) }}</template></el-table-column>
      <el-table-column label="操作" :width="canDelete ? 245 : 195" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['collection:item:query']" link type="primary" @click="show(row.itemId)">详情</el-button>
          <el-link v-if="safeUrl(row.originUrl)" type="primary" :href="row.originUrl" target="_blank" rel="noopener noreferrer">原文</el-link>
          <el-button v-hasPermi="['collection:item:download']" link type="primary"
              :disabled="row.itemStatus !== 'STORED'" @click="downloadItem(row)">下载</el-button>
          <el-button v-if="row.rawFormat === 'HTML'" link type="primary" @click="attachments(row)">附件</el-button>
          <el-button v-if="canDelete" link type="danger" :disabled="['PENDING','RUNNING'].includes(row.batchStatus)"
              @click="preview(row.itemId)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
    <el-dialog v-model="previewOpen" title="确认删除原数据" width="min(500px, 94vw)" append-to-body
        :close-on-click-modal="false" :show-close="!pending" :close-on-press-escape="!pending">
      <el-alert title="原件记录及无其他引用的 OSS 文件将被永久删除，无法恢复。" type="warning" :closable="false" />
      <p>{{ selectionLabel }}</p>
      <el-checkbox v-model="cascade" :disabled="pending" @change="refreshPreview">同时删除关联图片及附件</el-checkbox>
      <el-descriptions v-if="plan" border :column="1">
        <el-descriptions-item label="已选择">{{ plan.selectedCount }} 条</el-descriptions-item>
        <el-descriptions-item label="额外关联附件">{{ plan.relatedCount }} 条</el-descriptions-item>
        <el-descriptions-item label="将删除记录">{{ plan.deleteCount }} 条</el-descriptions-item>
        <el-descriptions-item label="预计清理 OSS">{{ plan.ossDeleteCount }} 份，共享保留 {{ plan.ossRetainCount }} 份</el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button :disabled="pending" @click="previewOpen=false">取消</el-button>
        <el-button type="danger" :loading="pending" :disabled="!plan" @click="submit">确认删除</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="historyOpen" title="最近的删除任务" width="min(860px, 96vw)" append-to-body>
      <el-table :data="tasks" empty-text="暂无已确认的删除任务">
        <el-table-column label="创建时间" width="170"><template #default="{ row }">{{ time(row.createdAt) }}</template></el-table-column>
        <el-table-column label="状态" min-width="160">
          <template #default="{ row }">{{ labels[row.taskStatus] }}<div v-if="row.errorMessage">{{ row.errorMessage }}</div></template>
        </el-table-column>
        <el-table-column label="目标记录" prop="deleteCount" width="90" />
        <el-table-column label="OSS 已删 / 保留 / 失败" min-width="175">
          <template #default="{ row }">{{ row.deletedFiles }} / {{ row.retainedFiles }} / {{ row.failedFiles }}</template>
        </el-table-column>
        <el-table-column label="操作" width="105">
          <template #default="{ row }">
            <el-button v-if="row.taskStatus === 'FAILED' && row.failedFiles" link type="primary" @click="retry(row)">重试清理</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
    <el-dialog v-model="visible" title="原件详情" width="min(765px, 94vw)" append-to-body>
      <el-descriptions v-if="current" border :column="2">
        <el-descriptions-item label="标题" :span="2">{{ current.title || current.originalName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="来源">{{ current.sourceName }}</el-descriptions-item>
        <el-descriptions-item label="采集器">{{ current.collectorName }}</el-descriptions-item>
        <el-descriptions-item label="批次编号" :span="2">{{ current.batchNo }}</el-descriptions-item>
        <el-descriptions-item label="原文地址" :span="2">
          <el-link :href="safeUrl(current.originUrl)" type="primary"
              target="_blank" rel="noopener noreferrer">{{ current.originUrl }}</el-link>
        </el-descriptions-item>
        <el-descriptions-item v-if="current.parentOriginUrl" label="所属文章" :span="2">
          <el-button v-if="current.parentItemId" link type="primary"
              @click="show(current.parentItemId)">查看 #{{ current.parentItemId }}</el-button>
          {{ current.parentOriginUrl }}
        </el-descriptions-item>
        <el-descriptions-item label="文件名" :span="2">{{ current.originalName || '—' }}</el-descriptions-item>
        <el-descriptions-item label="格式">{{ current.rawFormat || '—' }}</el-descriptions-item>
        <el-descriptions-item label="记录数">{{ current.recordCount ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="OSS 位置" :span="2">
          {{ current.ossObjectKey ? current.ossBucket + '/' + current.ossObjectKey : '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="SHA-256" :span="2">{{ current.contentSha256 || '—' }}</el-descriptions-item>
        <el-descriptions-item label="质量提示" :span="2">{{ warning(current.qualityWarning) }}</el-descriptions-item>
        <el-descriptions-item label="失败原因" :span="2">{{ current.lastError || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts" name="CollectionItems">
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { previewDelete, submitDelete, deleteHistory, retryCleanup, type DeleteTask } from '@/api/collection'
import { detail, downloadItem, type RawItem } from '@/api/collection'
import { safeUrl, statusNames, time, useList } from '../shared'
import StateTag from '../StateTag.vue'

const formats = ['HTML', 'JSON', 'JSONL', 'XML', 'TXT', 'PDF', 'DOCX', 'XLSX', 'ODS', 'CSV', 'JPEG', 'PNG', 'GIF', 'WEBP', 'MP3', 'MP4']
const route = useRoute()
const router = useRouter()
const filters = reactive({ keyword: '', source: '', batchNo: '', format: '', status: '', parentId: '' })
const applied = reactive({ ...filters })
const { rows, total, page, limit, loading, load, search: queryList } = useList<RawItem>('items', applied)
const canDelete = checkPermi(['collection:item:remove'])
const allPages = ref(false)
const marks = reactive(new Set<number>())
const selectedCount = computed(() => allPages.value ? Math.max(0, total.value - marks.size) : marks.size)
const pageAll = computed(() => rows.value.length > 0 && rows.value.every((row: RawItem) => selected(row.itemId)))
const pageSome = computed(() => !pageAll.value && rows.value.some((row: RawItem) => selected(row.itemId)))
const cascade = ref(true)
const previewOpen = ref(false)
const pending = ref(false)
const plan = ref<DeleteTask>()
const historyOpen = ref(false)
const tasks = ref<DeleteTask[]>([])
const labels: Record<string, string> = { QUEUED: '等待删除', CLEANING: '记录已删，清理文件中', DONE: '已完成', FAILED: '处理失败' }
let selection: object
const selectionLabel = ref('')
let timer: number | undefined
let generation = 0

// 全选模式下 marks 只保存反选的 ID。
function selected(id: number) {
  return allPages.value !== marks.has(id)
}

function toggle(id: number) {
  if (marks.has(id)) marks.delete(id)
  else marks.add(id)
}

function togglePage(value: boolean | string | number) {
  for (const row of rows.value) {
    if (selected(row.itemId) !== value) toggle(row.itemId)
  }
}

function clearSelection() {
  marks.clear()
  allPages.value = false
}

function selectAll() {
  marks.clear()
  allPages.value = true
}

function search() {
  clearSelection()
  rows.value = []
  total.value = 0
  Object.assign(applied, filters)
  return queryList()
}

function preview(single?: number) {
  cascade.value = true
  selectionLabel.value = single == null ? '删除已勾选的原件' : '删除原件 #' + single
  if (single == null && allPages.value) {
    const names = { keyword: '标题', source: '来源', batchNo: '批次', format: '格式', status: '状态', parentId: '父记录' }
    const conditions = (Object.keys(names) as Array<keyof typeof names>)
      .filter(key => applied[key]).map(key => names[key] + '：' + applied[key])
    selectionLabel.value = (conditions.join('，') || '全部原数据（未设筛选条件）') + '，已排除 ' + marks.size + ' 条'
  }
  selection = single == null && allPages.value
    ? { selectionMode: 'FILTER', filters: { ...applied }, excludedIds: Array.from(marks) }
    : { selectionMode: 'IDS', itemIds: single == null ? Array.from(marks) : [single] }
  previewOpen.value = true
  refreshPreview()
}

async function refreshPreview() {
  pending.value = true
  plan.value = undefined
  try {
    plan.value = (await previewDelete({ ...selection, cascade: cascade.value })).data
  } finally {
    pending.value = false
    if (!plan.value) previewOpen.value = false
  }
}

async function submit() {
  if (!plan.value || pending.value) return
  pending.value = true
  try {
    await submitDelete(plan.value.taskId)
    previewOpen.value = false
    clearSelection()
    ElMessage.success('删除任务已提交')
    openHistory()
  } finally {
    pending.value = false
  }
}

function stopPolling() {
  generation++
  window.clearTimeout(timer)
}

onBeforeUnmount(stopPolling)

async function openHistory() {
  stopPolling()
  historyOpen.value = true
  const request = generation
  async function poll() {
    const { data } = await deleteHistory()
    if (request !== generation) return
    tasks.value = data
    if (data.some(task => ['QUEUED', 'CLEANING'].includes(task.taskStatus))) timer = window.setTimeout(poll, 2000)
    else {
      clearSelection()
      await queryList()
    }
  }
  await poll()
}

async function retry(task: DeleteTask) {
  await retryCleanup(task.taskId)
  await openHistory()
}
const current = ref<RawItem>()
const visible = ref(false)
watch(() => route.query, (query: typeof route.query) => {
  if (route.path !== '/collection/items') return
  filters.batchNo = String(query.batchNo || '')
  filters.parentId = String(query.parentId || '')
  filters.keyword = filters.source = filters.format = filters.status = ''
  search()
}, { immediate: true })

function clearFilters() {
  if (Object.keys(route.query).length) router.replace({ path: '/collection/items' })
  else {
    filters.keyword = filters.source = filters.format = filters.status = filters.batchNo = filters.parentId = ''
    search()
  }
}

function attachments(row: RawItem) {
  router.push({ path: '/collection/items', query: { parentId: row.itemId, batchNo: row.batchNo } })
}

async function show(id: number) {
  current.value = (await detail<RawItem>('items', id)).data
  visible.value = true
}

function size(n?: number) {
  if (n == null) return '—'
  if (n >= 1048576) return (n / 1048576).toFixed(1) + ' MB'
  return n >= 1024 ? (n / 1024).toFixed(1) + ' KB' : n + ' B'
}

function warning(value: RawItem['qualityWarning']) {
  if (!value) return '—'
  try {
    const info = typeof value === 'string' ? JSON.parse(value) : value
    if (info.flagged_records != null) return `待核查 ${info.flagged_records} 条，示例序号 ${info.example_records?.join('、') || '—'}`
    return JSON.stringify(info)
  } catch {
    return String(value)
  }
}
</script>
<style scoped>
.delete-tools { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin-bottom: 12px; }
.delete-tools .el-button { margin-left: 0; }
.el-link { margin: 0 8px; vertical-align: middle; overflow-wrap: anywhere; }
:deep(.el-descriptions__content) { word-break: break-all; }
</style>
