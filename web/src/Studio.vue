<script setup lang="ts">
import { ref, computed, defineAsyncComponent, nextTick, onMounted, onBeforeUnmount, watch } from 'vue'
import { ChevronRight, Plus, Send, Square, Settings2, MessagesSquare } from 'lucide-vue-next'
import { api, stamp, symbols, type Entry, type Run, type Ticket } from './demo'
import { streamRun } from './stream'
import { editable } from './session'
import RunInfo from './RunInfo.vue'
import OrderPicker from './OrderPicker.vue'
import TicketCard from './TicketCard.vue'
const ChatRoom = defineAsyncComponent(() => import('./ChatRoom.vue'))
const room = ref<{follow:()=>void}>()
watch(room, () => room.value?.follow(), { flush: "post" })
const Editor = defineAsyncComponent(() => import('./Editor.vue'))
const props = defineProps<{ entry: Entry; runs: Run[]; jump?: Run; desktop?: boolean; avatar?: string; name: string }>()
const emit = defineEmits<{ refresh: []; back: []; notice: [message: string] }>()
const editing = ref(false),
  published = ref(!!props.jump?.version)
const modelLabel = ref('')
const documentModel = ref('')
const available = ref<string[]>([])
async function refreshModels() {
  try {
    available.value = (await api<{modes:string[]}>('/knowledge/models')).modes
  } catch { available.value = [] }
}
const service = computed(
  () =>
    props.entry.id === 'support' &&
    (published.value || (props.entry.nodes.length === 1 && props.entry.nodes[0].type === 'support')),
)
const tickets = ref<Ticket[]>([])
const ticketError = ref(false)
const loadingTickets = ref(true)
async function loadTickets() {
  loadingTickets.value = true
  try {
    tickets.value = await api<Ticket[]>('/tickets')
    ticketError.value = false
  } catch {
    ticketError.value = true
  } finally {
    loadingTickets.value = false
  }
}
onMounted(() => {
  if (props.entry.id === 'support') {
    void refreshModels()
    void loadTickets()
    window.addEventListener('focus', loadTickets)
  }
})
onBeforeUnmount(() => window.removeEventListener('focus', loadTickets))
function ticketFor(r: Run) {
  const number = r.answer.action?.number
  return tickets.value.find((t) =>
    number ? t.orderNumber === number : !t.orderNumber && t.threadId === r.threadId,
  )
}
function acceptTicket(ticket: Ticket) {
  tickets.value = [ticket, ...tickets.value.filter((t) => t.number !== ticket.number)]
  bottom()
}
onMounted(async () => {
  const labels = {
    loopback: '本机接口',
    remote: '外部模型接口',
    rules: '本地规则 · 未启用模型',
    offline: 'AI 服务未连接',
  }
  try {
    const info = await api<{ location: keyof typeof labels; name: string }>('/runs/model')
    const name = info.name === 'qwen2.5-1.5b-instruct-q4_k_m' ? 'Qwen2.5 1.5B' : info.name
    modelLabel.value = [labels[info.location], name].filter(Boolean).join(' · ')
  } catch {
    modelLabel.value = '模型信息暂不可用'
  }
})
const thread = ref(props.jump?.threadId || props.runs[0]?.threadId || crypto.randomUUID())
const pending = ref(''),
  error = ref(''),
  input = ref(props.jump?.error ? props.jump.message : '')
const live = ref(''),
  stopping = ref(false),
  started = ref(false),
  submitted = ref('')
const lastResult = ref<Run>()
let controller: AbortController | undefined
const scroll = ref<HTMLElement>()
const messages = computed(() => {
  const list = props.runs.filter((r) => r.threadId === thread.value).reverse()
  if (lastResult.value?.threadId === thread.value && !list.some((r) => r.id === lastResult.value!.id))
    list.push(lastResult.value)
  return list
})
const sessions = computed(() => {
  const first = new Map<string, Run>()
  for (const run of props.runs) first.set(run.threadId, run)
  return Array.from(first.values())
})
const examples = computed(() =>
  service.value
    ? ['查物流', '申请售后需要哪些材料？', '收到商品后多久可以退货？', '转人工']
    : {
        condition: ['紧急，付款后页面出现故障', '请问什么时候发货？'],
        merge: [],
        support: ['收到商品后多久可以退货？', '什么时候发货？', '发票怎么开？'],
        stats: ['120, 350, 80, 245'],
        format: ['轻量通勤包，防泼水，可放 14 英寸电脑'],
        generate:
          props.entry.id === 'chat'
            ? ['用一个例子解释什么是工作流', '帮我写一封会议邀请', '给我三条学习 Java 的建议']
            : ['明天下午开会'],
        classify: ['紧急：系统故障，请协助处理'],
      }[props.entry.nodes[0].type],
)
const composer = ref<HTMLTextAreaElement>()
async function fillDraft(text: string) {
  input.value = text
  await nextTick()
  composer.value?.focus()
  composer.value?.setSelectionRange(text.length, text.length)
}
function bottom() {
  nextTick(() => {
    room.value?.follow()
    if (scroll.value) scroll.value.scrollTop = scroll.value.scrollHeight
  })
}
onMounted(bottom)
watch(messages, bottom)
function startThread() {
  choose(crypto.randomUUID())
}
function choose(id: string) {
  if (pending.value) return
  thread.value = id
  error.value = ''
  input.value = ''
}
onBeforeUnmount(() => {
  if (pending.value) void api('/runs/' + pending.value, 'DELETE').catch(() => {})
  controller?.abort()
})
async function submit(previous?: Run) {
  if ((!previous && !input.value.trim()) || pending.value) return
  error.value = ''
  live.value = ''
  submitted.value = previous?.message ?? input.value
  started.value = false
  stopping.value = false
  pending.value = crypto.randomUUID()
  controller = new AbortController()
  const timeout = window.setTimeout(() => controller?.abort(), 1300000)
  bottom()
  try {
    const run = await streamRun(
      {
        id: pending.value,
        message: submitted.value,
        threadId: thread.value,
        appId: props.entry.id,
        published: published.value,
        resumeFrom: previous?.id,
          documentModel: !previous && service.value && !published.value ? documentModel.value || undefined : undefined,
      },
      controller.signal,
      () => {
        started.value = true
      },
      (part) => {
        const box = scroll.value
        const follow = box && box.scrollHeight - box.scrollTop - box.clientHeight < 65
        live.value += part
        if (follow) bottom()
      },
    )
    lastResult.value = run
    if (!run.error && (!previous || input.value.trim() === previous.message)) input.value = ''
  } catch (e) {
    error.value =
      e instanceof TypeError || controller.signal.aborted
        ? '连接中断，请检查运行记录后重试。'
        : (e as Error).message
  } finally {
    clearTimeout(timeout)
    pending.value = ''
    stopping.value = false
    emit('refresh')
    bottom()
  }
}
async function stop() {
  if (!pending.value || stopping.value) return
  stopping.value = true
  try {
    await api('/runs/' + pending.value, 'DELETE')
  } catch {
    error.value = '停止请求未送达，请检查连接。'
    stopping.value = false
  }
}
function saved(message: string) {
  editing.value = false
  published.value = false
  emit('refresh')
  emit('notice', message)
}
</script>
<template>
  <div class="studio">
    <ChatRoom v-if="desktop && (entry.id === 'chat' || entry.kind === '工作流') && !editing" ref="room"
      v-model:input="input" v-model:published="published"
      :examples="examples" :avatar="avatar" :name="name" :entry="entry" :runs="runs" :thread="thread" :messages="messages" :sessions="sessions"
      :pending="pending" :live="live" :submitted="submitted" :started="started" :stopping="stopping"
      :error="error" :model="modelLabel" @choose="choose" @create="startThread" @submit="submit"
      @stop="stop" @back="emit('back')" @notice="emit('notice',$event)" @edit="editing=true" />
    <template v-else>
    <div class="studio-top">
      <button class="link" @click="emit('back')">我的应用 <ChevronRight /></button>
      <span class="badge" :class="entry.color"><component :is="symbols[entry.icon]" /></span>
      <h2>{{ entry.name }}</h2>
      <button v-if="editable" class="btn secondary" :disabled="!!pending" @click="editing = !editing">
        <MessagesSquare v-if="editing" /><Settings2 v-else />{{
          editing ? '返回试运行' : entry.kind === '工作流' ? '编辑工作流' : '配置智能体'
        }}
      </button>
    </div>
    <Editor v-if="editing" :entry="entry" @saved="saved" />
    <div v-else class="conversation panel">
      <div class="sessions">
        <button class="btn secondary" @click="startThread" :disabled="!!pending"><Plus />新会话</button>
        <p>历史会话</p>
        <button
          v-for="r in sessions"
          :key="r.threadId"
          :disabled="!!pending"
          :aria-pressed="thread === r.threadId"
          @click="choose(r.threadId)"
        >
          <b>{{ r.message }}</b
          ><small>{{ stamp(r.started) }}</small>
        </button>
        <small v-if="!sessions.length">发送第一条消息后自动保存</small>
      </div>
      <div class="chat">
        <div class="chat-tools">
          <OrderPicker
            v-if="service"
            :tickets="tickets"
            :disabled="!!pending"
            :waiting="
              !!messages.at(-1)?.answer.action &&
              !messages.at(-1)?.answer.action?.number &&
              messages.at(-1)?.answer.action?.tool !== 'handoff'
            "
            @draft="fillDraft"
            @refresh="loadTickets"
          />
          <span v-else>{{ entry.kind }} · {{ published ? '已发布版本' : '草稿试运行' }}</span>
          <span
            class="model-label"
            v-if="!published && entry.nodes.some((n) => n.type === 'support' || n.type === 'generate')"
            >{{ service && documentModel ? '文档原句模式 · 无依据时拒答' : modelLabel }}</span
          >
          <label v-if="service && !published" class="document-model">文档问答
            <select v-model="documentModel" :disabled="!!pending" @focus="refreshModels">
              <option value="">默认客服</option>
              <option v-for="m in ['lora','qlora']" :key="m" :value="m" :disabled="!available.includes(m)">
                {{ m==='lora'?'LoRA':'QLoRA' }} · 0.5B{{ available.includes(m)?'':'（未就绪）' }}
              </option>
            </select>
          </label>
          <select v-if="entry.version" v-model="published" :disabled="!!pending" aria-label="运行版本">
            <option :value="false">当前草稿</option>
            <option :value="true">发布版 v{{ entry.version }}</option>
          </select>
        </div>
        <p v-if="ticketError" role="alert" class="error">
          工单状态暂不可用。<button class="link" @click="loadTickets">重试</button>
        </p>
        <div class="messages" ref="scroll" aria-live="polite">
          <div class="welcome" v-if="!messages.length && !pending">
            <div class="flight" :class="entry.color">
              <svg aria-hidden="true" viewBox="0 0 360 96">
                <path
                  d="M4 69C75 80 121 40 84 30C50 21 66 90 169 70S211 13 298 42"
                  stroke="currentColor"
                  stroke-dasharray="4 6"
                  fill="none"
                  stroke-linecap="round"
                />
                <g class="plane">
                  <path fill="var(--tone)" d="M281 32L330 12L311 60L302 42L291 48L293 38Z" />
                  <path fill="var(--dark)" d="M293 38L330 12L302 42L291 48Z" />
                  <path fill="#ffffff7d" d="M281 32L330 12L293 38Z" />
                </g>
                <path
                  fill="#f7ab48"
                  d="M118 12Q119 21 127 22Q119 23 118 32Q117 23 109 22Q117 21 118 12Z"
                />
                <path
                  fill="var(--tone)"
                  d="M256 53Q257 61 264 62Q257 63 256 71Q255 63 248 62Q255 61 256 53Z"
                />
                <circle cx="63" cy="47" r="3" fill="var(--tone)" />
                <circle cx="276" cy="78" r="2.8" fill="#fbac53" />
              </svg>
              <span class="badge"><component :is="symbols[entry.icon]" /></span>
            </div>
            <h2>{{ entry.name }}</h2>
            <p>
              {{
                service
                  ? '查询政策与示例订单，或确认后交给企业客服核实。'
                  : entry.summary || '输入内容，试运行你的应用。'
              }}
            </p>
            <div v-if="!published" class="suggestions">
              <button v-for="sample in examples" :key="sample" @click="fillDraft(sample)">
                {{ sample }}
              </button>
            </div>
          </div>
          <section v-for="r of messages" :key="r.id" class="turn">
            <div class="question prose">{{ r.message }}</div>
            <div class="answer">
              <b>{{ entry.name }}</b>
              <div class="prose" :class="{ error: r.error && r.error !== '已停止' }">
                {{ r.error || r.answer.reply }}
              </div>
              <RunInfo :run="r" />
              <div class="resume" v-if="r.resumable && !messages.some((m) => m.resumedFrom === r.id)">
                <p>
                  沿用原输入和当时的流程，复用成功节点。未完成的模型调用会重新发起。修改输入后请直接发送。
                </p>
                <button class="btn secondary" :disabled="!!pending" @click="submit(r)">
                  {{ r.error === '已停止' ? '从断点继续' : '重试未完成节点' }}
                </button>
              </div>
              <TicketCard
                v-if="
                  r.answer.action &&
                  (r.answer.action.tool === 'handoff' ||
                    (['prepare_ticket', 'review_order'].includes(r.answer.action.tool) &&
                      r.answer.action.number))
                "
                :run-id="r.id"
                :action="r.answer.action"
                :ticket="ticketFor(r)"
                :latest="messages.at(-1)?.id === r.id"
                :disabled="!!pending || ticketError || loadingTickets"
                @created="acceptTicket"
                @refresh="loadTickets"
              />
              <button
                v-else-if="r.answer.action?.number && messages.at(-1)?.id === r.id && editable"
                class="link"
                :disabled="!!pending"
                @click="fillDraft('为 ' + r.answer.action.number + ' 申请售后')"
              >
                为这笔订单申请售后 <ChevronRight />
              </button>
              <button class="link" v-if="r.error" :disabled="!!pending" @click="fillDraft(r.message)">
                重新填入原输入
              </button>
            </div>
          </section>
          <section v-if="pending" class="turn live" aria-busy="true">
            <div class="question prose">{{ submitted }}</div>
            <div class="answer">
              <b>{{ entry.name }}</b>
              <div class="prose" v-if="live">{{ live }}</div>
              <div role="status" class="live-state">
                <i></i
                >{{ stopping ? '正在停止…' : live ? '正在生成…' : started ? '正在处理…' : '正在连接…' }}
              </div>
            </div>
          </section>
        </div>
        <form class="composer" @submit.prevent="submit()">
          <p role="alert" class="error" v-if="error">{{ error }}</p>
          <textarea
            ref="composer"
            v-model="input"
            maxlength="500"
            :disabled="!!pending"
            rows="3"
            aria-label="输入消息"
            placeholder="输入消息，按 Ctrl + Enter 发送"
            @keydown.ctrl.enter.prevent="submit()"
            @keydown.meta.enter.prevent="submit()"
          ></textarea>
          <div>
            <small>{{ input.length }} / 500</small>
            <button
              type="button"
              v-if="pending"
              :disabled="!started || stopping"
              class="btn secondary"
              @click="stop"
            >
              <Square />{{ stopping ? '正在停止' : '停止生成' }}
            </button>
            <button v-else class="btn primary" :disabled="!input.trim()"><Send />发送</button>
          </div>
        </form>
      </div>
    </div>
    </template>
  </div>
</template>
<style scoped>
.document-model {display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin:0;font-size:13px}
.document-model select {min-height:44px;width:auto;max-width:100%}
.resume {
  padding: 12px 14px;
  background: var(--tint);
  border-radius: 12px;
  margin-bottom: 8px;
}
.resume p {
  margin: 0 0 10px;
  line-height: 1.6;
  font-size: 13px;
}
.resume button {
  min-height: 44px;
}
</style>
