<template>
  <div class="app-container">
    <el-form inline @submit.prevent="search">
      <el-form-item label="来源">
        <el-input v-model.trim="filters.keyword" placeholder="名称或编码" clearable />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" clearable placeholder="全部" style="width: 140px">
          <el-option label="已启用" value="ENABLED" />
          <el-option label="已停用" value="DISABLED" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" native-type="submit">搜索</el-button>
        <el-button icon="Refresh" @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="rows">
      <el-table-column label="来源名称" prop="sourceName" min-width="200" />
      <el-table-column label="编码" prop="sourceCode" min-width="120" />
      <el-table-column label="网站" min-width="150">
        <template #default="{ row }">
          <el-link type="primary" :href="safeUrl(row.homepageUrl)" target="_blank" rel="noopener noreferrer">访问官网</el-link>
          <el-link v-if="safeUrl(row.termsUrl)" type="primary" :href="row.termsUrl" target="_blank" rel="noopener noreferrer">使用说明</el-link>
        </template>
      </el-table-column>
      <el-table-column label="来源说明" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">{{ row.remark || row.homepageUrl }}</template>
      </el-table-column>
      <el-table-column label="采集器数" prop="collectorCount" width="90" align="center" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }"><StateTag :value="row.sourceStatus" /></template>
      </el-table-column>
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['collection:collector:list']" link type="primary"
              @click="router.push({path:'/collection/collectors',query:{sourceId:row.sourceId,source:row.sourceName}})">查看采集器</el-button>
          <el-button v-hasPermi="['collection:source:edit']" link type="primary"
              @click="toggle(row)">{{ row.sourceStatus === 'ENABLED' ? '停用' : '启用' }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
  </div>
</template>
<script setup lang="ts" name="CollectionSources">
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { setSource, type Source } from '@/api/collection'
import { useList, safeUrl, confirmAction } from '../shared'
import StateTag from '../StateTag.vue'

const router = useRouter()
const filters = reactive({ keyword: '', status: '' })
const { rows, total, page, limit, loading, load, search, reset } = useList<Source>('sources', filters)
load()

async function toggle(row: Source) {
  const enable = row.sourceStatus !== 'ENABLED'
  const message = enable ? '确认启用该来源？' : '停用后该来源下的采集器将无法发起新批次，确认停用？'
  if (!await confirmAction(message)) return
  await setSource(row.sourceId, enable)
  ElMessage.success('来源状态已更新')
  await load()
}
</script>
<style scoped>
.el-link + .el-link { margin-left: 12px; }
</style>
