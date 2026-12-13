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
    <el-table v-loading="loading" :data="rows">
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
      <el-table-column label="操作" width="195" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['collection:item:query']" link type="primary" @click="show(row.itemId)">详情</el-button>
          <el-link v-if="safeUrl(row.originUrl)" type="primary" :href="row.originUrl" target="_blank" rel="noopener noreferrer">原文</el-link>
          <el-button v-hasPermi="['collection:item:download']" link type="primary"
              :disabled="row.itemStatus !== 'STORED'" @click="downloadItem(row)">下载</el-button>
          <el-button v-if="row.rawFormat === 'HTML'" link type="primary" @click="attachments(row)">附件</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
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
import { detail, downloadItem, type RawItem } from '@/api/collection'
import { safeUrl, statusNames, time, useList } from '../shared'
import StateTag from '../StateTag.vue'

const formats = ['HTML', 'JSON', 'JSONL', 'XML', 'TXT', 'PDF', 'DOCX', 'XLSX', 'ODS', 'CSV', 'JPEG', 'PNG', 'GIF', 'WEBP', 'MP3', 'MP4']
const route = useRoute()
const router = useRouter()
const filters = reactive({ keyword: '', source: '', batchNo: '', format: '', status: '', parentId: '' })
const { rows, total, page, limit, loading, load, search, reset } = useList<RawItem>('items', filters)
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
  else reset()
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
.el-link { margin: 0 8px; vertical-align: middle; overflow-wrap: anywhere; }
:deep(.el-descriptions__content) { word-break: break-all; }
</style>
