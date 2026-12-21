<script setup lang="ts">
import { ref, shallowRef } from 'vue'
import { useRoute,useRouter } from 'vue-router'
import { ChevronRight,Network } from 'lucide-vue-next'
import Lookup from './Lookup.vue'
import { search,stats,colors,message,type Results } from './api'

const route=useRoute(),router=useRouter()
const q=String(route.query.q||''),type=String(route.query.type||'')
const page=Math.max(1,Number(route.query.page)||1)
const exact=route.query.exact==='1'
const data=shallowRef<Results>()
const error=ref('')
function load(){
  error.value=''
  search(q,type,page,exact).then(value=>data.value=value).catch(e=>error.value=message(e))
}
load()
function go(term=q,category=type,num=1,precise=exact){
  router.push({path:'/search',query:{q:term,type:category,page:num,exact:precise?'1':'0'}})
}
</script>
<template>
  <main class="wrap page">
    <div class="page-heading"><h1>知识检索</h1>
      <Lookup :initial="q" :category="type" @submit="go" @pick="router.push('/entity/'+$event.id)"/>
    </div>
    <div class="filters">
      <button :class="{on:!type}" @click="go(q,'')">全部</button>
      <button v-for="(label,key) in stats.types" :key="key" :class="{on:key===type}" @click="go(q,key)">{{label}}</button>
    </div>
    <div class="between bar"><span>{{q?'“'+q+'” 的搜索结果':'浏览医学实体'}} · {{data?.total ?? '…'}} 个实体</span>
      <label><input type="checkbox" :checked="exact" @change="go(q,type,1,!exact)">精确匹配</label>
    </div>
    <div v-if="error || !data || !data.total" class="panel notice">{{error || (data?'没有匹配的实体，请更换关键词':'正在检索…')}}
      <button v-if="error" @click="load">重试</button>
    </div>
    <div v-else class="cards">
      <article v-for="n in data.rows" :key="n.id" class="panel card">
        <span class="badge" :style="{color:colors[n.type]}">{{n.label}}</span>
        <RouterLink :to="'/entity/'+n.id" class="name">{{n.name}}<ChevronRight :size="18"/></RouterLink>
        <div class="between"><small>{{n.degree}} 条直接关联</small><RouterLink class="text-link" :to="'/graph?id='+n.id"><Network :size="16"/>查看图谱</RouterLink></div>
      </article>
    </div>
    <div v-if="data && data.total>12" class="pager">
      <button :disabled="page<=1" @click="go(q,type,page-1)">上一页</button>
      {{page}} / {{Math.ceil(data.total/12)}}
      <button :disabled="page*12>=data.total" @click="go(q,type,page+1)">下一页</button>
    </div>
  </main>
</template>
