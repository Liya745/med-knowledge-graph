import { reactive, ref } from 'vue'

export interface NodeInfo { id:number; name:string; type:string; label:string; degree:number }
export interface Edge { id:number; source:number; target:number; name:string }
export interface Network { nodes:NodeInfo[]; edges:Edge[] }
export interface Detail extends Network {
  entity:NodeInfo
  summary?:string
  aliases:string[]
  attributes:{name:string;content:string}[]
}
export interface Results { rows:NodeInfo[]; total:number }
export const stats = reactive<{nodes:number;edges:number;types:Record<string,string>}>({nodes:0, edges:0, types:{}})
export const colors:Record<string,string> = {
  DISEASE:'#3179e8', SYMPTOM:'#16b69f', DEPARTMENT:'#ed9850', EXAMINATION:'#8b71df',
  TREATMENT:'#4babc9', DRUG:'#ec718f', FOOD:'#8eb654', RECIPE:'#d3a044', MANUFACTURER:'#71849b'
}
export const popular = ['糖尿病','高血压','冠心病','感冒','哮喘','肺炎']
export const message = (e:unknown) => e instanceof Error ? e.message : '请求失败，请稍后重试'

export async function get<T>(path:string, params:Record<string,string> = {}):Promise<T> {
  const url = new URL((import.meta.env.VITE_API_BASE || '/portal') + path, location.origin)
  url.search = new URLSearchParams(params).toString()
  const res = await fetch(url, {signal:AbortSignal.timeout(60000)})
  if (!res.ok) throw Error('知识库暂时无法连接，请检查后端服务')
  const json = await res.json()
  if (json.code === 401 && path.startsWith('/me/chat')) window.dispatchEvent(new Event('portal-session-expired'))
  if (json.code !== 200) throw Error(json.msg || '查询失败')
  return json.data
}

// 用户 ID 只用于识别页面上的账号变更，后端仍独立校验会话。
export const portalUserId = ref<number>()
export interface ChatTurn { question: string; answer: string }
export interface Conversation { id: string; title: string; updatedAt: string }
interface ChatRequest {
  question: string
  owner?: number
  conversationId?: string
  count: number
  context?: ChatTurn[]
}

// 逐行解析流，网络分块可能截断中文字符，或在同一块内合并多条事件。
export async function streamQuestion(body: ChatRequest, signal: AbortSignal, append: (text: string) => void) {
  const csrf = await get<{token: string}>('/auth/csrf')
  const res = await fetch((import.meta.env.VITE_API_BASE || '/portal') + '/me/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrf.token },
    body: JSON.stringify(body),
    signal
  })
  if (!res.ok || !res.body) throw Error('问答服务暂时不可用，请刷新重试')
  if (!res.headers.get('content-type')?.includes('application/x-ndjson')) {
    const result = await res.json()
    throw Error(result.msg || '提问失败，请稍后重试')
  }
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) throw Error('回答中断，请重新发送')
      const lines = (buffer + value).split('\n')
      buffer = lines.pop() || ''
      for (const line of lines) {
        if (!line.trim()) continue
        const event = JSON.parse(line)
        if (event.code === 401) window.dispatchEvent(new Event('portal-session-expired'))
        if (event.error) throw Error(event.error)
        if (event.delta) append(event.delta)
        if (event.done) return event.conversationId as string
      }
    }
  } finally {
    await reader.cancel().catch(() => {})
  }
}

export const detail = (id:number) => get<Detail>('/entities/' + id)
export const search = (q:string, type='', page=1, exact=false) => get<Results>('/search',{q,type,page:String(page),exact:String(exact)})
export const intro = (data?:Detail) => data?.summary || data?.attributes.find(a=>a.name==='疾病简介')?.content
export async function resolveName(name:string) {
  const results = await search(name,'',1,true)
  const node = results.rows.find(n => n.type === 'DISEASE') ?? results.rows[0]
  if (!node) throw Error('未找到对应实体，请尝试其他名称')
  return node
}
