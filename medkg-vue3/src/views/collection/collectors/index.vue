<template>
  <div class="app-container">
    <el-form inline @submit.prevent="search">
      <el-form-item label="采集器">
        <el-input v-model.trim="filters.keyword" clearable placeholder="名称、编码或来源" style="width: 220px" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" placeholder="全部" clearable style="width: 130px">
          <el-option v-for="s in ['PENDING','ENABLED','DISABLED']" :key="s" :label="statusNames[s]" :value="s" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" native-type="submit">搜索</el-button>
        <el-button icon="Refresh" @click="clearFilters">重置</el-button>
      </el-form-item>
    </el-form>
    <el-tag v-if="filters.sourceId" class="mb8 mr10" closable @close="clearFilters">{{ route.query.source || filters.sourceId }}</el-tag>
    <el-button v-hasPermi="['collection:collector:sync']" type="primary" plain icon="Refresh" class="mb8" :loading="syncing"
        @click="sync">同步采集器</el-button>
    <el-table v-loading="loading" :data="rows" empty-text="暂无匹配的采集器，首次使用请先同步">
      <el-table-column label="采集器" min-width="210">
        <template #default="{ row }">{{ row.collectorName }}<div class="code">{{ row.collectorCode }}</div></template>
      </el-table-column>
      <el-table-column label="版本" prop="collectorVersion" width="85" />
      <el-table-column label="数据来源" min-width="175">
        <template #default="{ row }">
          {{ row.sourceName }} <el-tag v-if="row.sourceStatus === 'DISABLED'" type="info">来源已停用</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="启用状态" width="100">
        <template #default="{ row }"><StateTag :value="row.collectorStatus" /></template>
      </el-table-column>
      <el-table-column label="文件状态" width="100">
        <template #default="{ row }"><StateTag :value="row.fileStatus" /></template>
      </el-table-column>
      <el-table-column label="最近扫描" width="172"><template #default="{ row }">{{ time(row.lastScanTime) }}</template></el-table-column>
      <el-table-column label="操作" width="245" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['collection:collector:query']" link type="primary" @click="show(row)">详情</el-button>
          <el-button v-hasPermi="['collection:collector:edit']" link type="primary"
              :disabled="!!busy || (row.collectorStatus !== 'ENABLED' && !ready(row))"
              @click="operate(row, false)">{{ row.collectorStatus === 'ENABLED' ? '停用' : '启用' }}</el-button>
          <el-button v-hasPermi="['collection:collector:start']" link type="primary"
              :disabled="!!busy || !ready(row) || row.collectorStatus !== 'ENABLED'" @click="operate(row, true)">启动采集</el-button>
          <el-button v-hasPermi="['collection:batch:list']" link type="primary" @click="historyOf(row)">批次</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
    <el-dialog v-model="visible" title="采集器详情" width="min(650px, 94vw)" append-to-body>
      <el-descriptions v-if="current" border :column="1">
        <el-descriptions-item label="名称">{{ current.collectorName }}</el-descriptions-item>
        <el-descriptions-item label="模块">{{ current.moduleName }}</el-descriptions-item>
        <el-descriptions-item label="采集范围">{{ current.description }}</el-descriptions-item>
        <el-descriptions-item label="文件状态">{{ statusNames[current.fileStatus] }} {{ current.fileError }}</el-descriptions-item>
        <el-descriptions-item label="管理备注">{{ current.remark || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts" name="CollectionCollectors">
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { detail, setCollector, startCollector, syncCollectors, type Collector } from '@/api/collection'
import { confirmAction, statusNames, time, useList } from '../shared'
import StateTag from '../StateTag.vue'

const route = useRoute()
const router = useRouter()
const filters = reactive({ keyword: '', status: '', sourceId: '' })
const { rows, total, page, limit, loading, load, search, reset } = useList<Collector>('collectors', filters)
const current = ref<Collector>()
const visible = ref(false)
const syncing = ref(false)
const busy = ref(false)
watch(() => route.query.sourceId, (sourceId: unknown) => {
  if (route.path !== '/collection/collectors') return
  filters.sourceId = String(sourceId || '')
  filters.keyword = filters.status = ''
  search()
}, { immediate: true })

function clearFilters() {
  if (route.query.sourceId) router.replace({ path: '/collection/collectors' })
  else reset()
}

function ready(row: Collector) {
  return row.sourceStatus === 'ENABLED' && row.fileStatus === 'NORMAL'
}

async function show(row: Collector) {
  current.value = (await detail<Collector>('collectors', row.collectorId)).data
  visible.value = true
}

async function sync() {
  syncing.value = true
  try {
    const { data } = await syncCollectors()
    const summary = `新增 ${data.registered} 个，刷新 ${data.refreshed} 个，缺失 ${data.missing} 个`
    const errors = Object.entries(data.errors).map(([key, reason]) => key + '：' + reason)
    if (errors.length) ElMessageBox.alert([summary, ...errors].join('；'), '同步有异常', { type: 'warning' })
    else ElMessage.success(summary)
    await load()
  } finally {
    syncing.value = false
  }
}

function historyOf(row: Collector) {
  router.push({ path: '/collection/batches', query: { collectorId: row.collectorId } })
}

async function operate(row: Collector, start: boolean) {
  const enable = row.collectorStatus !== 'ENABLED'
  const action = start ? '启动' : enable ? '启用' : '停用'
  if (!await confirmAction(`确认${action}「${row.collectorName}」？`)) return
  busy.value = true
  try {
    if (start) {
      const { data } = await startCollector(row.collectorId)
      ElMessage.success('已创建采集批次 #' + data.batchId)
      if (checkPermi(['collection:batch:list'])) historyOf(row)
    } else {
      await setCollector(row.collectorId, enable)
      ElMessage.success('已' + action)
      await load()
    }
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.code { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
