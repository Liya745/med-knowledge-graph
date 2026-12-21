<template>
  <div>
    <KnowledgeList ref="table" section="records" placeholder="记录名称或上游 ID" :statuses="['VALID','REVIEW','INVALID','PENDING']">
      <el-table-column prop="dataset_id" label="数据集 ID" width="100" />
      <el-table-column prop="line_number" label="原始行号" width="105" />
      <el-table-column prop="record_name" label="记录名称" min-width="175" />
      <el-table-column label="处理状态" width="100"><template #default="{row}">{{ labels[row.process_status] }}</template></el-table-column>
      <el-table-column label="质量" width="95"><template #default="{row}">{{ labels[row.quality_status] }}</template></el-table-column>
      <el-table-column prop="error_message" label="原因" show-overflow-tooltip min-width="170" />
      <el-table-column label="操作" width="315" fixed="right">
        <template #default="{row}">
          <el-button link type="primary" @click="show(row.record_id)">原文</el-button>
          <el-button link type="primary" @click="proof(row.record_id)">关联知识</el-button>
          <el-button v-hasPermi="['knowledge:import']" link type="primary" :disabled="row.process_status==='SKIPPED'"
              @click="retry(row.record_id)">重新处理</el-button>
          <ReviewButtons v-if="row.process_status==='SUCCESS'" section="records" :id="row.record_id" :state="row.quality_status" @changed="table.load()" />
        </template>
      </el-table-column>
    </KnowledgeList>
    <RecordDialog ref="dialog" />
  </div>
</template>
<script setup lang="ts" name="Records">
import KnowledgeList from '../KnowledgeList.vue'
import RecordDialog from '../RecordDialog.vue'
import ReviewButtons from '../ReviewButtons.vue'
import { labels, modify } from '@/api/knowledge'
import { ElMessage } from 'element-plus'
const router = useRouter()
const table = ref()
const dialog = ref()
async function retry(id: number) {
  await modify('records/' + id + '/retry')
  ElMessage.success('已重新处理')
  table.value.load()
}
function show(id: number) {
  dialog.value.show(id)
}
function proof(recordId: number) {
  router.push({path:'/knowledge/evidence', query:{recordId}})
}
</script>
