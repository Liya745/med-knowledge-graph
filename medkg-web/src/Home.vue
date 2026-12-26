<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { get, portalUserId, streamQuestion } from './api'
import ChatHistory from './ChatHistory.vue'
import MarkdownAnswer from './MarkdownAnswer.vue'
import { ArrowUp, ArrowUpRight, Activity, ClipboardList, HeartPulse, Orbit, History, SquarePen, RefreshCw, Sparkles, X } from 'lucide-vue-next'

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

const sidebar = ref<InstanceType<typeof ChatHistory>>()
const revision = ref(0)
const historyError = ref('')
const loading = ref(false)
const conversationId = ref<string>()
let generation: AbortController | undefined

// 切换账号时立即丢弃旧上下文，访客消息不会被写入登录账号。
watch(portalUserId, () => {
  generation?.abort()
  generation = undefined
  pending.value = false
  historyError.value = ''
  loading.value = false
  turns.value = []
  conversationId.value = undefined
})
onUnmounted(() => generation?.abort())

async function openHistory(id: string) {
  const owner = portalUserId.value
  if (!owner || loading.value || pending.value) return
  loading.value = true
  historyError.value = ''
  try {
    const data = await get<Turn[]>('/me/chat/' + id, { owner: String(owner) })
    if (owner !== portalUserId.value) return
    conversationId.value = id
    turns.value = data.map(turn => ({ ...turn, error: '' }))
    sidebar.value?.close()
    draft.value = ''
    await nextTick()
    if (thread.value) thread.value.scrollTop = thread.value.scrollHeight
  } catch (e) {
    if (owner === portalUserId.value) historyError.value = e instanceof Error ? e.message : '会话加载失败'
  } finally {
    if (owner === portalUserId.value) loading.value = false
  }
}

function fillQuestion(question: string) {
  draft.value = question
  input.value?.focus()
}

async function newChat() {
  if (pending.value || loading.value) return
  historyError.value = ''
  turns.value = []
  conversationId.value = undefined
  await nextTick()
  fillQuestion('')
}

// 发送时先展示问题，收到正文后逐块追加。
function sendQuestion() {
  const question = draft.value.trim()
  if (!question || pending.value || loading.value) return
  draft.value = ''
  turns.value.push({ question, answer: '', error: '' })
  requestAnswer(turns.value[turns.value.length - 1])
}

async function requestAnswer(turn: Turn) {
  if (pending.value || loading.value) return
  pending.value = true
  turn.error = ''
  turn.answer = ''
  const controller = new AbortController()
  generation = controller
  const owner = portalUserId.value
  const complete = turns.value.slice(0, -1).filter(item => !item.error && item.answer)
  const context = owner ? undefined : complete.slice(-12).map(({ question, answer }) => ({ question, answer }))
  await nextTick()
  if (thread.value) thread.value.scrollTop = thread.value.scrollHeight
  input.value?.focus({ preventScroll: true })
  try {
    const body = { question: turn.question, owner, conversationId: conversationId.value, count: complete.length, context }
    const id = await streamQuestion(body, controller.signal, text => {
      if (controller.signal.aborted) return
      const area = thread.value
      const follow = area && area.scrollHeight - area.scrollTop - area.clientHeight < 64
      turn.answer += text
      if (follow) nextTick(() => { area.scrollTop = area.scrollHeight })
    })
    if (!controller.signal.aborted && id) {
      conversationId.value = id
      revision.value++
    }
  } catch (e) {
    turn.error = e instanceof Error ? e.message : '提问失败，请稍后再试'
  } finally {
    if (generation === controller) pending.value = false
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
    <ChatHistory v-if="portalUserId" :key="portalUserId" ref="sidebar" :owner="portalUserId" :current="conversationId"
      :busy="pending || loading" :revision="revision" :error="historyError" @select="openHistory" @create="newChat"/>
    <div class="chat-body">
      <svg v-if="!active" class="waves" viewBox="0 0 1440 440" preserveAspectRatio="none" aria-hidden="true">
        <path v-for="i in 22" :key="i" :d="`M-10 ${80+i*8} C240 ${430-i*14} 300 100 720 250 S1190 ${-180+i*20} 1450 ${210-i*6}`"/>
      </svg>
      <div class="conversation">
        <template v-if="active">
          <div class="chat-bar between">
            <h1><Orbit :size="23"/>医知 AI</h1>
            <div class="session-actions">
              <button v-if="portalUserId" class="drawer-open" :disabled="pending" @click="sidebar?.open()"><History :size="16"/>历史对话</button>
              <button :class="{ 'drawer-open': portalUserId }" :disabled="pending || loading" @click="newChat"><SquarePen :size="16"/>新对话</button>
            </div>
          </div>
          <div ref="thread" class="thread" role="log" aria-label="本次对话" tabindex="0">
            <article v-for="(turn, index) in turns" :key="index">
              <p class="question">{{ turn.question }}</p>
              <div class="assistant">
                <span class="avatar" aria-hidden="true"><Orbit :size="21"/></span>
                <div>
                  <strong>医知 AI</strong>
                  <MarkdownAnswer v-if="turn.answer" :text="turn.answer"/>
                  <template v-if="turn.error">
                    <p class="failure">{{ turn.error }}</p>
                    <button v-if="index === turns.length - 1" class="retry" @click="requestAnswer(turn)"><RefreshCw :size="15"/>重新发送</button>
                  </template>
                  <p v-else-if="!turn.answer" class="waiting" role="status">正在生成回答…</p>
                </div>
              </div>
            </article>
          </div>
        </template>
        <template v-else>
          <div class="emblem" aria-hidden="true"><Orbit :size="44"/><Sparkles :size="20"/></div>
          <h1>你好，我是<span>医知 AI</span></h1>
        </template>
        <form @submit.prevent="sendQuestion">
          <textarea ref="input" v-model="draft" :rows="active ? 1 : 3" maxlength="1000" aria-label="健康问题"
            :placeholder="active ? '输入新的健康问题…' : '输入想要了解的医学知识'" @keydown.enter="handleEnter"></textarea>
          <div class="actions">
            <span><Sparkles :size="16"/>AI 健康问答</span>
            <button v-if="portalUserId && !active" type="button" class="history-link drawer-open" @click="sidebar?.open()"><History :size="16"/>历史对话</button>
            <button v-if="draft" type="button" aria-label="清空输入" @click="fillQuestion('')"><X :size="18"/></button>
            <button class="send" type="submit" aria-label="发送问题" :disabled="pending || loading || !draft.trim()"><ArrowUp :size="23"/></button>
          </div>
        </form>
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
    </div>
  </main>
</template>

<style scoped>
.chat { display: flex; align-items: flex-start }
.chat-body {
  flex: 1; min-width: 0; position: relative;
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
.chat:not(.active) form { margin: clamp(22px, 4vw, 32px) 0 }
form { padding: 21px 20px 16px; background: white; border: 1px solid #b7d6ff; border-radius: 22px; box-shadow: 0 10px 35px #3870bf14 }
form:focus-within { border-color: #5599ff; box-shadow: 0 8px 32px #3870bf25 }
textarea { display: block; width: 100%; resize: none; font: inherit; line-height: 1.65; color: inherit; border: 0; outline: none }
textarea::placeholder { color: #8395ad }
.actions, .actions span, .examples span { display: flex; align-items: center; gap: 7px }
.actions { margin-top: 14px; gap: 15px }
.actions span { margin-right: auto; color: var(--blue); background: #eff6ff; border-radius: 18px; padding: 7px 13px; font-size: 13px }
.send { background: var(--blue); color: white; width: 40px; height: 40px; border-radius: 50% }
.send:enabled:hover { background: #1254bf }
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
  .chat-body { padding: 34px 0; min-height: calc(100dvh - 102px) }
  .examples { grid-template-columns: 1fr; gap: 9px }
  .examples button { padding: 12px 15px }
  .examples span { margin-bottom: 3px }
}
/* 导航栏按实际高度占位，只有对话记录独立滚动。 */
:global(#app:has(> .chat.active)) { height: 100dvh; display: grid; grid-template-rows: auto minmax(0, 1fr) }
.chat.active { min-height: 0 }
.chat.active .chat-body { height: 100%; padding: 0; min-height: 0; background: linear-gradient(#f6faff, #fff 26%) }
.active .conversation { display: grid; grid-template-rows: auto minmax(0, 1fr) auto; height: 100%; width: min(800px, 92%) }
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
.active form { padding: 14px 16px 10px; margin: 8px 0 max(12px, env(safe-area-inset-bottom)) }
.active textarea { field-sizing: content; min-height: 32px; max-height: min(16dvh, 140px) }
.active .actions { margin-top: 4px }
@media (max-height: 560px) {
  .chat-bar { padding: 4px 0 }
  .active .actions span { display: none }
  .active form { display: flex; align-items: center; padding: 6px 10px }
}
.session-actions { display: flex; gap: 8px }
.history-link { color: var(--blue); font-size: 14px }
.drawer-open { display: none }
@media(max-width: 900px) {
  .drawer-open { display: inline-flex }
}
@media(max-width: 460px) {
  .session-actions { gap: 4px }
  .chat-bar button { padding: 7px; font-size: 13px }
  .chat-bar h1 { font-size: 15px; gap: 4px }
  .actions { gap: 7px }
  .actions span { padding: 6px; font-size: 12px }
}
</style>
