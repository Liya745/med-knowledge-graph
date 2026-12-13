<template>
  <el-tag v-if="value" :type="color" effect="light">{{ value === 'PENDING' && pending ? pending : statusNames[value] || value }}</el-tag>
</template>

<script setup lang="ts">
import { statusNames } from './shared'
const props = defineProps<{ value: string, pending?: string }>()
const color = computed(() => {
  if (['ENABLED', 'STORED', 'SUCCESS', 'NORMAL'].includes(props.value)) return 'success'
  if (['FAILED', 'INVALID', 'MISSING'].includes(props.value)) return 'danger'
  if (['PENDING', 'PARTIAL'].includes(props.value)) return 'warning'
  return props.value === 'RUNNING' ? 'primary' : 'info'
})
</script>
