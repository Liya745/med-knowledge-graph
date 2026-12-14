<template>
  <div class="app-container">
    <el-form inline @submit.prevent="search">
      <el-form-item label="采集器 ID"><el-input v-model.trim="filters.collectorId" clearable placeholder="全部采集器" /></el-form-item>
      <el-form-item label="批次状态">
        <el-select v-model="filters.status" clearable placeholder="全部" style="width: 140px">
          <el-option v-for="s in ['PENDING','RUNNING','SUCCESS','PARTIAL','FAILED','CANCELLED']"
              :key="s" :value="s" :label="s === 'PENDING' ? '等待中' : statusNames[s]" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" native-type="submit">搜索</el-button>
        <el-button icon="Refresh" @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="rows">
      <el-table-column label="批次 ID" prop="batchId" width="90" />
      <el-table-column label="采集器" prop="collectorName" min-width="190" />
      <el-table-column label="批次编号" prop="batchNo" min-width="145" show-overflow-tooltip />
      <el-table-column label="状态" width="105">
        <template #default="{ row }"><StateTag :value="row.batchStatus" pending="等待中" /></template>
      </el-table-column>
      <el-table-column label="已交付" width="85" align="right">
        <template #default="{ row }">{{ row.fetchedCount ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="已入库" prop="storedCount" width="85" align="right" />
      <el-table-column label="现存" prop="retainedCount" width="75" align="right" />
      <el-table-column label="开始时间" width="175"><template #default="{ row }">{{ time(row.startedAt) }}</template></el-table-column>
      <el-table-column label="结束时间" width="175"><template #default="{ row }">{{ time(row.finishedAt) }}</template></el-table-column>
      <el-table-column label="操作" fixed="right" width="145">
        <template #default="{ row }">
          <el-button v-hasPermi="['collection:batch:query']" link type="primary" @click="show(row.batchId)">详情</el-button>
          <el-button v-hasPermi="['collection:item:list']" link type="primary"
              @click="router.push({path:'/collection/items',query:{batchNo:row.batchNo}})">原数据</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
    <el-dialog v-model="visible" title="采集批次详情" width="min(720px, 94vw)" append-to-body>
      <el-descriptions v-if="current" border :column="2">
        <el-descriptions-item label="采集器" :span="2">{{ current.collectorName }} · {{ current.collectorVersion }}</el-descriptions-item>
        <el-descriptions-item label="批次编号" :span="2">{{ current.batchNo }}</el-descriptions-item>
        <el-descriptions-item label="运行编号" :span="2">{{ current.runId || '—' }}</el-descriptions-item>
        <el-descriptions-item label="执行状态"><StateTag :value="current.batchStatus" pending="等待中" /></el-descriptions-item>
        <el-descriptions-item label="发起人">{{ current.triggerBy }}</el-descriptions-item>
        <el-descriptions-item label="开始时间">{{ time(current.startedAt) }}</el-descriptions-item>
        <el-descriptions-item label="结束时间">{{ time(current.finishedAt) }}</el-descriptions-item>
        <el-descriptions-item label="范围完成 / 发现">
          {{ current.scopesCompleted ?? '—' }} / {{ current.scopesDiscovered ?? '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="入库 / 交付">{{ current.storedCount }} / {{ current.fetchedCount ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="当前保留原件" :span="2">{{ current.retainedCount }}</el-descriptions-item>
        <el-descriptions-item label="范围发现失败">{{ current.discoveryFailures ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="原件采集失败">{{ current.itemFailures ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="异常摘要" :span="2">{{ current.errorSummary || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts" name="CollectionBatches">
import { useRoute, useRouter } from 'vue-router'
import { detail, type Batch } from '@/api/collection'
import { statusNames, useList, time } from '../shared'
import StateTag from '../StateTag.vue'

const route = useRoute()
const router = useRouter()
const filters = reactive({ collectorId: '', status: '' })
const { rows, total, page, limit, loading, load, search, reset } = useList<Batch>('batches', filters)
const current = ref<Batch>()
const visible = ref(false)
watch(() => route.query.collectorId, (id: unknown) => {
  filters.collectorId = String(id || '')
  search()
}, { immediate: true })

async function show(id: number) {
  current.value = (await detail<Batch>('batches', id)).data
  visible.value = true
}

function active(batch: Batch) {
  return ['PENDING', 'RUNNING'].includes(batch.batchStatus)
}

let polling = false
const timer = window.setInterval(async () => {
  if (polling || loading.value || document.hidden) return
  polling = true
  try {
    if (rows.value.some(active)) await load(true)
    if (visible.value && current.value && active(current.value)) {
      const id = current.value.batchId
      const response = await detail<Batch>('batches', id)
      if (current.value?.batchId === id) current.value = response.data
    }
  } finally {
    polling = false
  }
}, 5000)
onBeforeUnmount(() => window.clearInterval(timer))
</script>
