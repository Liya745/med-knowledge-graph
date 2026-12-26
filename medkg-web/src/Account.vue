<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { portalUserId } from './api'
import { CircleUserRound, Orbit, X } from 'lucide-vue-next'

interface Profile { userId: number; email: string; nickname: string }
const actions = { login: '登录', register: '注册并登录', reset: '重置密码', profile: '保存昵称', password: '修改密码' }
const titles = { login: '登录', register: '邮箱注册', reset: '找回密码', profile: '个人中心', password: '修改密码' }
type Mode = keyof typeof titles
const emit = defineEmits<{ clearPrivateData: [] }>()
const base = import.meta.env.VITE_API_BASE || '/portal'
const dialog = ref<HTMLDialogElement>()
const user = ref<Profile>()
watch(user, value => { portalUserId.value = value?.userId }, { flush: 'sync' })
const mode = ref<Mode>('login')
const email = ref('')
const password = ref('')
const current = ref('')
const code = ref('')
const nickname = ref('')
const busy = ref(false)
const message = ref('')
const error = ref('')
const seconds = ref(0)
const needsCode = computed(() => mode.value === 'register' || mode.value === 'reset')
let timer: number
let revision = 0

function switchMode(next: Mode) {
  mode.value = next
  nickname.value = user.value?.nickname || ''
  password.value = ''
  current.value = ''
  code.value = ''
  error.value = ''
  message.value = ''
}

function open() {
  switchMode(user.value ? 'profile' : 'login')
  dialog.value?.showModal()
}

function clearSession() {
  if (user.value) emit('clearPrivateData')
  user.value = undefined
  email.value = ''
  switchMode('login')
}

// 会话凭证由浏览器托管。只在写请求前读取 CSRF 令牌，不写入本地存储。
async function request(path: string, body?: object, method = body ? 'POST' : 'GET'): Promise<any> {
  const headers: Record<string, string> = {}
  if (body) {
    const csrf = await request('/auth/csrf')
    headers['X-XSRF-TOKEN'] = csrf.token
    headers['Content-Type'] = 'application/json'
  }
  const res = await fetch(base + path, { method, headers, body: JSON.stringify(body), signal: AbortSignal.timeout(15000) })
  if (!res.ok) throw Error(res.status === 403 ? '页面验证已失效，请刷新重试' : '账号服务暂时不可用')
  const json = await res.json()
  if (json.code === 401) clearSession()
  if (json.code !== 200) throw Error(json.msg || '请求失败')
  return json.data
}

async function restore() {
  if (busy.value || dialog.value?.open) return
  const check = ++revision
  try {
    const profile: Profile = await request('/me')
    if (check !== revision) return
    if (user.value && user.value.userId !== profile.userId) emit('clearPrivateData')
    user.value = profile
  } catch {
    // 未登录时仍可使用公开页面。
  }
}

async function run(action: () => Promise<void>) {
  if (busy.value) return
  revision++
  busy.value = true
  error.value = ''
  message.value = ''
  try {
    await action()
  } catch (e) {
    error.value = e instanceof Error ? e.message : '请求失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

function sendCode() {
  if (!email.value) {
    error.value = '请先输入邮箱'
    return
  }
  run(async () => {
    await request('/auth/email-code', { email: email.value, purpose: mode.value })
    seconds.value = 60
    timer = window.setInterval(() => {
      if (--seconds.value <= 0) window.clearInterval(timer)
    }, 1000)
  })
}

function submit() {
  run(async () => {
    if (needsCode.value || mode.value === 'password') {
      const length = Array.from(password.value).length
      if (!password.value.trim() || length < 8) throw Error('至少8字符')
      if (length > 128) throw Error('密码最多128字符')
    }
    const credentials = { email: email.value, password: password.value, code: code.value }
    if (mode.value === 'profile') {
      user.value = await request('/me', { nickname: nickname.value }, 'PATCH')
      message.value = '昵称已保存'
    } else if (mode.value === 'password' || mode.value === 'reset') {
      if (mode.value === 'password') {
        await request('/me/password', { currentPassword: current.value, password: password.value })
        clearSession()
      } else {
        await request('/auth/reset-password', credentials)
        switchMode('login')
      }
      message.value = '密码已更新，请重新登录'
    } else {
      user.value = await request('/auth/' + mode.value, credentials)
      dialog.value?.close()
    }
  })
}

function logout() {
  run(async () => {
    await request('/auth/logout', {})
    clearSession()
    dialog.value?.close()
  })
}

onMounted(() => {
  restore()
  window.addEventListener('portal-session-expired', clearSession)
  window.addEventListener('focus', restore)
})
onUnmounted(() => {
  window.removeEventListener('portal-session-expired', clearSession)
  window.clearInterval(timer)
  window.removeEventListener('focus', restore)
})
</script>

<template>
  <button class="entry" @click="open"><CircleUserRound :size="18"/><span>{{ user?.nickname || '登录 / 注册' }}</span></button>
  <dialog ref="dialog" aria-labelledby="account-title" @cancel="busy && $event.preventDefault()" @close="switchMode('login')">
    <div class="between">
      <h2 id="account-title"><Orbit/>{{ titles[mode] }}</h2>
      <button aria-label="关闭" :disabled="busy" @click="dialog?.close()"><X :size="20"/></button>
    </div>
    <form @submit.prevent="submit">
      <fieldset :disabled="busy">
        <template v-if="mode === 'profile'">
          <label>登录邮箱<input :value="user?.email" readonly></label>
          <label>昵称<input v-model.trim="nickname" required maxlength="40" autocomplete="nickname"></label>
        </template>
        <label v-else-if="mode === 'password'">当前密码<input v-model="current" type="password" required autocomplete="current-password"></label>
        <label v-else>邮箱<input v-model.trim="email" type="email" required autocomplete="username" maxlength="254" placeholder="请输入邮箱地址"></label>
        <label v-if="needsCode">邮箱验证码
          <span class="code">
            <input v-model="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" pattern="[0-9]{6}" required placeholder="6 位数字">
            <button type="button" :disabled="seconds > 0" @click="sendCode">{{ seconds ? seconds + ' 秒后重发' : '获取验证码' }}</button>
          </span>
        </label>
        <label v-if="mode !== 'profile'">{{ mode === 'password' || mode === 'reset' ? '新密码' : '密码' }}
          <input v-model="password" type="password" required :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
            :placeholder="mode === 'login' ? '请输入密码' : '至少8字符'">
        </label>
        <p v-if="error || message" role="status" :class="{ error }">{{ error || message }}</p>
        <button class="primary" type="submit">{{ busy ? '处理中…' : actions[mode] }}</button>
        <div v-if="mode === 'profile'" class="between">
          <button type="button" @click="switchMode('password')">修改密码</button>
          <button type="button" class="error" @click="logout">退出登录</button>
        </div>
        <div v-else-if="mode === 'login'" class="between">
          <button type="button" @click="switchMode('register')">邮箱注册</button>
          <button type="button" @click="switchMode('reset')">忘记密码？</button>
        </div>
        <button v-else type="button" @click="switchMode(mode === 'password' ? 'profile' : 'login')">
          {{ mode === 'password' ? '返回个人中心' : '返回登录' }}
        </button>
      </fieldset>
    </form>
  </dialog>
</template>

<style scoped>
.entry { border-radius: 22px; padding: 10px 15px; background: var(--blue); color: white; font-size: 14px }
.entry span { max-width: 110px; text-overflow: ellipsis; white-space: nowrap; overflow: hidden }
dialog { width: min(410px, 94%); color: inherit; border: none; border-radius: 20px; padding: 28px; box-shadow: 0 24px 90px #14325f36 }
dialog::backdrop { background: #12294765; backdrop-filter: blur(3px) }
fieldset, label { display: grid; gap: 8px; font-size: 14px }
fieldset { border: none; padding: 0; margin: 22px 0 0; min-width: 0; gap: 18px }
input { width: 100%; padding: 12px; font-size: 16px }
input:focus { outline: 2px solid #88bcff }
input:read-only { background: #f4f7fb }
.code { display: flex; gap: 10px }
.code button { white-space: nowrap; background: #eef5ff; color: var(--blue); border-radius: 9px; padding: 0 12px }
fieldset button:not(.primary, .error) { color: var(--blue) }
p { color: #386190; margin: 0; line-height: 1.6 }
.error { color: #ba3c38 }
@media(max-width: 900px) {
  .entry { padding: 9px 11px }
  .entry span { max-width: 78px }
}
</style>
