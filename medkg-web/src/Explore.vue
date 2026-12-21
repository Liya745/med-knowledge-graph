<script setup lang="ts">
import { computed, ref, shallowRef, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, Network, RefreshCw, ChevronRight, Share2, MousePointer2, Activity } from 'lucide-vue-next'
import { detail, resolveName, colors, stats, popular, intro, message, type Detail, type NodeInfo, type Edge } from './api'
import Lookup from './Lookup.vue'
import Graph from './Graph.vue'
import Molecules from './Molecules.vue'
const route=useRoute(),router=useRouter()
const home=route.path==='/'
const root=shallowRef<Detail>()
const selected=shallowRef<Detail>()
const edge=ref<Edge>()
const error=ref('')
const loading=ref(true)
const expanded=shallowRef(new Map<number,Detail>())
const filter=ref('')
const relation=ref('')
const layout=ref('radial')
const limit=ref(home?12:20)
const depth=ref(1)
let revision=0
const relations=computed(()=>[...new Set(root.value?.edges.map(e=>e.name))])
const graph=computed(()=>{
  const nodes=new Map<number,NodeInfo>(),edges=new Map<number,Edge>()
  if(root.value) nodes.set(root.value.entity.id,root.value.entity)
  for(const d of [root.value,...expanded.value.values()]){
    if(!d || !nodes.has(d.entity.id)) continue
    const lookup=new Map(d.nodes.map(n=>[n.id,n]))
    const groups=new Map<string,Edge[]>()
    for(const e of d.edges){
      const n=lookup.get(e.source===d.entity.id?e.target:e.source)!
      if((filter.value && n.type!==filter.value) || (relation.value && relation.value!==e.name)) continue
      if(!groups.has(n.type)) groups.set(n.type,[])
      groups.get(n.type)!.push(e)
    }
    // 按类别轮流取邻居，避免单个关系类型占满整个画布。
    const queues=Array.from(groups.values())
    let added=0
    for(let i=0;queues.some(q=>q.length>i) && added<limit.value && nodes.size<100;i++){
      for(const q of queues){
        if(!q[i] || added>=limit.value || nodes.size>=100) continue
        const e=q[i]
        const n=lookup.get(e.source===d.entity.id?e.target:e.source)!
        if(!nodes.has(n.id)){nodes.set(n.id,n);added++}
        if(edges.size<150) edges.set(e.id,e)
      }
    }
  }
  return {nodes:Array.from(nodes.values()),edges:Array.from(edges.values())}
})
const legend=computed(()=>[...new Set(graph.value.nodes.map(n=>n.type))])
const names=computed(()=>new Map(graph.value.nodes.map(n=>[n.id,n.name])))
async function load() {
  loading.value=true
  error.value=''
  try{
    const id=Number(route.query.id) || (await resolveName(String(route.query.q || '糖尿病'))).id
    selected.value=root.value=await detail(id)
  } catch(e){error.value=message(e)}
  finally{loading.value=false}
}
onMounted(load)
function submit(q:string,type:string){
  if(home || type) router.push({path:'/search',query:{q,type}})
  else if(q) router.push({path:'/graph',query:{q}})
}
function pick(n:NodeInfo){router.push(home?'/entity/'+n.id:'/graph?id='+n.id)}
async function select(id:number){
  const token=++revision
  edge.value=undefined
  try{
    const data=expanded.value.get(id) || (id===root.value?.entity.id?root.value:await detail(id))
    if(token===revision) selected.value=data
  }catch(e){error.value=message(e)}
}
async function expand(id:number) {
  if(id===root.value?.entity.id){expanded.value=new Map();depth.value=1;return}
  const next=new Map(expanded.value)
  if(next.has(id)) next.delete(id)
  else {
    try { next.set(id,await detail(id)) } catch(e){error.value=message(e);return}
  }
  expanded.value=next
}
let depthToken=0
async function changeDepth(){
  const token=++depthToken
  expanded.value=new Map()
  const levels=depth.value
  try{
    for(let layer=1;layer<levels;layer++){
      const frontier=graph.value.nodes.filter(n=>n.id!==root.value?.entity.id && !expanded.value.has(n.id))
      for(const n of frontier){
        if(graph.value.nodes.length>=100) return
        const data=await detail(n.id)
        if(token!==depthToken) return
        expanded.value=new Map(expanded.value).set(n.id,data)
      }
    }
  }catch(e){error.value=message(e)}
}
function reset(){
  depthToken++
  expanded.value=new Map()
  selected.value=root.value
  edge.value=undefined
  depth.value=1
  filter.value=relation.value=''
  layout.value='radial'
}
</script>

<template>
  <section v-if="home" class="hero">
    <Molecules/>
    <div class="hero-body">
      <h1>探索<span>医学知识图谱</span></h1>
      <p>从一个医学概念出发，发现疾病、症状、检查与药物之间的联系</p>
      <Lookup @submit="submit" @pick="pick" />
      <div class="hot">常见搜索 <button v-for="name in popular" :key="name" @click="submit(name,'')">{{name}}</button></div>
    </div>
  </section>
  <main class="wrap explore">
    <div v-if="!home" class="page-heading"><h1>图谱探索</h1><Lookup placeholder="搜索中心实体…" @submit="submit" @pick="pick"/></div>
    <div class="section-title between">
      <h2><Network/>{{ home?'知识图谱探索':root?.entity.name || '关联网络' }}</h2>
      <RouterLink v-if="home" to="/graph" class="text-link">进入完整图谱 <ArrowRight :size="17"/></RouterLink>
      <button v-else @click="reset"><RefreshCw :size="15"/> 重置</button>
    </div>
    <div v-if="!home" class="controls">
      <label>类型<select v-model="filter"><option value="">全部实体</option><option v-for="(v,k) in stats.types" :key="k" :value="k">{{v}}</option></select></label>
      <label>关系<select v-model="relation"><option value="">全部关系</option><option v-for="r in relations" :key="r">{{r}}</option></select></label>
      <label>层数<select v-model.number="depth" @change="changeDepth"><option v-for="i in 3" :key="i">{{i}}</option></select></label>
      <label>邻居上限<select v-model.number="limit"><option v-for="n in [10,20,40,80]" :key="n">{{n}}</option></select></label>
      <select v-model="layout" aria-label="图谱布局"><option value="radial">环形布局</option><option value="force">力导向布局</option></select>
    </div>
    <div v-if="error || loading" class="panel notice">{{error || '正在加载知识图谱…'}}<button v-if="error" @click="load">重新加载</button></div>
    <div v-else-if="root && selected" class="workspace panel">
      <div class="viz">
        <Graph v-bind="graph" :center="root.entity.id" :active="selected.entity.id" :layout="layout" @select="select" @expand="expand" @edge="edge=$event"/>
        <div class="legend"><span v-for="code in legend" :key="code"><i :style="{background:colors[code]}"/>{{stats.types[code] || code}}</span></div>
      </div>
      <aside>
        <template v-if="edge">
          <h3><Share2/> 关系详情</h3>
          <h2>{{edge.name}}</h2>
          <p>{{names.get(edge.source)}} → {{names.get(edge.target)}}</p>
          <button class="primary" @click="select(edge.target)">查看目标实体</button>
          <button @click="edge=undefined">返回节点</button>
        </template>
        <template v-else>
          <h3><Activity/> 实体详情</h3>
          <div class="node-title"><h2>{{selected.entity.name}}</h2><span class="badge" :style="{color:colors[selected.entity.type]}">{{selected.entity.label}}</span></div>
          <p class="clamp">{{intro(selected) || '与该实体关联的知识可通过图谱中的连线继续探索。'}}</p>
          <div class="between metric">直接关联 <b>{{selected.entity.degree}} 条</b></div>
          <RouterLink class="primary" :to="'/entity/'+selected.entity.id">查看完整详情 <ChevronRight :size="17"/></RouterLink>
          <RouterLink class="secondary" :to="'/relations?a='+selected.entity.id"><Share2 :size="16"/>关联查询</RouterLink>
        </template>
      </aside>
    </div>
    <div class="footnote between" v-if="root"><span><MousePointer2 :size="14"/> 单击查看详情，双击展开或收起，滚轮缩放</span>
      <span>{{graph.nodes.length}} 个节点 · {{graph.edges.length}} 条关系</span>
    </div>
    <div class="totals" v-if="home && stats.nodes"><span>实体 <b>{{stats.nodes.toLocaleString()}}</b></span>
      <span>关系 <b>{{stats.edges.toLocaleString()}}</b></span><span>类型 <b>{{Object.keys(stats.types).length}}</b></span>
    </div>
  </main>
</template>
