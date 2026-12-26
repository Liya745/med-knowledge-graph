<script setup lang="ts">
import { ref } from 'vue'
import { CircleHelp, Orbit, X, Search, Network, Share2, House } from 'lucide-vue-next'
import { get, stats } from './api'
import Account from './Account.vue'

const sessionRevision = ref(0)
const help = ref<HTMLDialogElement>()
const links = [['/', '首页', House],['/search','知识检索',Search],['/graph','图谱探索',Network],['/relations','关联查询',Share2]] as const
get('/stats').then(data=>Object.assign(stats,data)).catch(()=>{})
</script>

<template>
  <header>
    <div class="wrap header-inner">
      <RouterLink to="/" class="brand"><Orbit :size="36" :stroke-width="2.3" />医知科普</RouterLink>
      <nav>
        <RouterLink v-for="[path,label,icon] in links" :key="path" :to="path"><component :is="icon" :size="17"/>{{ label }}</RouterLink>
      </nav>
      <div class="account-tools">
        <button class="help" aria-label="使用指南" @click="help?.showModal()"><CircleHelp :size="18"/><span>使用指南</span></button>
        <Account @clear-private-data="sessionRevision++"/>
      </div>
    </div>
  </header>
  <RouterView v-slot="{Component,route}"><component :is="Component" :key="sessionRevision + route.fullPath" /></RouterView>
  <dialog ref="help" class="guide">
    <div class="between"><h2>使用指南</h2><button aria-label="关闭" @click="help?.close()"><X/></button></div>
    <p><b>知识检索</b>　输入名称或别名，选择分类缩小范围。点击搜索结果查看实体属性和相关知识。</p>
    <p><b>图谱探索</b>　点击节点查看详情，双击展开或收起邻居。拖动节点调整位置，滚轮缩放画布，点击连线查看关系方向。</p>
    <p><b>关联查询</b>　从下拉列表选定两个实体，可以查看共同邻居，或在指定层数内寻找连接它们的最短路径。</p>
  </dialog>
</template>

<style scoped>
.account-tools { display: flex; gap: 10px; align-items: center }
@media(max-width: 900px) {
  .help { padding: 8px }
  .help span { display: none }
}
</style>
