<template>
  <div>
    <KnowledgeList ref="table" section="relations" placeholder="头实体或尾实体名称" :statuses="['PENDING','APPROVED','REJECTED']">
      <template #filter="{filters}">
        <el-form-item>
          <el-select v-model="filters.typeId" filterable clearable placeholder="全部关系类型" style="width:175px">
            <el-option v-for="t in types" :key="t.relation_type_id" :value="t.relation_type_id" :label="t.relation_name" />
          </el-select>
        </el-form-item>
      </template>
      <template #actions><el-button v-hasPermi="['knowledge:edit']" type="primary" icon="Plus" @click="edit()">新增关系</el-button></template>
      <el-table-column label="头实体" min-width="160">
        <template #default="{row}"><el-button link type="primary" @click="visit(row.source_entity_id)">{{ row.head_name }}</el-button></template>
      </el-table-column>
      <el-table-column prop="relation_name" label="关系类型" min-width="140" />
      <el-table-column label="尾实体" min-width="160">
        <template #default="{row}"><el-button link type="primary" @click="visit(row.target_entity_id)">{{ row.tail_name }}</el-button></template>
      </el-table-column>
      <el-table-column label="审核" width="100"><template #default="{row}">{{ labels[row.review_status] }}</template></el-table-column>
      <el-table-column label="操作" width="300" fixed="right">
        <template #default="{row}">
          <el-button link type="primary" @click="router.push({path:'/knowledge/evidence',query:{relationId:row.relation_id}})">证据</el-button>
          <el-button v-hasPermi="['knowledge:edit']" link type="primary" @click="edit(row)">编辑</el-button>
          <ReviewButtons section="relations" :id="row.relation_id" :state="row.review_status" @changed="table.load()" />
          <el-button v-hasPermi="['knowledge:remove']" link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </KnowledgeList>
    <el-dialog v-model="open" title="维护关系" destroy-on-close width="min(520px,94vw)">
      <el-form label-width="90px">
        <el-form-item label="关系类型">
          <el-select v-model="form.relation_type_id" filterable @change="resetPair">
            <el-option v-for="t in types" :key="t.relation_type_id" :value="t.relation_type_id" :label="t.relation_name" :disabled="t.status!=='ENABLED'" />
          </el-select>
        </el-form-item>
        <template v-if="type">
          <el-form-item label="头实体">
            <EntityPicker :key="'s'+type.relation_type_id" v-model="form.source_entity_id" :type-id="type.source_type_id" :initial="heads" />
          </el-form-item>
          <el-form-item label="尾实体">
            <EntityPicker :key="'t'+type.relation_type_id" v-model="form.target_entity_id" :type-id="type.target_type_id" :initial="tails" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer><el-button type="primary" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>
<script setup lang="ts" name="Relations">
import { ElMessageBox, ElMessage } from 'element-plus'
import { labels, fetchPage, modify, type Row } from '@/api/knowledge'
import KnowledgeList from '../KnowledgeList.vue'
import ReviewButtons from '../ReviewButtons.vue'
import EntityPicker from '../EntityPicker.vue'
const table = ref()
const open = ref(false)
const router = useRouter()
const types = ref<Row[]>([])
const form = ref<Row>({})
const heads = ref<Row>()
const tails = ref<Row>()
const type = computed(() => types.value.find((t: Row) => t.relation_type_id === form.value.relation_type_id))
fetchPage('relationTypes',{pageSize:500}).then(page => types.value = page.rows)

function visit(open: number) {
  router.push({path:'/knowledge/entities', query:{open}})
}

function resetPair() {
  heads.value = tails.value = undefined
  form.value.source_entity_id = form.value.target_entity_id = undefined
}

function edit(row?: Row) {
  form.value = {id:row?.relation_id, relation_type_id:row?.relation_type_id}
  resetPair()
  if (row) {
    form.value.source_entity_id = row.source_entity_id
    form.value.target_entity_id = row.target_entity_id
    heads.value = {entity_id:row.source_entity_id,entity_name:row.head_name,type_name:'头实体'}
    tails.value = {entity_id:row.target_entity_id,entity_name:row.tail_name,type_name:'尾实体'}
  }
  open.value = true
}

async function save() {
  if (!form.value.source_entity_id || !form.value.target_entity_id) return ElMessage.warning('请选好关系类型及两端实体')
  await modify('relations/save', form.value)
  open.value = false
  table.value.load()
}

async function remove(row: Row) {
  const message = `确认删除「${row.head_name} → ${row.relation_name} → ${row.tail_name}」及关联证据？重新导入时可能再次生成。`
  if (!await ElMessageBox.confirm(message,'删除关系',{type:'warning'}).then(() => true, () => false)) return
  await modify('relations/'+row.relation_id, undefined,'delete')
  table.value.load()
}
</script>
