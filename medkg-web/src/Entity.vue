<script setup lang="ts">
import { ref,computed,shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import { Network,Share2,BookOpen,ArrowLeft } from 'lucide-vue-next'
import { detail,colors,message,type Detail } from './api'
const id=Number(useRoute().params.id)
const data=shallowRef<Detail>()
const error=ref('')
const kind=ref('')
const direction=ref('')
const term=ref('')
const count=ref(48)
const nodes=computed(()=>new Map(data.value?.nodes.map(n=>[n.id,n])))
const kinds=computed(()=>Array.from(new Set(data.value?.edges.map(e=>e.name))))
const matches=computed(()=>data.value?.edges.filter(e=>{
  const out=e.source===id
  const name=nodes.value.get(out?e.target:e.source)?.name || ''
  return (!direction.value || (direction.value==='out')===out) && (!kind.value || e.name===kind.value) && name.includes(term.value)
}) || [])
function load(){
  error.value=''
  detail(id).then(d=>data.value=d).catch(e=>error.value=message(e))
}
load()
</script>
<template>
  <main class="wrap page">
    <RouterLink to="/search" class="text-link"><ArrowLeft :size="16"/>知识检索</RouterLink>
    <div v-if="!data" class="notice">{{error || '正在加载实体…'}} <button v-if="error" @click="load">重试</button></div>
    <template v-else>
      <div class="page-heading">
        <div><div class="node-title"><h1>{{data.entity.name}}</h1><span class="badge" :style="{color:colors[data.entity.type]}">{{data.entity.label}}</span></div>
          <p v-if="data.aliases.length">别名 · {{data.aliases.join('、')}}</p>
        </div>
        <div class="buttons">
          <RouterLink class="secondary" :to="'/relations?a='+id"><Share2 :size="17"/>关联查询</RouterLink>
          <RouterLink class="primary" :to="'/graph?id='+id"><Network :size="17"/>探索图谱</RouterLink>
        </div>
      </div>
      <section v-if="data.attributes.length || data.summary" class="panel article">
        <h2><BookOpen/>实体信息</h2>
        <p v-if="data.summary">{{data.summary}}</p>
        <details v-for="(attr,i) in data.attributes" :key="i" :open="i===0">
          <summary>{{attr.name}}</summary><p>{{attr.content}}</p>
        </details>
      </section>
      <section class="panel article">
        <h2><Share2/>关联知识 · {{matches.length}}</h2>
        <div class="controls">
          <select v-model="kind" aria-label="关联类型"><option value="">所有关系</option><option v-for="k in kinds" :key="k">{{k}}</option></select>
          <select v-model="direction" aria-label="关联方向"><option value="">双向</option><option value="out">从该实体出发</option><option value="in">指向该实体</option></select>
          <input placeholder="筛选关联实体" v-model.trim="term">
        </div>
        <div class="related">
          <RouterLink v-for="e in matches.slice(0,count)" :key="e.id" :to="'/entity/'+(e.source===id?e.target:e.source)">
            <small>{{e.source===id?'→':'←'}} {{e.name}}</small> {{nodes.get(e.source===id?e.target:e.source)?.name}}
          </RouterLink>
        </div>
        <p v-if="!matches.length">暂无符合条件的关联实体</p>
        <button v-if="matches.length>count" class="secondary" @click="count+=48">加载更多</button>
      </section>
    </template>
  </main>
</template>
