<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
const el=ref<HTMLCanvasElement>()
let observer:ResizeObserver
onMounted(()=>{
  const canvas=el.value!
  const ctx=canvas.getContext('2d')!
  function paint() {
    const w=canvas.clientWidth,h=canvas.clientHeight,dpr=devicePixelRatio
    canvas.width=w*dpr
    canvas.height=h*dpr
    ctx.scale(dpr,dpr)
    for(const side of [0,1]) {
      let seed=side?234:887
      const random=()=> (seed=seed*16807%2147483647)/2147483647
      const width=Math.min(430,w*.32)
      const points=Array.from({length:53},()=>[random()*width,random()*h])
      ctx.save()
      if(side) {ctx.translate(w,0);ctx.scale(-1,1)}
      points.forEach(([x,y],i)=>{
        ctx.globalAlpha=.45*(1-x/width)
        for(const [a,b] of points.slice(i+1)){
          if(Math.hypot(a-x,b-y)>92) continue
          ctx.strokeStyle='#8fbdf3'
          ctx.lineWidth=.9
          ctx.beginPath();ctx.moveTo(x,y);ctx.lineTo(a,b);ctx.stroke()
        }
        const r=random()**4*8+1.7
        ctx.fillStyle=i%4?'#4c9cf2':'#22bda7'
        ctx.beginPath();ctx.arc(x,y,r,0,Math.PI*2);ctx.fill()
      })
      ctx.restore()
    }
  }
  observer=new ResizeObserver(paint)
  observer.observe(canvas)
})
onUnmounted(()=>observer?.disconnect())
</script>
<template><canvas ref="el" class="molecules" aria-hidden="true"></canvas></template>
