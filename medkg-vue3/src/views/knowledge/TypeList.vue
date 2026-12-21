<template>
  <div>
    <KnowledgeList ref="table" :section="section" :placeholder="title+'名称或编码'" :statuses="['ENABLED','DISABLED']">
      <template #actions>
        <el-button v-hasPermi="['knowledge:types']" icon="Plus" type="primary" @click="edit()">新增{{ title }}</el-button>
      </template>
      <el-table-column :label="title" min-width="145">
        <template #default="{row}">
          <span v-if="row.color" class="dot" :style="{backgroundColor:row.color}" />{{ row[prefix+'_name'] }}
        </template>
      </el-table-column>
      <el-table-column label="编码" :prop="prefix+'_code'" min-width="190" />
      <el-table-column v-if="relation" label="方向" min-width="165">
        <template #default="{row}">
          {{ typeName(row.source_type_id) }} {{ row.is_directed ? '→' : '↔' }} {{ typeName(row.target_type_id) }}
        </template>
      </el-table-column>
      <el-table-column v-if="relation" label="反向名称" prop="reverse_name" />
      <el-table-column v-if="prefix==='attribute'" label="值类型" prop="data_type" />
      <el-table-column v-if="!relation" label="排序" prop="sort_order" width="80" />
      <el-table-column label="说明" prop="description" min-width="170" show-overflow-tooltip />
      <el-table-column label="状态" width="100"><template #default="{row}">{{ labels[row.status] }}</template></el-table-column>
      <el-table-column label="操作" width="110">
        <template #default="{row}"><el-button v-hasPermi="['knowledge:types']" link type="primary" @click="edit(row)">编辑</el-button></template>
      </el-table-column>
    </KnowledgeList>
    <el-dialog v-model="open" :title="(form.id?'编辑':'新增')+title" width="min(530px,94vw)">
      <el-form label-width="105px">
        <el-form-item label="类型名称" required><el-input v-model.trim="form.name" maxlength="128" /></el-form-item>
        <el-form-item label="类型编码" required><el-input v-model.trim="form.code" :disabled="!!form.id" placeholder="大写英文、数字、下划线" /></el-form-item>
        <template v-if="relation">
          <el-form-item v-for="key in ['source_type_id','target_type_id']" :key="key" :label="key==='source_type_id'?'头实体类型':'尾实体类型'" required>
            <el-select v-model="form[key]" :disabled="!!form.id">
              <el-option v-for="t in types" :key="t.type_id" :label="t.type_name" :value="t.type_id" />
            </el-select>
          </el-form-item>
          <el-form-item label="有方向"><el-switch v-model="form.is_directed" :active-value="1" :inactive-value="0" :disabled="!!form.id" /></el-form-item>
          <el-form-item label="反向名称"><el-input v-model="form.reverse_name" /></el-form-item>
        </template>
        <el-form-item v-else label="排序"><el-input-number v-model="form.sort_order" :min="0" /></el-form-item>
        <el-form-item v-if="prefix==='attribute'" label="值类型">
          <el-select v-model="form.data_type"><el-option v-for="v in ['TEXT','NUMBER','JSON','DATE']" :key="v" :value="v" /></el-select>
        </el-form-item>
        <template v-if="prefix==='type'">
          <el-form-item label="节点颜色"><el-color-picker v-model="form.color" /></el-form-item>
          <el-form-item label="节点图标"><el-input v-model="form.icon" placeholder="图标标识" /></el-form-item>
        </template>
        <el-form-item label="说明"><el-input v-model="form.description" type="textarea" maxlength="500" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="form.status" active-value="ENABLED" inactive-value="DISABLED" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="open=false">取消</el-button><el-button type="primary" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>
<script setup lang="ts">
import { ElMessage } from 'element-plus'
import KnowledgeList from './KnowledgeList.vue'
import { labels, fetchPage, modify, type Row } from '@/api/knowledge'
const props = defineProps<{section:string, title:string}>()
const prefix = props.section === 'entityTypes' ? 'type' : props.section === 'attributeTypes' ? 'attribute' : 'relation'
const relation = prefix === 'relation'
const types = ref<Row[]>([])
const open = ref(false)
const table = ref()
const form = ref<Row>({})
if (relation) fetchPage('entityTypes', { pageSize:500 }).then(page => types.value = page.rows)

function typeName(id: number) {
  return types.value.find((t: Row) => t.type_id === id)?.type_name || id
}

function edit(row?: Row) {
  form.value = { status:'ENABLED', sort_order:0, is_directed:1, data_type:'TEXT', color:'#3575DA', ...row,
    id:row?.[prefix==='type'?'type_id':prefix+'_type_id'], code:row?.[prefix+'_code'], name:row?.[prefix+'_name'] }
  open.value = true
}

async function save() {
  if (!form.value.name || !form.value.code) return ElMessage.warning('请填写类型名称与编码')
  await modify('types/'+props.section, form.value)
  open.value = false
  table.value.load()
}
</script>
<style scoped>
.dot { display:inline-block; width:10px; height:10px; border-radius:50%; margin-right:8px; }
</style>
