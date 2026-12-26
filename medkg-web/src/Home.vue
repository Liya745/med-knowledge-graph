<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { askQuestion } from './api'
import { ArrowUp, ArrowUpRight, Activity, ClipboardList, HeartPulse, Orbit, SquarePen, RefreshCw, Sparkles, X } from 'lucide-vue-next'

const topics = [
  { title: '症状了解', icon: Activity, questions: ['咳嗽时，哪些情况需要就医？', '头晕和眩晕有什么区别？', '为什么换季时容易打喷嚏？'] },
  { title: '检查解读', icon: ClipboardList, questions: ['血常规报告主要看哪些指标？', '做腹部彩超前为什么要空腹？', '糖化血红蛋白反映什么？'] },
  { title: '健康管理', icon: HeartPulse, questions: ['在家测血压要注意什么？', '怎样记录自己的睡眠情况？', '久坐后可以做哪些放松活动？'] }
]

const batch = ref(0)
const draft = ref('')
const input = ref<HTMLTextAreaElement>()
const pending = ref(false)
interface Turn {
  question: string
  answer: string
  error: string
}

const turns = ref<Turn[]>([])
const active = computed(() => turns.value.length > 0)
const thread = ref<HTMLElement>()

function fillQuestion(question: string) {
  draft.value = question
  input.value?.focus()
}

async function newChat() {
  if (pending.value) return
  turns.value = []
  await nextTick()
  fillQuestion('')
}

// 只在当前页面保留消息。每次调用仍然只发送本轮问题。
function sendQuestion() {
  const question = draft.value.trim()
  if (!question || pending.value) return
  draft.value = ''
  turns.value.push({ question, answer: '', error: '' })
  requestAnswer(turns.value[turns.value.length - 1])
}

async function requestAnswer(turn: Turn) {
  if (pending.value) return
  pending.value = true
  turn.error = ''
  await nextTick()
  // 发送时定位到新问题。长回答到达后保留阅读起点，避免跳到文末。
  if (thread.value) thread.value.scrollTop = thread.value.scrollHeight
  input.value?.focus({ preventScroll: true })
  try {
    turn.answer = await askQuestion(turn.question)
  } catch (e) {
    turn.error = e instanceof Error ? e.message : '提问失败，请稍后再试'
    if (e instanceof DOMException) turn.error = '等待回答超时，请稍后再试'
  } finally {
    pending.value = false
  }
}

function handleEnter(event: KeyboardEvent) {
  if (event.isComposing || event.shiftKey) return
  event.preventDefault()
  sendQuestion()
}
</script>

<template>
  <main class="chat" :class="{ active }">
    <svg v-if="!active" class="waves" viewBox="0 0 1440 440" preserveAspectRatio="none" aria-hidden="true">
      <path v-for="i in 22" :key="i" :d="`M-10 ${80+i*8} C240 ${430-i*14} 300 100 720 250 S1190 ${-180+i*20} 1450 ${210-i*6}`"/>
    </svg>
    <div class="conversation">
      <template v-if="active">
        <div class="chat-bar between">
          <h1><Orbit :size="23"/>医知 AI</h1>
          <button :disabled="pending" @click="newChat"><SquarePen :size="16"/>新对话</button>
        </div>
        <div ref="thread" class="thread" role="log" aria-label="本次对话" tabindex="0">
          <article v-for="(turn, index) in turns" :key="index">
            <p class="question">{{ turn.question }}</p>
            <div class="assistant">
              <span class="avatar" aria-hidden="true"><Orbit :size="21"/></span>
              <div>
                <strong>医知 AI</strong>
                <p v-if="turn.answer">{{ turn.answer }}</p>
                <template v-else-if="turn.error">
                  <p class="failure">{{ turn.error }}</p>
                  <button v-if="index === turns.length - 1" class="retry" @click="requestAnswer(turn)"><RefreshCw :size="15"/>重新发送</button>
                </template>
                <p v-else class="waiting" role="status">正在生成回答…</p>
              </div>
            </div>
          </article>
        </div>
      </template>
      <template v-else>
        <div class="emblem" aria-hidden="true"><Orbit :size="44"/><Sparkles :size="20"/></div>
        <h1>你好，我是<span>医知 AI</span></h1>
        <p class="intro">今天想了解什么健康问题？</p>
      </template>
      <form @submit.prevent="sendQuestion">
        <textarea ref="input" v-model="draft" :rows="active ? 1 : 3" maxlength="1000" aria-label="健康问题"
          :placeholder="active ? '输入新的健康问题…' : '描述你的症状，或输入想了解的医学知识…'" @keydown.enter="handleEnter"></textarea>
        <div class="actions">
          <span><Sparkles :size="16"/>AI 健康问答</span>
          <button v-if="draft" type="button" aria-label="清空输入" @click="fillQuestion('')"><X :size="18"/></button>
          <button class="send" type="submit" aria-label="发送问题" :disabled="pending || !draft.trim()"><ArrowUp :size="23"/></button>
        </div>
      </form>
      <p class="status">每次仅发送当前问题给 DeepSeek，请勿填写个人身份信息。回答仅供科普，不能替代医生诊断。</p>
      <template v-if="!active">
        <div class="between">
          <h2>你可以这样问</h2>
          <button @click="batch = (batch + 1) % topics[0].questions.length"><RefreshCw :size="15"/>换一批</button>
        </div>
        <div class="examples">
          <button v-for="topic in topics" :key="topic.title" :disabled="pending" @click="fillQuestion(topic.questions[batch])">
            <span><component :is="topic.icon" :size="18"/>{{ topic.title }}</span>
            {{ topic.questions[batch] }}<ArrowUpRight class="arrow" :size="17"/>
          </button>
        </div>
      </template>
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
/* 导航栏按实际高度占位，只有对话记录独立滚动。 */
:global(#app:has(> .chat.active)) { height: 100dvh; display: grid; grid-template-rows: auto minmax(0, 1fr) }
.chat.active { padding: 0; min-height: 0; background: linear-gradient(#f6faff, #fff 26%) }
.active .conversation { display: grid; grid-template-rows: auto minmax(0, 1fr) auto auto; height: 100%; width: min(800px, 92%) }
.chat-bar { padding: 16px 0; border-bottom: 1px solid var(--line) }
.chat-bar h1 { display: flex; align-items: center; gap: 9px; font-size: 18px }
.chat-bar svg, .retry { color: var(--blue) }
.chat-bar button { background: white; border: 1px solid var(--line); padding: 7px 12px; border-radius: 18px }
.thread { overflow-y: auto; overscroll-behavior: contain; text-align: left; padding: 0 10px 12px 0; scrollbar-width: thin }
.thread article { padding: 24px 0 10px; overflow-wrap: anywhere }
.thread p { white-space: pre-wrap; margin: 0; line-height: 1.8 }
.thread .question { width: fit-content; max-width: 82%; margin: 0 0 26px auto; padding: 10px 17px; border-radius: 18px 18px 4px; background: #e9f2ff }
.assistant { display: grid; grid-template-columns: 34px minmax(0, 1fr); gap: 12px }
.avatar { display: grid; place-items: center; height: 34px; border-radius: 11px; background: linear-gradient(135deg,#46adff,#225de6); color: white }
.assistant strong { display: block; font-size: 15px; line-height: 34px; margin-bottom: 5px }
.failure { color: #ad4036 }
.retry { margin-top: 8px; font-size: 14px }
.waiting { color: var(--muted) }
.active form { padding: 14px 16px 10px; margin-top: 8px }
.active textarea { field-sizing: content; min-height: 32px; max-height: min(16dvh, 140px) }
.active .actions { margin-top: 4px }
.active .status { margin: 10px 0 max(12px, env(safe-area-inset-bottom)); font-size: 12px; line-height: 1.5 }
@media (max-height: 560px) {
  .chat-bar { padding: 4px 0 }
  .active .actions span { display: none }
  .active form { display: flex; align-items: center; padding: 6px 10px }
  .active .status { margin: 4px 0 }
}
</style>
