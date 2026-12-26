<script setup lang="ts">
import { ref } from 'vue'
import { ArrowUp, ArrowUpRight, Activity, ClipboardList, HeartPulse, Orbit, RefreshCw, Sparkles, X } from 'lucide-vue-next'

const topics = [
  { title: '症状了解', icon: Activity, questions: ['咳嗽时，哪些情况需要就医？', '头晕和眩晕有什么区别？', '为什么换季时容易打喷嚏？'] },
  { title: '检查解读', icon: ClipboardList, questions: ['血常规报告主要看哪些指标？', '做腹部彩超前为什么要空腹？', '糖化血红蛋白反映什么？'] },
  { title: '健康管理', icon: HeartPulse, questions: ['在家测血压要注意什么？', '怎样记录自己的睡眠情况？', '久坐后可以做哪些放松活动？'] }
]

const batch = ref(0)
const draft = ref('')
const input = ref<HTMLTextAreaElement>()
const preview = ref(false)

function fillQuestion(question: string) {
  draft.value = question
  preview.value = false
  input.value?.focus()
}

// 静态预览仅在当前页面提示，保留输入内容，不发送或持久化问题。
function showPreview() {
  if (draft.value.trim()) preview.value = true
}

function handleEnter(event: KeyboardEvent) {
  if (event.isComposing || event.shiftKey) return
  event.preventDefault()
  showPreview()
}
</script>

<template>
  <main class="chat">
    <svg class="waves" viewBox="0 0 1440 440" preserveAspectRatio="none" aria-hidden="true">
      <path v-for="i in 22" :key="i" :d="`M-10 ${80+i*8} C240 ${430-i*14} 300 100 720 250 S1190 ${-180+i*20} 1450 ${210-i*6}`"/>
    </svg>
    <div class="conversation">
      <div class="emblem" aria-hidden="true"><Orbit :size="44"/><Sparkles :size="20"/></div>
      <h1>你好，我是<span>医知 AI</span></h1>
      <p class="intro">今天想了解什么健康问题？</p>
      <form @submit.prevent="showPreview">
        <textarea ref="input" v-model="draft" rows="3" aria-label="健康问题" placeholder="描述你的症状，或输入想了解的医学知识…"
          @input="preview = false" @keydown.enter="handleEnter"></textarea>
        <div class="actions">
          <span><Sparkles :size="16"/>AI 健康问答</span>
          <button v-if="draft" type="button" aria-label="清空输入" @click="fillQuestion('')"><X :size="18"/></button>
          <button class="send" type="submit" aria-label="发送问题" :disabled="!draft.trim()"><ArrowUp :size="23"/></button>
        </div>
      </form>
      <p class="status" role="status">{{ preview ? '暂未接入 AI 模型，问题未发送，仍可继续编辑。' : '当前为界面预览，暂不提供 AI 回复。' }}</p>
      <div class="between">
        <h2>你可以这样问</h2>
        <button @click="batch = (batch + 1) % topics[0].questions.length"><RefreshCw :size="15"/>换一批</button>
      </div>
      <div class="examples">
        <button v-for="topic in topics" :key="topic.title" @click="fillQuestion(topic.questions[batch])">
          <span><component :is="topic.icon" :size="18"/>{{ topic.title }}</span>
          {{ topic.questions[batch] }}<ArrowUpRight class="arrow" :size="17"/>
        </button>
      </div>
    </div>
  </main>
</template>

<style scoped>
.chat {
  position: relative;
  min-height: calc(100dvh - 75px);
  padding: clamp(48px, 10vh, 124px) 0 52px;
  background: radial-gradient(ellipse at 50% 0, #e3efff, transparent 60%), linear-gradient(#f0f8ff, #f7faff 75%);
}
.waves {
  position: absolute;
  inset: 0 0 auto;
  width: 100%;
  height: 450px;
  fill: none;
  stroke: #82baff;
  opacity: .32;
  mask-image: linear-gradient(90deg, black, transparent 33% 67%, black);
  pointer-events: none;
}
.conversation { position: relative; width: min(820px, 91%); margin: auto; text-align: center }
.emblem {
  display: grid;
  place-items: center;
  position: relative;
  width: 72px;
  height: 72px;
  margin: 0 auto 20px;
  color: white;
  background: linear-gradient(140deg, #60ceff, #2974f7 58%, #5158e9);
  border-radius: 24px;
  box-shadow: inset 0 2px 5px #ffffff70, 0 9px 24px #2875ed33;
}
.emblem svg:last-child { position: absolute; top: -6px; right: -15px; color: #468afa; fill: #acd6ff }
h1 { font-size: clamp(29px, 4vw, 40px); margin: 0; color: #123458 }
h1 span { margin-left: 8px; color: var(--blue) }
.intro { margin: 10px 0 32px; font-size: 17px; color: #546e8b }
form { padding: 21px 20px 16px; background: white; border: 1px solid #b7d6ff; border-radius: 22px; box-shadow: 0 10px 35px #3870bf14 }
form:focus-within { border-color: #5599ff; box-shadow: 0 8px 32px #3870bf25 }
textarea { display: block; width: 100%; resize: none; font: inherit; line-height: 1.65; color: inherit; border: 0; outline: none }
textarea::placeholder { color: #8395ad }
.actions, .actions span, .examples span { display: flex; align-items: center; gap: 7px }
.actions { margin-top: 14px; gap: 15px }
.actions span { margin-right: auto; color: var(--blue); background: #eff6ff; border-radius: 18px; padding: 7px 13px; font-size: 13px }
.send { background: var(--blue); color: white; width: 40px; height: 40px; border-radius: 50% }
.send:enabled:hover { background: #1254bf }
.status { color: #687e98; font-size: 13px; margin: 14px 0 36px }
.between h2 { font-size: 16px }
.between button { color: #607693; font-size: 14px }
.examples { display: grid; grid-template-columns: repeat(3, 1fr); gap: 14px; margin-top: 14px }
.examples button {
  display: block;
  position: relative;
  background: white;
  border: 1px solid var(--line);
  border-radius: 15px;
  padding: 18px;
  text-align: left;
  font-size: 14px;
  line-height: 1.6;
}
.examples button:hover { border-color: #96c3ff; background: #fbfdff }
.examples span { font-weight: 600; color: var(--blue); margin-bottom: 9px }
.examples button:nth-child(2) span { color: #7453ce }
.examples button:nth-child(3) span { color: #078477 }
.arrow { position: absolute; right: 15px; top: 20px; color: #90a5be }
@media (max-width: 720px) {
  .chat { padding: 34px 0; min-height: calc(100dvh - 102px) }
  .examples { grid-template-columns: 1fr; gap: 9px }
  .examples button { padding: 12px 15px }
  .examples span { margin-bottom: 3px }
  .status { margin-bottom: 22px }
  .intro { margin-bottom: 22px }
}
</style>
