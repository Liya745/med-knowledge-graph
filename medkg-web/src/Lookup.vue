<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { Search, X } from 'lucide-vue-next'
import { stats, search, message, type NodeInfo } from './api'

const props = defineProps<{initial?:string, category?:string, picker?:boolean, placeholder?:string}>()
const emit = defineEmits<{pick:[node:NodeInfo], submit:[q:string,type:string], clear:[]}>()
const term = ref(props.initial || '')
const type = ref(props.category || '')
const options = ref<NodeInfo[]>([])
const opened = ref(false)
const index = ref(-1)
const notice = ref('')
let version=0
let timer:number
function suggest() {
  const v=++version
  clearTimeout(timer)
  index.value=-1
  options.value=[]
  notice.value=''
  if(!term.value.trim()) return
  timer=window.setTimeout(async()=>{
    try {
      const data=await search(term.value.trim(),type.value)
      if(v!==version) return
      options.value=data.rows.slice(0,7)
      if(!options.value.length) notice.value='没有匹配的实体'
    } catch(e) {
      if(v===version) notice.value=message(e)
    }
  },240)
}
watch(type,suggest)
watch(()=>props.initial,value=>{
  if(value !== undefined) term.value=value
})
onBeforeUnmount(()=>clearTimeout(timer))
function pick(node:NodeInfo) {
  version++
  term.value=node.name
  opened.value=false
  options.value=[]
  emit('pick',node)
}
function submit() {
  const node=options.value[index.value]
  if(node) return pick(node)
  if(props.picker) {
    if(options.value[0]) pick(options.value[0])
    return
  }
  opened.value=false
  emit('submit',term.value.trim(),type.value)
}
function change() {
  emit('clear')
  opened.value=true
  suggest()
}
</script>

<template>
  <form class="lookup" :class="{picker}" @submit.prevent="submit" @focusout="!($event.currentTarget as HTMLElement).contains($event.relatedTarget as Node) && (opened=false)">
    <select v-if="!picker" v-model="type" aria-label="实体类型">
      <option value="">全部类型</option>
      <option v-for="(label,code) in stats.types" :key="code" :value="code">{{label}}</option>
    </select>
    <input v-model="term" :placeholder="placeholder || '搜索疾病、症状、药品、检查项目…'" autocomplete="off" aria-label="搜索医学实体"
      @focus="opened=true" @input="change" @keydown.esc="opened=false"
      @keydown.down.prevent="index=Math.min(index+1,options.length-1)" @keydown.up.prevent="index=Math.max(index-1,-1)">
    <button v-if="term" type="button" class="clear" aria-label="清空" @click="term='';change()"><X :size="16"/></button>
    <button v-if="!picker" class="primary"><Search :size="20"/>搜索</button>
    <div v-if="opened && (options.length || notice)" class="suggest">
      <span v-if="notice">{{notice}}</span>
      <button v-for="(n,i) in options" :key="n.id" type="button" :class="{focus:i===index}" @mousedown.prevent @click="pick(n)">
        {{n.name}}<small>{{n.label}}</small>
      </button>
    </div>
  </form>
</template>
