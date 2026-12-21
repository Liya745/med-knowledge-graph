import request from '@/utils/request'

export type Row = Record<string, any>
export interface Page {
  rows: Row[]
  total: number
}

export async function fetchPage(section: string, params: Row = {}): Promise<Page> {
  const response = await request({ url: '/knowledge/' + section, method: 'get', params })
  return response.data
}

export async function fetchDetail(section: string, id: number): Promise<Row> {
  const response = await request({ url: '/knowledge/' + section + '/' + id, method: 'get' })
  return response.data
}

export function modify(path: string, data?: Row, method = 'post', params?: Row) {
  return request({ url: '/knowledge/' + path, method, params, data, timeout: 60000 })
}

export function uploadDataset(file: File, parser: string, onProgress: (event: { loaded: number }) => void) {
  return request({
    url: '/knowledge/datasets/upload', method: 'post', params: { parser }, data: file, timeout: 300000,
    headers: { 'Content-Type': 'application/octet-stream', repeatSubmit: false }, onUploadProgress: onProgress
  })
}

export const labels: Record<string, string> = {
  PENDING: '待处理', RUNNING: '导入中', SUCCESS: '已完成', FAILED: '失败', PARTIAL: '部分成功',
  VALID: '正常', REVIEW: '待复核', INVALID: '无效', SKIPPED: '已跳过', APPROVED: '已通过',
  REJECTED: '已驳回', ENABLED: '启用', DISABLED: '停用'
}

export function pretty(value: unknown) {
  try {
    return JSON.stringify(typeof value === 'string' ? JSON.parse(value) : value, null, 2)
  } catch {
    return String(value)
  }
}
