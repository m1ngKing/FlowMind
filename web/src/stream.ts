import type { Run } from './demo'
import { headers, checkStatus } from './session'

type Request = Pick<Run, 'id' | 'message' | 'appId' | 'threadId'> & {
  published: boolean
  resumeFrom?: string
  documentModel?: string
}

// A transport chunk can end inside a Chinese character or an SSE event.
export async function streamRun(
  request: Request,
  signal: AbortSignal,
  onStart: () => void,
  append: (text: string) => void,
): Promise<Run> {
  const response = await fetch('/api/runs/stream', {
    method: 'POST',
    headers: { ...headers(), Accept: 'text/event-stream' },
    body: JSON.stringify(request),
    signal,
  })
  checkStatus(response.status)
  if (
    !response.ok ||
    !response.body ||
    !response.headers.get('content-type')?.includes('text/event-stream')
  )
    throw new Error('无法连接流式服务，请检查 Java 服务并重试。')
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) throw new Error('回答中途断开，请检查网络后重试。')
      buffer = (buffer + value).replace(/\r\n/g, '\n')
      let boundary = buffer.indexOf('\n\n')
      while (boundary >= 0) {
        const lines = buffer.slice(0, boundary).split('\n')
        buffer = buffer.slice(boundary + 2)
        boundary = buffer.indexOf('\n\n')
        const type = lines
          .find((s) => s.startsWith('event:'))
          ?.slice(6)
          .trim()
        const raw = lines
          .filter((s) => s.startsWith('data:'))
          .map((s) => s.slice(5))
          .join('\n')
        if (!raw) continue
        const data = JSON.parse(raw)
        if (type === 'start') onStart()
        if (type === 'delta') append(data.text)
        if (type === 'failed') throw new Error(data.error)
        if (type === 'done') {
          if (data.id !== request.id) throw new Error('运行编号不匹配，请重新加载会话。')
          return data as Run
        }
      }
    }
  } finally {
    await reader.cancel().catch(() => {})
  }
}
