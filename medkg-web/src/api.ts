import { reactive } from 'vue'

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
  if (json.code !== 200) throw Error(json.msg || '查询失败')
  return json.data
}

// 单轮问答只提交当前问题，避免健康信息出现在 URL 和浏览器历史中。
export async function askQuestion(question: string): Promise<string> {
  const res = await fetch((import.meta.env.VITE_API_BASE || '/portal') + '/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ question }),
    signal: AbortSignal.timeout(60000)
  })
  if (!res.ok) throw Error('问答服务暂时不可用')
  const result = await res.json()
  if (result.code !== 200) throw Error(result.msg || '提问失败，请稍后再试')
  if (!result.data?.answer) throw Error('未收到有效回答')
  return result.data.answer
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
