<template>
  <div class="app-container">
    <el-form inline @submit.prevent="search">
      <el-form-item><el-input v-model.trim="filters.keyword" :placeholder="placeholder" clearable style="width:240px" /></el-form-item>
      <el-form-item v-if="statuses">
        <el-select v-model="filters.status" clearable placeholder="全部状态" style="width:145px">
          <el-option v-for="state in statuses" :key="state" :label="labels[state]" :value="state" />
        </el-select>
      </el-form-item>
      <slot name="filter" :filters="filters" />
      <el-form-item>
        <el-button type="primary" native-type="submit" icon="Search">搜索</el-button>
        <el-button icon="Refresh" @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <div class="kg-actions">
      <el-tag v-for="[key,value] in context" :key="key" closable @close="reset">{{ contextLabels[key] }} #{{ value }}</el-tag>
      <slot name="actions" />
      <el-button icon="Refresh" circle aria-label="刷新列表" @click="load()" />
    </div>
    <el-table :data="rows" v-loading="loading" stripe>
      <slot />
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
  </div>
</template>
<script setup lang="ts">
import { fetchPage, labels, type Row } from '@/api/knowledge'
const props = defineProps<{ section: string, placeholder: string, statuses?: string[], poll?: boolean }>()
const route = useRoute()
const router = useRouter()
const rows = shallowRef<Row[]>([])
const page = ref(1)
const limit = ref(10)
const total = ref(0)
const filters = reactive<Row>({})
const loading = ref(false)
const contextLabels: Record<string,string> = { datasetId: '数据集', recordId: '原始记录', relationId: '关系', entityId: '实体' }
const context = computed(() => Object.entries(route.query).filter(([key]) => key in contextLabels))
let revision = 0
let timer: number | undefined

async function load(silent = false) {
  const version = ++revision
  window.clearTimeout(timer)
  loading.value = !silent
  try {
    const response = await fetchPage(props.section, { ...Object.fromEntries(context.value), ...filters, pageNum: page.value, pageSize: limit.value })
    if (revision !== version) return
    rows.value = response.rows
    total.value = response.total
    if (props.poll && rows.value.some((r: Row) => r.import_status === 'RUNNING')) {
      timer = window.setTimeout(() => load(true), 3000)
    }
  } finally {
    if (revision === version) loading.value = false
  }
}

function search() {
  page.value = 1
  return load()
}

function reset() {
  Object.keys(filters).forEach(key => delete filters[key])
  if (context.value.length) router.replace({ path: route.path })
  else search()
}

watch(() => route.fullPath, () => {
  if (route.path === '/knowledge/' + props.section) search()
}, { immediate: true })
onBeforeUnmount(() => {
  revision++
  window.clearTimeout(timer)
})
defineExpose({ load, reset, search })
</script>
<style scoped>
.kg-actions { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; }
.kg-actions > :last-child { margin-left: auto; }
</style>
