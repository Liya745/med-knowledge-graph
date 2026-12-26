<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { History, MessageSquare, PanelLeftClose, PanelLeftOpen, RefreshCw, SquarePen, X } from 'lucide-vue-next'
import { get, type Conversation } from './api'

const props = defineProps<{ owner: number; current?: string; busy: boolean; revision: number; error: string }>()
const emit = defineEmits<{ select: [id: string]; create: [] }>()
const media = window.matchMedia('(max-width: 900px)')
const mobile = ref(media.matches)
const collapsed = ref(false)
const compact = computed(() => !mobile.value && collapsed.value)
const panel = ref<HTMLElement>()
const sessions = ref<Conversation[]>([])
const loading = ref(false)
const failure = ref('')
let query = 0

function resize() {
  close()
  mobile.value = media.matches
}
media.addEventListener('change', resize)
onUnmounted(() => media.removeEventListener('change', resize))

function open() {
  if (panel.value instanceof HTMLDialogElement) panel.value.showModal()
}

function close() {
  if (panel.value instanceof HTMLDialogElement) panel.value.close()
}

function create() {
  close()
  emit('create')
}

async function refresh() {
  const current = ++query
  loading.value = true
  failure.value = ''
  try {
    const data = await get<Conversation[]>('/me/chat', { owner: String(props.owner) })
    if (current === query) sessions.value = data
  } catch (e) {
    if (current === query) failure.value = e instanceof Error ? e.message : '加载失败'
  } finally {
    if (current === query) loading.value = false
  }
}

watch(() => props.revision, refresh, { immediate: true })
defineExpose({ open, close })
</script>

<template>
  <component :is="mobile ? 'dialog' : 'section'" ref="panel" class="history-panel" :class="{ compact }" aria-label="历史对话">
    <div class="rail-heading">
      <h2 v-if="!compact"><History :size="18"/>历史对话</h2>
      <button v-if="mobile" aria-label="关闭历史对话" @click="close"><X :size="19"/></button>
      <button v-else :aria-label="compact ? '展开历史对话' : '收起历史对话'" @click="collapsed = !collapsed">
        <component :is="compact ? PanelLeftOpen : PanelLeftClose" :size="19"/>
      </button>
    </div>
    <button class="create" aria-label="新对话" :disabled="busy" @click="create">
      <SquarePen :size="17"/><span v-if="!compact">新对话</span>
    </button>
    <template v-if="!compact">
      <div class="recent">最近会话<button aria-label="刷新历史" :disabled="loading" @click="refresh"><RefreshCw :size="14"/></button></div>
      <p v-if="failure || error" role="alert">{{ failure || error }}</p>
      <p v-else-if="!sessions.length">{{ loading ? '正在加载…' : '暂无历史对话' }}</p>
      <div class="sessions">
        <button v-for="item in sessions" :key="item.id" class="session" :title="item.title" :aria-current="item.id === current"
          :disabled="busy" @click="emit('select', item.id)">
          <MessageSquare :size="16"/>
          <span>{{ item.title }}</span>
          <small>{{ item.updatedAt.slice(0, 16) }}</small>
        </button>
      </div>
    </template>
  </component>
</template>

<style scoped>
.history-panel {
  color: #274563; background: #f7faff; width: clamp(238px, 20vw, 292px); padding: 16px 12px;
  border: 0; border-right: 1px solid var(--line); flex-direction: column; gap: 14px;
}
section.history-panel { display: flex; position: sticky; top: 0; height: calc(100dvh - 75px); flex-shrink: 0 }
section.compact { width: 64px }
dialog.history-panel { margin: 0; width: min(320px, 86vw); height: 100dvh; max-height: none; padding-top: 24px }
dialog[open] { display: flex }
dialog::backdrop { background: #142d4b55 }
.rail-heading, .recent { display: flex; align-items: center; justify-content: space-between; padding: 0 6px 0 10px }
.rail-heading h2 { font-size: 16px }
.rail-heading button, .recent button { width: 30px; height: 30px; border-radius: 8px }
.compact .rail-heading { justify-content: center; padding: 0 }
.create { background: #e5efff; color: #1b61c8; border-radius: 10px; min-height: 40px; font-size: 14px; font-weight: 600 }
.create:hover { background: #d9e9ff }
.recent, p { color: #6b7e94; font-size: 13px }
p { text-align: center }
p[role=alert] { color: #ad4036 }
.sessions { overflow-y: auto; scrollbar-width: thin; min-height: 0 }
.session {
  display: grid; grid-template-columns: 17px minmax(0,1fr); width: 100%; text-align: left; font-size: 14px;
  gap: 6px 9px; margin-bottom: 4px; padding: 11px 10px; border-radius: 10px;
}
.session span { overflow: hidden; white-space: nowrap; text-overflow: ellipsis }
.session small { grid-column: 2; color: #6b7e94 }
.session:hover, .rail-heading button:hover, .recent button:hover { background: #eaf1fc }
.session[aria-current=true] { color: #195fc5; background: #e1edff; font-weight: 600 }
</style>
