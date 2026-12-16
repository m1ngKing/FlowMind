<script setup lang="ts">
import { ref, computed, defineAsyncComponent, nextTick, onMounted, watch } from 'vue'
import { ChevronRight, Plus, Send, Square, Settings2, MessagesSquare } from 'lucide-vue-next'
import { api, stamp, symbols, type Entry, type Run } from './demo'
import RunInfo from './RunInfo.vue'
const Editor = defineAsyncComponent(() => import('./Editor.vue'))
const props = defineProps<{ entry: Entry; runs: Run[]; jump?: Run }>()
const emit = defineEmits<{ refresh: []; back: []; notice: [message: string] }>()
const editing = ref(false),
  published = ref(!!props.jump?.version)
const thread = ref(props.jump?.threadId || props.runs[0]?.threadId || crypto.randomUUID())
const pending = ref(''),
  error = ref(''),
  input = ref(props.jump?.error ? props.jump.message : '')
const scroll = ref<HTMLElement>()
const messages = computed(() => props.runs.filter((r) => r.threadId === thread.value).reverse())
const sessions = computed(() => {
  const first = new Map<string, Run>()
  for (const run of props.runs) first.set(run.threadId, run)
  return Array.from(first.values())
})
const examples = computed(
  () =>
    ({
      support: ['收到商品后多久可以退货？', '什么时候发货？', '发票怎么开？'],
      stats: ['120, 350, 80, 245'],
      format: ['轻量通勤包，防泼水，可放 14 英寸电脑'],
      generate: ['明天下午开会'],
      classify: ['紧急：系统故障，请协助处理'],
    })[props.entry.nodes[0].type],
)
function bottom() {
  nextTick(() => {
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
async function submit() {
  if (!input.value.trim() || pending.value) return
  error.value = ''
  pending.value = crypto.randomUUID()
  try {
    await api('/runs', 'POST', {
      id: pending.value,
      message: input.value,
      threadId: thread.value,
      appId: props.entry.id,
      published: published.value,
    })
    input.value = ''
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    pending.value = ''
    emit('refresh')
    bottom()
  }
}
async function stop() {
  try {
    await api('/runs/' + pending.value, 'DELETE')
  } catch (e) {
    error.value = (e as Error).message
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
    <div class="studio-top">
      <button class="link" @click="emit('back')">我的应用 <ChevronRight /></button>
      <span class="badge" :class="entry.color"><component :is="symbols[entry.icon]" /></span>
      <h2>{{ entry.name }}</h2>
      <button class="btn secondary" :disabled="!!pending" @click="editing = !editing">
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
          <span>{{ entry.kind }} · {{ published ? '已发布版本' : '草稿试运行' }}</span>
          <select v-if="entry.version" v-model="published" :disabled="!!pending" aria-label="运行版本">
            <option :value="false">当前草稿</option>
            <option :value="true">发布版 v{{ entry.version }}</option>
          </select>
        </div>
        <div class="messages" ref="scroll" aria-live="polite">
          <div class="welcome" v-if="!messages.length">
            <span class="badge" :class="entry.color"><component :is="symbols[entry.icon]" /></span>
            <h2>{{ entry.name }}</h2>
            <p>{{ entry.summary || '输入内容，试运行你的应用。' }}</p>
            <div v-if="!published" class="suggestions">
              <button v-for="sample in examples" :key="sample" @click="input = sample">
                {{ sample }}
              </button>
            </div>
          </div>
          <section v-for="r of messages" :key="r.id" class="turn">
            <div class="question prose">{{ r.message }}</div>
            <div class="answer">
              <b>{{ entry.name }}</b>
              <div class="prose" :class="{ error: r.error }">{{ r.error || r.answer.reply }}</div>
              <RunInfo :run="r" />
              <button class="link" v-if="r.error" :disabled="!!pending" @click="input = r.message">
                重新填入原输入
              </button>
            </div>
          </section>
          <p v-if="pending" role="status">正在执行，请稍候…</p>
        </div>
        <form class="composer" @submit.prevent="submit">
          <p role="alert" class="error" v-if="error">{{ error }}</p>
          <textarea
            v-model="input"
            maxlength="500"
            :disabled="!!pending"
            rows="3"
            aria-label="输入消息"
            placeholder="输入消息，按 Ctrl + Enter 发送"
            @keydown.ctrl.enter.prevent="submit"
            @keydown.meta.enter.prevent="submit"
          ></textarea>
          <div>
            <small>{{ input.length }} / 500</small>
            <button type="button" v-if="pending" class="btn secondary" @click="stop">
              <Square />停止执行
            </button>
            <button v-else class="btn primary" :disabled="!input.trim()"><Send />发送</button>
          </div>
        </form>
      </div>
    </div>
  </div>
</template>
