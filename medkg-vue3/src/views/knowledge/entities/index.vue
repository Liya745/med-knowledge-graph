<template>
  <div>
    <KnowledgeList ref="table" section="entities" placeholder="实体名称、别名或编码" :statuses="['PENDING','APPROVED','REJECTED']">
      <template #filter="{filters}">
        <el-form-item>
          <el-select v-model="filters.typeId" placeholder="全部实体类型" clearable filterable style="width:170px">
            <el-option v-for="t in types" :key="t.type_id" :value="t.type_id" :label="t.type_name" />
          </el-select>
        </el-form-item>
      </template>
      <template #actions>
        <el-button v-hasPermi="['knowledge:edit']" type="primary" icon="Plus" @click="edit('entities')">新增实体</el-button>
      </template>
      <el-table-column label="名称" min-width="185">
        <template #default="{row}"><el-button link type="primary" @click="show(row.entity_id)">{{ row.entity_name }}</el-button></template>
      </el-table-column>
      <el-table-column label="类型" width="135">
        <template #default="{row}"><span class="dot" :style="{backgroundColor:row.color}" />{{ row.type_name }}</template>
      </el-table-column>
      <el-table-column prop="entity_code" label="实体编码" min-width="145" show-overflow-tooltip />
      <el-table-column prop="degree" label="关联数" width="90" />
      <el-table-column label="审核" width="95"><template #default="{row}">{{ labels[row.review_status] }}</template></el-table-column>
      <el-table-column label="操作" fixed="right" width="330">
        <template #default="{row}">
          <el-button link type="primary" @click="show(row.entity_id)">详情</el-button>
          <el-button link type="primary" @click="show(row.entity_id,'graph')">图谱</el-button>
          <el-button v-hasPermi="['knowledge:edit']" link type="primary" @click="edit('entities',row)">编辑</el-button>
          <el-button v-if="canMerge" link type="primary" @click="edit('merge',row)">合并</el-button>
          <ReviewButtons section="entities" :id="row.entity_id" :state="row.review_status" @changed="table.load()" />
        </template>
      </el-table-column>
    </KnowledgeList>
    <el-drawer v-model="visible" :title="current?.entity_name + ' · ' + current?.type_name" size="min(860px, 96vw)" destroy-on-close>
      <el-tabs v-if="current" v-model="tab">
        <el-tab-pane label="基本信息与属性" name="info">
          <p>实体 #{{ current.entity_id }} · {{ current.entity_code }} · {{ labels[current.review_status] }}</p>
          <p v-if="current.description">{{ current.description }}</p>
          <el-space wrap>
            <span>别名</span>
            <el-tag v-for="alias in current.aliases" :key="alias.alias_id" :closable="alias.alias_type!=='MERGED' && canRemove"
                @close="remove('aliases',alias.alias_id)">{{ alias.alias_name }}</el-tag>
            <el-button v-hasPermi="['knowledge:edit']" link type="primary" @click="edit('aliases')">添加别名</el-button>
            <el-button v-hasPermi="['knowledge:edit']" link type="primary" @click="edit('attributes')">添加属性</el-button>
          </el-space>
          <section v-for="a in current.attributes" :key="a.attribute_id" class="property">
            <el-space wrap>
              <strong>{{ a.attribute_name }}</strong>
              <el-tag type="info">{{ labels[a.review_status] }}</el-tag>
              <el-button v-if="a.record_id" link type="primary" @click="record.show(a.record_id)">原文 · {{ a.source_field }}</el-button>
              <el-button v-hasPermi="['knowledge:edit']" link type="primary" @click="edit('attributes',a)">编辑</el-button>
              <el-button v-if="canRemove && !a.record_id" link type="danger" @click="remove('attributes',a.attribute_id)">删除</el-button>
              <ReviewButtons section="attributes" :id="a.attribute_id" :state="a.review_status" @changed="refresh" />
            </el-space>
            <p>{{ a.attribute_value }}</p>
          </section>
        </el-tab-pane>
        <el-tab-pane label="关联关系" name="links">
          <el-button type="primary" link @click="allRelations">查看全部关系</el-button>
          <el-table :data="current.edges">
            <el-table-column prop="head_name" label="头实体" />
            <el-table-column prop="relation_name" label="关系" />
            <el-table-column prop="tail_name" label="尾实体" />
            <el-table-column label="溯源" width="90"><template #default="{row}">
              <el-button link type="primary" @click="proof(row.relation_id)">证据</el-button>
            </template></el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="知识图谱" name="graph" lazy>
          <p>展示前 100 条一度关系。点击节点查看相邻实体，点击连线查看证据。</p>
          <EntityGraph :entity="current" @visit="show($event,'graph')" @proof="proof" />
        </el-tab-pane>
      </el-tabs>
    </el-drawer>
    <RecordDialog ref="record" />
    <el-dialog v-model="open" :title="titles[mode]" width="min(560px,94vw)" destroy-on-close append-to-body>
      <el-form label-width="95px">
        <template v-if="mode==='merge'">
          <el-alert type="warning" :closable="false" :title="'将「'+form.name+'」的属性、别名和关系迁移至目标实体，并移除原实体。'" />
          <el-form-item label="保留实体" required><EntityPicker v-model="form.target" :type-id="form.type_id" /></el-form-item>
        </template>
        <template v-else-if="mode==='attributes'">
          <el-form-item label="属性类型" required>
            <el-select v-model="form.attribute_type_id" :disabled="!!form.id">
              <el-option v-for="t in attributes" :key="t.attribute_type_id" :value="t.attribute_type_id" :label="t.attribute_name" />
            </el-select>
          </el-form-item>
          <el-form-item label="内容" required><el-input type="textarea" v-model="form.value" :rows="7" /></el-form-item>
        </template>
        <template v-else>
          <el-form-item label="名称" required><el-input v-model.trim="form.name" maxlength="255" /></el-form-item>
          <template v-if="mode==='entities'">
            <el-form-item label="实体类型" required>
              <el-select v-model="form.type_id" :disabled="!!form.id">
                <el-option v-for="t in types" :key="t.type_id" :label="t.type_name" :value="t.type_id" :disabled="t.status!=='ENABLED'" />
              </el-select>
            </el-form-item>
            <el-form-item label="摘要"><el-input type="textarea" v-model="form.description" :rows="4" /></el-form-item>
          </template>
        </template>
      </el-form>
      <template #footer><el-button type="primary" @click="save">{{ mode==='merge'?'确认合并':'保存' }}</el-button></template>
    </el-dialog>
  </div>
</template>
<script setup lang="ts" name="Entities">
import { ElMessageBox } from 'element-plus'
import { checkPermi } from '@/utils/permission'
import { labels, fetchPage, fetchDetail, modify, type Row } from '@/api/knowledge'
import EntityGraph from './EntityGraph.vue'
import EntityPicker from '../EntityPicker.vue'
import RecordDialog from '../RecordDialog.vue'
import KnowledgeList from '../KnowledgeList.vue'
import ReviewButtons from '../ReviewButtons.vue'

const route = useRoute()
const router = useRouter()
const table = ref()
const record = ref()
const current = ref<Row>()
const form = ref<Row>({})
const types = ref<Row[]>([])
const attributes = ref<Row[]>([])
const tab = ref('info')
const visible = ref(false)
const open = ref(false)
const mode = ref('entities')
const titles: Record<string,string> = {entities:'维护实体', attributes:'维护属性', aliases:'添加别名', merge:'合并重复实体'}
const canRemove = checkPermi(['knowledge:remove'])
const canMerge = canRemove && checkPermi(['knowledge:edit'])
fetchPage('entityTypes',{pageSize:500}).then(page => types.value = page.rows)
fetchPage('attributeTypes',{pageSize:500,status:'ENABLED'}).then(page => attributes.value = page.rows)

async function show(id: number, active = 'info') {
  current.value = await fetchDetail('entities',id)
  tab.value = active
  visible.value = true
}

watch(() => route.query.open,(id: unknown) => {
  if (id && route.path==='/knowledge/entities') show(Number(id))
},{immediate:true})

function proof(relationId: number) {
  router.push({path:'/knowledge/evidence',query:{relationId}})
}

function allRelations() {
  router.push({path:'/knowledge/relations',query:{entityId:current.value?.entity_id}})
}

function edit(action: string, row?: Row) {
  mode.value = action
  form.value = {id:row?.attribute_id ?? row?.entity_id, name:row?.entity_name, type_id:row?.type_id, description:row?.description,
    attribute_type_id:row?.attribute_type_id, value:row?.attribute_value, entity_id:current.value?.entity_id}
  open.value = true
}

async function refresh() {
  if (visible.value) await show(current.value!.entity_id,tab.value)
  table.value.load()
}

async function save() {
  if (mode.value==='merge') {
    if (!form.value.target) return
    if (!await ElMessageBox.confirm('实体合并后无法撤销，确认继续？','合并确认').then(() => true, () => false)) return
    await modify('entities/'+form.value.id+'/merge',undefined,'post',{target:form.value.target})
  } else {
    await modify(mode.value+'/save',form.value)
  }
  open.value = false
  await refresh()
}

async function remove(section: string, id: number) {
  if (!await ElMessageBox.confirm('确认删除这条信息？','删除确认').then(() => true, () => false)) return
  await modify(section+'/'+id,undefined,'delete')
  await refresh()
}
</script>
<style scoped>
.dot { display:inline-block; width:10px; height:10px; border-radius:50%; margin-right:8px; }
.property { margin-top:18px; padding-top:15px; border-top:1px solid var(--el-border-color-lighter); }
p { line-height:1.8; white-space:pre-wrap; overflow-wrap:anywhere; }
</style>
