<template>
  <div class="app-container">
    <el-form inline @submit.prevent="search">
      <el-form-item label="用户"><el-input v-model.trim="filters.keyword" clearable placeholder="邮箱或昵称" /></el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" clearable placeholder="全部" style="width: 130px">
          <el-option label="正常" value="0" />
          <el-option label="已停用" value="1" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" native-type="submit">搜索</el-button>
        <el-button icon="Refresh" @click="reset">重置</el-button>
      </el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="rows" row-key="userId">
      <el-table-column label="用户 ID" prop="userId" width="95" />
      <el-table-column label="昵称" prop="nickname" min-width="135" show-overflow-tooltip />
      <el-table-column label="邮箱" prop="email" min-width="215" show-overflow-tooltip />
      <el-table-column label="状态" width="95">
        <template #default="{ row }"><el-tag :type="row.status ? 'danger' : 'success'">{{ row.status ? '已停用' : '正常' }}</el-tag></template>
      </el-table-column>
      <el-table-column label="注册时间" width="180"><template #default="{ row }">{{ time(row.createdAt) }}</template></el-table-column>
      <el-table-column label="最近登录" width="180"><template #default="{ row }">{{ time(row.lastLoginAt) }}</template></el-table-column>
      <el-table-column label="操作" fixed="right" width="145">
        <template #default="{ row }">
          <el-button v-hasPermi="['collection:webUser:edit']" link type="primary" :disabled="busy" @click="update(row, false)">
            {{ row.status ? '启用' : '停用' }}
          </el-button>
          <el-button v-hasPermi="['collection:webUser:remove']" link type="danger" :disabled="busy" @click="update(row, true)">注销</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total" v-model:page="page" v-model:limit="limit" :total="total" @pagination="load()" />
  </div>
</template>

<script setup lang="ts" name="CollectionUsers">
import { ElMessage } from 'element-plus'
import { removeWebUser, setWebUser } from '@/api/collection'
import { useList, confirmAction, time } from '../shared'

interface WebUser { userId: number; email: string; nickname: string; status: number; createdAt: string; lastLoginAt: string }
const filters = reactive({ keyword: '', status: '' })
const { rows, total, page, limit, loading, load, search, reset } = useList<WebUser>('users', filters)
const busy = ref(false)
load()

async function update(row: WebUser, remove: boolean) {
  const action = remove ? '注销' : row.status ? '启用' : '停用'
  const warning = remove ? '账号和全部对话记录将永久删除，无法恢复。' : row.status ? '' : '所有设备将退出登录。'
  if (busy.value || !await confirmAction(`确认${action} ${row.email}？${warning}`)) return
  busy.value = true
  try {
    if (remove) await removeWebUser(row.userId)
    else await setWebUser(row.userId, Boolean(row.status))
    ElMessage.success('已' + action)
    if (page.value > 1 && rows.value.length === 1 && (remove || filters.status)) page.value--
    await load()
  } finally {
    busy.value = false
  }
}
</script>
