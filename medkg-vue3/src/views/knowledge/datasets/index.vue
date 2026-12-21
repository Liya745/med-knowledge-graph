<template>
  <div>
    <KnowledgeList ref="table" section="datasets" placeholder="数据集名称或文件名" :statuses="states" poll>
      <template #actions>
        <el-button v-hasPermi="['knowledge:import']" type="primary" icon="Upload" @click="open=true">上传数据集</el-button>
      </template>
      <el-table-column prop="dataset_name" label="数据集" min-width="155" />
      <el-table-column label="文件与版本" min-width="180">
        <template #default="{row}">{{ row.file_name }} · {{ row.dataset_version.slice(0,10) }}</template>
      </el-table-column>
      <el-table-column label="导入状态" width="110">
        <template #default="{row}"><el-tag :type="color(row.import_status)">{{ labels[row.import_status] }}</el-tag></template>
      </el-table-column>
      <el-table-column label="已处理 / 总数" min-width="165">
        <template #default="{row}">
          {{ row.processed_count }} / {{ row.record_count }}
          <el-progress :percentage="Math.floor(100*row.processed_count/(row.record_count || 1))" :show-text="false" />
        </template>
      </el-table-column>
      <el-table-column prop="review_count" label="待复核" width="85" />
      <el-table-column prop="invalid_count" label="无效" width="75" />
      <el-table-column label="操作" width="235" fixed="right">
        <template #default="{row}">
          <el-button v-hasPermi="['knowledge:import']" type="primary" link :disabled="!!row.active_import" @click="start(row)">
            {{ row.import_status === 'PENDING' ? '开始导入' : '重新处理' }}
          </el-button>
          <el-button link type="primary" @click="show(row)">详情</el-button>
          <el-button link type="primary" @click="router.push({path:'/knowledge/records',query:{datasetId:row.dataset_id}})">原始记录</el-button>
        </template>
      </el-table-column>
    </KnowledgeList>
    <el-dialog v-model="open" title="上传医学知识数据集" width="min(510px,94vw)" :close-on-click-modal="false" :show-close="!busy">
      <el-form label-position="top">
        <el-form-item label="解析器"><el-select v-model="parser"><el-option label="中文疾病百科 · medical.json" value="MEDICAL_JSON" /></el-select></el-form-item>
        <el-form-item label="UTF-8 文件，每行一个 JSON 对象，最大 64 MiB">
          <input type="file" accept=".json,.jsonl" :disabled="busy" @change="choose" />
        </el-form-item>
        <el-progress v-if="busy" :percentage="percent" />
      </el-form>
      <template #footer><el-button type="primary" :loading="busy" :disabled="!file" @click="upload">上传并登记</el-button></template>
    </el-dialog>
    <el-dialog v-model="info" title="数据集详情" width="min(660px,94vw)">
      <el-descriptions v-if="current" :column="1" border>
        <el-descriptions-item label="文件摘要">{{ current.dataset_version }}</el-descriptions-item>
        <el-descriptions-item label="原件位置">{{ current.oss_object_key }}</el-descriptions-item>
        <el-descriptions-item label="来源">{{ current.source_url }}</el-descriptions-item>
        <el-descriptions-item label="更新时间">{{ current.update_time }}</el-descriptions-item>
        <el-descriptions-item label="跳过记录">{{ current.skipped_count }}</el-descriptions-item>
        <el-descriptions-item label="处理说明">{{ current.import_error || (current.invalid_count ? '存在无效记录，请查看原始记录。' : '—') }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>
<script setup lang="ts" name="Datasets">
import { ElMessage, ElMessageBox } from 'element-plus'
import KnowledgeList from '../KnowledgeList.vue'
import { labels, modify, uploadDataset, type Row } from '@/api/knowledge'
const states = ['PENDING','RUNNING','SUCCESS','PARTIAL','FAILED']
const table = ref()
const router = useRouter()
const parser = ref('MEDICAL_JSON')
const open = ref(false)
const info = ref(false)
const current = ref<Row>()
const busy = ref(false)
const percent = ref(0)
const file = shallowRef<File>()

function color(state: string) {
  return state === 'FAILED' ? 'danger' : state === 'SUCCESS' ? 'success' : state === 'PARTIAL' ? 'warning' : 'primary'
}

function show(row: Row) {
  current.value = row
  info.value = true
}

function choose(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0]
}

async function upload() {
  const data = file.value
  if (!data) return
  if (data.size > 67108864) return ElMessage.error('文件超过 64 MiB')
  busy.value = true
  percent.value = 0
  try {
    const result = await uploadDataset(data, parser.value, event => percent.value = Math.floor(event.loaded * 100 / data.size))
    ElMessage.success('已登记数据集 #' + result.data.datasetId + '，可点击开始导入')
    open.value = false
    table.value.reset()
  } finally {
    busy.value = false
  }
}

async function start(row: Row) {
  if (!await ElMessageBox.confirm('确认处理此文件？已存在的实体和关系将复用。', '导入知识').then(() => true, () => false)) return
  await modify('datasets/' + row.dataset_id + '/import')
  ElMessage.success('导入任务已启动')
  table.value.load()
}
</script>
