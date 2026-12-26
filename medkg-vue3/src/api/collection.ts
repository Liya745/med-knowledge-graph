import request, { download } from '@/utils/request'

export interface Collector {
  collectorId: number
  collectorName: string
  collectorCode: string
  collectorVersion: string
  collectorStatus: string
  moduleName: string
  sourceName: string
  sourceStatus: string
  description: string
  fileStatus: string
  fileError?: string
  lastScanTime: string
  remark?: string
}

export interface Source {
  sourceId: number
  sourceName: string
  sourceCode: string
  sourceStatus: string
  homepageUrl: string
  termsUrl?: string
  collectorCount: number
  remark?: string
}

export interface Batch {
  retainedCount: number
  batchId: number
  batchNo: string
  collectorName: string
  collectorVersion: string
  batchStatus: string
  runId?: string
  triggerBy: string
  startedAt?: string
  finishedAt?: string
  scopesCompleted?: number
  scopesDiscovered?: number
  storedCount: number
  fetchedCount?: number
  itemFailures?: number
  discoveryFailures?: number
  errorSummary?: string
  exitCode?: number
}

export interface RawItem {
  batchStatus: string
  itemId: number
  batchNo: string
  sourceName: string
  collectorName: string
  title?: string
  category?: string
  originalName?: string
  originUrl: string
  parentItemId?: number
  parentOriginUrl?: string
  itemStatus: string
  rawFormat?: string
  contentType?: string
  fileSize?: number
  recordCount?: number
  qualityWarning?: string | object
  contentSha256?: string
  ossBucket?: string
  ossObjectKey?: string
  lastError?: string
  storedAt?: string
}

interface SyncResult {
  registered: number
  refreshed: number
  missing: number
  errors: Record<string, string>
}

export type Resource = 'sources' | 'collectors' | 'batches' | 'items' | 'users'

export function setWebUser(id: number, enabled: boolean) {
  return request({ url: '/collection/users/' + id + '/status', method: 'put', params: { enabled } })
}

export function removeWebUser(id: number) {
  return request({ url: '/collection/users/' + id, method: 'delete' })
}

export function list<T>(resource: Resource, params: object): Promise<{ rows: T[], total: number }> {
  return request({ url: '/collection/' + resource, method: 'get', params })
}

export function detail<T>(resource: Resource, id: number): Promise<{ data: T }> {
  return request({ url: '/collection/' + resource + '/' + id, method: 'get' })
}

export function syncCollectors(): Promise<{ data: SyncResult }> {
  return request({ url: '/collection/collectors/sync', method: 'post' })
}

export function startCollector(id: number): Promise<{ data: { batchId: number } }> {
  return request({ url: '/collection/collectors/' + id + '/batches', method: 'post' })
}

export function setCollector(id: number, enable: boolean) {
  return request({ url: '/collection/collectors/' + id + (enable ? '/enable' : '/disable'), method: 'put' })
}

export function setSource(id: number, enable: boolean) {
  return request({ url: '/collection/sources/' + id + '/status', method: 'put', params: { status: enable ? 'ENABLED' : 'DISABLED' } })
}

export function downloadItem(item: RawItem) {
  const filename = item.originalName || ('raw-' + item.itemId + '.' + (item.rawFormat || 'bin').toLowerCase())
  return download('/collection/items/' + item.itemId + '/download', {}, filename, { timeout: 120000 })
}

export interface DeleteTask {
  taskId: string
  taskStatus: 'PREVIEW' | 'QUEUED' | 'CLEANING' | 'DONE' | 'FAILED'
  selectedCount: number
  relatedCount: number
  deleteCount: number
  ossDeleteCount: number
  ossRetainCount: number
  deletedFiles: number
  retainedFiles: number
  failedFiles: number
  createdAt: string
  errorMessage?: string
}

export function previewDelete(data: object): Promise<{ data: DeleteTask }> {
  return request({ url: '/collection/items/delete-preview', method: 'post', data, timeout: 60000, headers: { repeatSubmit: false } })
}

export function submitDelete(taskId: string): Promise<{ data: DeleteTask }> {
  return request({ url: '/collection/items/batch-delete', method: 'post', params: { taskId } })
}

export function deleteHistory(): Promise<{ data: DeleteTask[] }> {
  return request({ url: '/collection/items/delete-tasks', method: 'get' })
}

export function retryCleanup(taskId: string) {
  return request({ url: '/collection/items/delete-tasks/' + taskId + '/retry', method: 'post' })
}
