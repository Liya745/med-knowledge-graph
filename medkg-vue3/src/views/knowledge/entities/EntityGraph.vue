<template>
  <div ref="canvas" class="graph"></div>
</template>
<script setup lang="ts">
import * as echarts from 'echarts'
import type { Row } from '@/api/knowledge'
const props = defineProps<{entity: Row}>()
const emit = defineEmits(['visit','proof'])
const canvas = ref<HTMLElement>()
let chart: echarts.ECharts | undefined
let observer: ResizeObserver | undefined

function render() {
  if (!canvas.value || !canvas.value.clientWidth) return
  chart ||= echarts.init(canvas.value)
  const current = props.entity
  const nodes = new Map<string,Row>()
  function node(id: number, name: string, color: string) {
    const center = id === current.entity_id
    nodes.set(String(id), { id:String(id),name,symbolSize:center ? 46 : 18,itemStyle:{color:color || '#3575DA'},
      label:{show:center || current.edges.length <= 24, position:'bottom'} })
  }
  node(current.entity_id,current.entity_name,current.color)
  const links = current.edges.map((edge: Row) => {
    node(edge.source_entity_id,edge.head_name,edge.head_color)
    node(edge.target_entity_id,edge.tail_name,edge.tail_color)
    return {source:String(edge.source_entity_id), target:String(edge.target_entity_id), value:edge.relation_name, id:String(edge.relation_id)}
  })
  chart.setOption({tooltip:{renderMode:'richText'},series:[{
    type:'graph',layout:'force',roam:true,draggable:true,data:Array.from(nodes.values()),links,
    force:{repulsion:330,edgeLength:[100,180]},edgeSymbol:['none','arrow'],edgeSymbolSize:7,
    lineStyle:{color:'#8397b3',curveness:0.1}, emphasis:{focus:'adjacency',label:{show:true}},
    edgeLabel:{show:links.length <= 18,formatter:'{c}'}
  }]},true)
  chart.off('click')
  chart.on('click',(event: any) => emit(event.dataType === 'edge' ? 'proof' : 'visit',Number(event.data.id)))
}

onMounted(() => {
  observer = new ResizeObserver(() => {
    if (!chart) render()
    else chart.resize()
  })
  observer.observe(canvas.value!)
})
watch(() => props.entity,render)
onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
})
</script>
<style scoped>
.graph { height: min(55vh, 550px); width: 100%; }
</style>
