<script setup lang="ts">
import { computed,ref,shallowRef } from 'vue'
import { useRoute,useRouter } from 'vue-router'
import { ArrowLeftRight, Route, Share2, Search } from 'lucide-vue-next'
import Lookup from './Lookup.vue'
import Graph from './Graph.vue'
import { get,detail,message,type NodeInfo,type Network,type Edge } from './api'
const route=useRoute(),router=useRouter()
const first=ref<NodeInfo>()
const second=ref<NodeInfo>()
const paths=ref(true)
const depth=ref(3)
const loading=ref(false)
const error=ref('')
const results=shallowRef<Network[]>()
const index=ref(0)
const selected=ref<Edge>()
const current=computed(()=>results.value?.[index.value])
const names=computed(()=>new Map(current.value?.nodes.map(n=>[n.id,n.name])))
const common=computed(()=>current.value?.nodes.filter(n=>n.id!==first.value?.id && n.id!==second.value?.id) || [])
const steps=computed(()=>{
  let cursor=first.value?.id
  return current.value?.edges.map(e=>{
    const from=cursor
    cursor=from===e.source?e.target:e.source
    return {to:cursor,label:e.name,arrow:from===e.source?'→':'←'}
  })
})
const ordered=computed(()=>{
  if(!paths.value) return current.value?.nodes || []
  const sequence=[first.value?.id,...(steps.value || []).map(s=>s.to)]
  return sequence.map(id=>current.value?.nodes.find(n=>n.id===id)).filter((n):n is NodeInfo=>!!n)
})
let version=0
function reset(){
  version++
  results.value=undefined
  selected.value=undefined
  error.value=''
  index.value=0
  loading.value=false
}
function swap(){
  if(!first.value || !second.value) return
  const old=first.value
  first.value=second.value
  second.value=old
  reset()
}
async function run(){
  reset()
  if(!first.value || !second.value || first.value.id===second.value.id){
    error.value='请从联想列表中选择两个不同的实体'
    return
  }
  loading.value=true
  const token=version
  const params={a:String(first.value.id),b:String(second.value.id),depth:String(depth.value)}
  try{
    const networks=paths.value?await get<Network[]>('/paths',params):[await get<Network>('/common',params)]
    if(version===token) results.value=networks.filter(n=>n.edges.length)
  }catch(e){if(token===version) error.value=message(e)}
  finally{if(token===version) loading.value=false}
}
if(route.query.a) detail(Number(route.query.a)).then(d=>{if(!first.value) first.value=d.entity}).catch(e=>error.value=message(e))
</script>
<template>
  <main class="wrap page">
    <div class="page-heading"><h1>关联查询</h1></div>
    <section class="panel article">
      <div class="filters">
        <button :class="{on:paths}" @click="paths=true;reset()"><Route :size="17"/>最短路径</button>
        <button :class="{on:!paths}" @click="paths=false;reset()"><Share2 :size="17"/>共同邻居</button>
      </div>
      <div class="pair">
        <Lookup picker :initial="first?.name" placeholder="起始实体，例如糖尿病"
          @pick="first=$event;reset()" @clear="first=undefined;reset()"/>
        <button title="交换实体" @click="swap"><ArrowLeftRight :size="19"/></button>
        <Lookup picker :initial="second?.name" placeholder="目标实体，例如高血压"
          @pick="second=$event;reset()" @clear="second=undefined;reset()"/>
        <select v-if="paths" aria-label="最大深度" v-model.number="depth" @change="reset">
          <option v-for="n in 5" :key="n" :value="n">最多 {{n}} 层</option>
        </select>
        <button class="primary" @click="run" :disabled="loading"><Search :size="17"/>开始查询</button>
      </div>
      <small>{{paths?'沿两个方向查找，最多展示 5 条等长最短路径，箭头表示原关系方向。':'查找同时与两个实体直接相连的医学概念。'}}</small>
    </section>
    <div v-if="error || loading || results?.length===0" class="notice">{{error || (loading?'查询中…':'当前范围内未找到关联')}}</div>
    <section v-if="current" class="panel article">
      <div v-if="paths" class="filters">
        <button v-for="(_,i) in results" :key="i" :class="{on:index===i}" @click="index=i;selected=undefined">路径 {{i+1}}</button>
      </div>
      <div v-if="paths" class="steps">
        <RouterLink :to="'/entity/'+first?.id">{{first?.name}}</RouterLink>
        <template v-for="s in steps" :key="s.to"><small>{{s.arrow}} {{s.label}} {{s.arrow}}</small>
          <RouterLink :to="'/entity/'+s.to">{{names.get(s.to)}}</RouterLink></template>
      </div>
      <template v-else>
        <h2>共同邻居 · {{common.length}}</h2>
        <div class="related"><RouterLink v-for="n in common" :key="n.id" :to="'/entity/'+n.id">{{n.name}} <small>{{n.label}}</small></RouterLink></div>
      </template>
      <Graph v-if="current.nodes.length<=50" :nodes="ordered" :edges="current.edges" :path="paths" :center="first!.id" :layout="paths?'path':'force'"
        @select="router.push('/entity/'+$event)" @edge="selected=$event"/>
      <p v-if="selected">{{names.get(selected.source)}} → {{selected.name}} → {{names.get(selected.target)}}</p>
    </section>
  </main>
</template>
