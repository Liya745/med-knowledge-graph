<template>
  <el-select v-model="value" filterable remote clearable :remote-method="search" placeholder="输入实体名称搜索" :loading="loading">
    <el-option v-for="e in options" :key="e.entity_id" :label="e.entity_name+' · '+e.type_name+' #'+e.entity_id" :value="e.entity_id" />
  </el-select>
</template>
<script setup lang="ts">
import { fetchPage, type Row } from '@/api/knowledge'
const value = defineModel<number>()
const props = defineProps<{typeId?:number, initial?:Row}>()
const options = ref<Row[]>(props.initial ? [props.initial] : [])
const loading = ref(false)
let serial = 0
async function search(keyword: string) {
  const request = ++serial
  loading.value = true
  try {
    const page = await fetchPage('entities',{keyword, typeId:props.typeId, pageSize:30})
    if (serial === request) options.value = page.rows
  } finally {
    if (serial === request) loading.value = false
  }
}
</script>
