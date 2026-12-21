<template>
  <div>
    <KnowledgeList section="evidence" placeholder="头实体或尾实体名称">
      <el-table-column label="知识关系" min-width="240">
        <template #default="{row}">{{ row.head_name }} → {{ row.relation_name }} → {{ row.tail_name }}</template>
      </el-table-column>
      <el-table-column label="数据集" min-width="140">
        <template #default="{row}">{{ row.dataset_name }} #{{ row.dataset_id }}</template>
      </el-table-column>
      <el-table-column prop="line_number" label="原始行号" width="90" />
      <el-table-column prop="source_field" label="字段位置" min-width="150" />
      <el-table-column prop="evidence_text" label="证据内容" min-width="200" show-overflow-tooltip />
      <el-table-column label="提取方式" width="100"><template #default="{row}">{{ row.extraction_method==='RULE'?'规则提取':row.extraction_method }}</template></el-table-column>
      <el-table-column label="操作" width="110"><template #default="{row}">
        <el-button link type="primary" @click="dialog.show(row.record_id)">查看原文</el-button>
      </template></el-table-column>
    </KnowledgeList>
    <RecordDialog ref="dialog" />
  </div>
</template>
<script setup lang="ts" name="Evidence">
import KnowledgeList from '../KnowledgeList.vue'
import RecordDialog from '../RecordDialog.vue'
const dialog = ref()
</script>
