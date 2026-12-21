<script setup lang="ts">
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import { init, use, type ECharts } from 'echarts/core'
import { GraphChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { TooltipComponent } from 'echarts/components'
import { Plus, Minus, Scan, Download, Maximize, Minimize } from 'lucide-vue-next'
import { colors, type NodeInfo, type Edge } from './api'
use([GraphChart, CanvasRenderer, TooltipComponent])
const props=defineProps<{nodes:NodeInfo[],edges:Edge[],center:number,active?:number,layout?:string,path?:boolean}>()
const emit=defineEmits<{select:[id:number],expand:[id:number],edge:[edge:Edge]}>()
const surface=ref<HTMLDivElement>()
const area=ref<HTMLDivElement>()
const full=ref(false)
let chart:ECharts | undefined
let observer:ResizeObserver
let scale=1

function draw() {
  if(!surface.value || !chart) return
  const w=surface.value.clientWidth,h=surface.value.clientHeight
  const mobile=w<540
  const spread=props.nodes.length-1
  const margin=mobile?45:76
  const top=mobile?70:48
  const bottom=mobile?94:78
  const halfWidth=(w-2*margin)/2
  const halfHeight=(h-top-bottom)/2
  const data=props.nodes.map((n,i)=>{
    const center=n.id===props.center && !props.path
    const angle=2*Math.PI*(i-1)/Math.max(1,spread)-Math.PI/2
    const radius=spread>14 && i%2 ? .73 : 1
    const x=center?0:Math.cos(angle)*halfWidth*radius
    const y=center?0:Math.sin(angle)*halfHeight*radius
    const fraction=spread ? i/spread*2-1 : 0
    const color=colors[n.type] || '#5776a5'
    return {id:String(n.id),name:n.name,x:props.path?(mobile?0:fraction*halfWidth):x,y:props.path?(mobile?fraction*halfHeight:0):y,
      symbolSize:center?(mobile?62:82):props.path?38:mobile?26:spread>17?26:36,
      itemStyle:{color,borderColor:color+'33',borderWidth:center?9:n.id===props.active?8:4,shadowColor:color+'30',shadowBlur:10},
      label:{show:true,position:center?'inside':'bottom',color:center?'white':'#253d57',fontWeight:center?600:500,
        fontSize:center?15:12,distance:7,width:center?62:mobile?60:108,overflow:'truncate',lineHeight:16},
      emphasis:{scale:1.15,label:{show:true,overflow:'none'}}}
  })
  // 水平路径及单节点视图的坐标范围可能为零，用两个透明定位点固定等比例画布。
  const bounds=props.layout==='force'?[]:[-1,1].map(sign=>({
    id:'bound'+sign, x:sign*halfWidth,y:sign*halfHeight,symbol:'none',symbolSize:0,silent:true,
    label:{show:false},tooltip:{show:false},itemStyle:{opacity:0}
  }))
  const links=props.edges.map(e=>({source:String(e.source),target:String(e.target),id:String(e.id),value:e.name}))
  chart.setOption({
    animationDuration:350,tooltip:{renderMode:'richText',formatter:(p:any)=>p.dataType==='edge'?p.data.value:p.data.name},
    series:[{type:'graph',layout:props.layout==='force'?'force':'none',data:[...data,...bounds],links,roam:true,draggable:true,
      left:margin,right:margin,top,bottom,
      force:{repulsion:360,edgeLength:[90,160],gravity:.08},zoom:1,scaleLimit:{min:.35,max:4},
      edgeSymbol:['none','arrow'],edgeSymbolSize:6,lineStyle:{color:'#aac1dc',width:1.35,opacity:.95,curveness:.04},
      edgeLabel:{show:props.path || (!mobile && spread<=14),formatter:'{c}',color:'#687f99',fontSize:11,backgroundColor:'#f9fcff',padding:3},
      emphasis:{focus:'adjacency',edgeLabel:{show:true,formatter:'{c}'},lineStyle:{width:2.5,color:'#397eea'}}}]
  },true)
  scale=1
}
function zoom(multiplier:number) {
  scale=Math.max(.35,Math.min(4,scale*multiplier))
  chart?.setOption({series:[{zoom:scale}]})
}
function download() {
  const link=document.createElement('a')
  link.download='医学知识图谱.png'
  link.href=chart!.getDataURL({pixelRatio:2,backgroundColor:'#fff'})
  link.click()
}
function fullscreen() {
  if(document.fullscreenElement) document.exitFullscreen()
  else area.value?.requestFullscreen()
}
function resized() {
  full.value=!!document.fullscreenElement
  chart?.resize()
  draw()
}
onMounted(()=>{
  chart=init(surface.value!)
  chart.on('click',(p:any)=>{
    if(p.dataType==='node') emit('select',Number(p.data.id))
    else {
      const edge=props.edges.find(e=>e.id===Number(p.data.id))
      if(edge) emit('edge',edge)
    }
  })
  chart.on('dblclick',(p:any)=>{if(!props.path && p.dataType==='node') emit('expand',Number(p.data.id))})
  observer=new ResizeObserver(resized)
  observer.observe(surface.value!)
  draw()
})
watch(()=>[props.nodes,props.edges,props.layout],draw)
onBeforeUnmount(()=>{observer.disconnect();chart?.dispose()})
</script>
<template>
  <div class="network" ref="area">
    <div class="canvas" ref="surface"></div>
    <div class="tools">
      <button title="放大" @click="zoom(1.2)"><Plus/></button>
      <button title="缩小" @click="zoom(1/1.2)"><Minus/></button>
      <button title="重置视图" @click="draw"><Scan/></button>
      <button title="下载图谱" @click="download"><Download/></button>
      <button title="切换全屏" @click="fullscreen"><Minimize v-if="full"/><Maximize v-else/></button>
    </div>
  </div>
</template>
