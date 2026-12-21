<template>
  <span v-if="checkPermi(['knowledge:review'])">
    <el-button v-if="state !== 'APPROVED' && state !== 'VALID'" link type="success" @click="review(true)">通过</el-button>
    <el-button v-if="state !== 'REJECTED' && state !== 'INVALID'" link type="danger" @click="review(false)">驳回</el-button>
  </span>
</template>
<script setup lang="ts">
import { ElMessageBox } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { modify } from '@/api/knowledge'
const props = defineProps<{ section: string, id: number, state: string }>()
const emit = defineEmits(['changed'])
async function review(approve: boolean) {
  if (!await ElMessageBox.confirm('确认' + (approve ? '通过' : '驳回') + '该条数据？', '审核确认').then(() => true, () => false)) return
  await modify(props.section + '/' + props.id + '/review', undefined, 'put', { approve })
  emit('changed')
}
</script>
<style scoped>
span { margin-left: 12px; }
</style>
