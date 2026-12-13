import { ElMessageBox } from 'element-plus'
import { list, type Resource } from '@/api/collection'

export const statusNames: Record<string, string> = {
  ENABLED: '已启用', DISABLED: '已停用', PENDING: '待确认', NORMAL: '正常', MISSING: '缺失',
  INVALID: '异常', RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', PARTIAL: '部分成功',
  CANCELLED: '已取消', STORED: '已入库'
}

export function time(value?: string) {
  return value?.replace('T', ' ').slice(0, 19) || '—'
}

export function safeUrl(value?: string) {
  return value && /^https?:\/\//i.test(value) ? value : undefined
}

export async function confirmAction(message: string) {
  return ElMessageBox.confirm(message, '操作确认', { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' })
    .then(() => true, () => false)
}

// 请求序号防止旧查询覆盖最新筛选结果。
export function useList<T>(resource: Resource, filters: Record<string, string>) {
  const rows = shallowRef<T[]>([])
  const total = ref(0)
  const page = ref(1)
  const limit = ref(10)
  const loading = ref(false)
  let revision = 0
  onBeforeUnmount(() => revision++)

  async function load(silent = false) {
    const current = ++revision
    loading.value = !silent
    try {
      const result = await list<T>(resource, { ...filters, pageNum: page.value, pageSize: limit.value })
      if (current === revision) {
        rows.value = result.rows
        total.value = result.total
      }
    } finally {
      if (current === revision) loading.value = false
    }
  }

  function search() {
    page.value = 1
    return load()
  }

  function reset() {
    for (const key of Object.keys(filters)) filters[key] = ''
    return search()
  }

  return { rows, total, page, limit, loading, load, search, reset }
}
