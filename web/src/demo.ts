import { headers, checkStatus } from './session'
import {
  Bot,
  Headset,
  Feather,
  FileText,
  ChartColumnIncreasing,
  Languages,
  Mail,
  Workflow,
} from 'lucide-vue-next'
export const symbols = {
  Headset,
  Feather,
  ChartColumnIncreasing,
  FileText,
  Languages,
  Mail,
  Bot,
  Workflow,
}
export const types = {
  support: '知识库问答',
  format: '文本模板',
  stats: '数字统计',
  generate: '模型生成',
  classify: '邮件分类',
  condition: '条件分支',
  merge: '结果汇合',
}
export type Task = keyof typeof types
export type FlowNode = {
  id: string
  type: Task
  config: string
  after: string[]
  x: number
  y: number
  branches?: Record<string, boolean>
}
export type Entry = {
  id: string
  name: string
  kind: '智能体' | '工作流'
  icon: keyof typeof symbols
  color: string
  summary: string
  nodes: FlowNode[]
  favorite: boolean
  version: number
  created: number
  updated: number
}
export type Doc = { id: string; title: string; body: string; keywords: string }
export type Part = { part: number; page: number; start: number; end: number; body: string }
export type Evidence = Part & { filename: string; score: number }
export type ServiceAction = {
  tool: string
  number: string
  product: string
  reason: string
  basis?: string
}
export const ticketState = {
  LOCAL: '仅本人可见',
  WAITING: '待接单',
  ACTIVE: '处理中',
  RESOLVED: '已办结',
}
export type Ticket = {
  number: string
  orderNumber: string | null
  reason: string
  created: number
  updated: number
  state: keyof typeof ticketState
  requester: string
  handler: string | null
  assignedToMe: boolean
  basis: string
  product: string | null
  reply: string | null
  threadId: string | null
}
export type Run = {
  id: string
  resumable?: boolean
  resumedFrom?: string
  appId: string
  threadId: string
  message: string
  version: number
  started: number
  elapsedMs: number
  error: string | null
  answer: {
    reply: string
    source: string
    evidence?: Evidence[] | null
    action?: ServiceAction | null
    mode: 'local' | 'demo' | 'model' | 'agent' | 'lora' | 'qlora' | 'content-model' | 'content-local' | 'content-mixed' | 'content-filtered'
    tokens: number | null
    steps: {
      name: string
      detail: string
      elapsedMs: number
      nodeId?: string
      wave?: number
      status?: 'success' | 'skipped' | 'failed' | 'reused' | 'stopped'
    }[]
  }
}
export type Workspace = {
  avatar: string
  apps: Entry[]
  templates: Entry[]
  docs: Doc[]
  runs: Run[]
  name: string
  readUntil: number
}
export const mode = {
  lora: '千问 0.5B · LoRA', qlora: '千问 0.5B · QLoRA',
  demo: '本地条款', local: '本地执行', model: '模型回答', agent: '客服 Agent',
  'content-model': 'AI 文案', 'content-local': '模板文案',
  'content-mixed': 'AI 与模板文案', 'content-filtered': '风险过滤后使用模板'
}
export function newNode(type: Task, i = 0): FlowNode {
  return {
    id: crypto.randomUUID(),
    type,
    x: 40 + (i % 3) * 210,
    y: 60 + Math.floor(i / 3) * 125,
    after: [],
    config: {
      format: '{{input}}',
      generate: '请总结以下内容',
      classify: '紧急 投诉 退款',
      condition: '紧急 投诉 故障',
      merge: '',
      support: '',
      stats: '',
    }[type],
  }
}

export function stamp(time: number) {
  return new Date(time).toLocaleString('zh-CN', {
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })
}

export async function api<T = void>(path: string, method = 'GET', data?: unknown): Promise<T> {
  let res: Response
  try {
    res = await fetch('/api' + path, {
      method,
      headers: data instanceof FormData ? { 'X-XSRF-TOKEN': headers()['X-XSRF-TOKEN'] } : headers(),
      body: data instanceof FormData ? data : JSON.stringify(data),
      signal: AbortSignal.timeout(
        path === '/runs' ? 370000 : path.startsWith('/mail') || path.startsWith('/knowledge/') || ['/content', '/analytics', '/weekly', '/collaborations'].includes(path) ? 120000 : 15000,
      ),
    })
  } catch {
    throw new Error('无法连接工作台，请检查服务后重试')
  }
  checkStatus(res.status)
  const text = await res.text()
  let result
  try {
    result = text ? JSON.parse(text) : null
  } catch {
    throw new Error('工作台服务不可用，请检查 Java 服务后重试')
  }
  if (!res.ok) throw new Error(result?.error || '请求失败，请检查 Java 服务后重试')
  return result
}
export function readLegacy(): Entry[] {
  try {
    const old = JSON.parse(localStorage.getItem('flowmind.preview.v1') || '{}')
    return Array.isArray(old.apps)
      ? old.apps.filter(
          (a: Entry) => a && typeof a.name === 'string' && ['工作流', '智能体'].includes(a.kind),
        )
      : []
  } catch {
    return []
  }
}
