<template>
  <el-dialog v-model="open" width="min(850px,95vw)" title="原始记录" append-to-body>
    <template v-if="record">
      <p>{{ record.dataset_name }} #{{ record.dataset_id }} · 第 {{ record.line_number }} 行 · {{ record.external_id }}</p>
      <el-alert v-if="record.error_message" :title="record.error_message" type="warning" :closable="false" />
      <el-button v-for="entity in record.entities" :key="entity.entity_id" type="primary" link
          @click="visit(entity.entity_id)">查看实体 · {{ entity.entity_name }}</el-button>
      <pre>{{ pretty(record.raw_content) }}</pre>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { fetchDetail, pretty, type Row } from '@/api/knowledge'
const router = useRouter()
const record = ref<Row>()
const open = ref(false)
async function show(id: number) {
  record.value = await fetchDetail('records', id)
  open.value = true
}
function visit(id: number) {
  open.value = false
  router.push({path:'/knowledge/entities',query:{open:id}})
}
defineExpose({show})
</script>
<style scoped>
pre { white-space:pre-wrap; overflow-wrap:anywhere; max-height:55vh; overflow:auto; padding:16px; background:var(--el-fill-color-light); line-height:1.7; }
</style>
