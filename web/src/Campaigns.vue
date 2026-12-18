<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { Megaphone, RefreshCw, Users, Feather } from 'lucide-vue-next'
import { api, stamp } from './demo'
import { manager } from './session'

defineEmits<{ write: [] }>()
type Item = { title: string; body: string; channel: string }
type Draft = { id: string; revision: number; items: Item[] }
type Row = { id: string; product: string; updated: number }
const states = { PENDING: '待审核', READY: '等待执行', DONE: '模拟完成', REJECTED: '已驳回' }
type Campaign = Item & {
  id: string; state: keyof typeof states; scheduled: number; segment: string
  audience: number; reached: number; clicks: number
}
type Board = { segments: { name: string; count: number }[]; campaigns: Campaign[] }
const board = ref<Board>()
const rows = ref<Row[]>([])
const draft = ref<Draft>()
const index = ref(0)
const segment = ref(0)
const when = ref('')
const busy = ref(false)
const error = ref('')
const message = ref('')
const item = computed(() => draft.value?.items[index.value])
const group = computed(() => board.value?.segments[segment.value])
const date = (value: number) => new Date(value).toLocaleString('zh-CN', { hour12: false })
let timer: number
async function run(action: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() }
  catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
async function refresh() {
  board.value = await api<Board>('/campaigns')
}
async function load() {
  await refresh()
  const all: Row[] = []
  let batch: Row[]
  do {
    batch = await api<Row[]>('/content?offset=' + all.length)
    all.push(...batch)
  } while (batch.length === 20)
  rows.value = all
  if (draft.value) await choose(draft.value.id)
}
async function choose(id: string) {
  draft.value = undefined
  index.value = 0
  message.value = ''
  if (id) draft.value = await api<Draft>('/content/' + id)
}
function selectDraft(event: Event) {
  const id = (event.target as HTMLSelectElement).value
  void run(() => choose(id))
}
async function submit() {
  if (!draft.value || !item.value || !group.value) return
  const scheduled = when.value ? new Date(when.value).getTime() : 0
  if (when.value && !(scheduled > Date.now())) throw Error('请设置未来时间或清空时间。')
  await api('/campaigns', 'POST', {
    draft: draft.value.id, revision: draft.value.revision, channel: item.value.channel,
    segment: group.value.name, scheduled,
  })
  draft.value = undefined
  when.value = ''
  message.value = '已提交，等待所有者或管理员审核。'
  await refresh()
}
async function review(c: Campaign, approve: boolean) {
  if (!confirm((approve ? '通过审核并按计划模拟触达' : '驳回活动') + '「' + c.title + '」？')) return
  await api('/campaigns/' + c.id + '/review', 'POST', { approve })
  message.value = ''
  await refresh()
}
onMounted(() => {
  void run(load)
  timer = window.setInterval(() => {
    if (!error.value && board.value?.campaigns.some(c => c.state === 'READY')) void run(refresh)
  }, 3500)
})
onUnmounted(() => clearInterval(timer))
</script>

<template>
  <section class="campaigns">
    <div class="bar">
      <div><h1>营销活动</h1><p>模拟环境 · 使用示例客户，所有活动均不会对外发送</p></div>
      <button class="btn secondary" :disabled="busy" @click="run(load)"><RefreshCw />刷新</button>
    </div>
    <p v-if="error" role="alert" class="warning">{{ error }}</p>
    <p v-if="message" role="status">{{ message }}</p>
    <p v-if="!board && busy">正在读取活动…</p>
    <div v-if="board" class="columns">
      <form class="panel" @submit.prevent="run(submit)">
        <h2><Megaphone />新建活动</h2>
        <label>个人草稿
          <select :value="draft?.id || ''" :disabled="busy" @change="selectDraft">
            <option value="">请选择已保存的文案</option>
            <option v-for="r in rows" :key="r.id" :value="r.id">{{ r.product }} · {{ stamp(r.updated) }}</option>
          </select>
        </label>
        <button type="button" class="link" @click="$emit('write')"><Feather :size="16"/>去内容创作写文案</button>
        <label v-if="draft">文案渠道
          <select v-model="index"><option v-for="(it,i) in draft.items" :key="it.channel" :value="i">{{ it.channel }}</option></select>
        </label>
        <div v-if="item" class="preview"><strong>{{ item.title }}</strong><p>{{ item.body }}</p></div>
        <label>客户分群
          <select v-model="segment">
            <option v-for="(g,i) in board.segments" :key="g.name" :value="i">{{ g.name }} · {{ g.count }} 人</option>
          </select>
        </label>
        <p><Users :size="16"/> 60 位模拟客户中已排除 6 位退订者</p>
        <label>计划时间（选填，本地时间）<input v-model="when" type="datetime-local"/></label>
        <p>留空或到期后才通过审核，将在审核后尽快执行。提交后，团队编辑者和管理人员可查看所选文案。</p>
        <button class="btn primary" :disabled="busy || !item">提交审核</button>
      </form>
      <div class="panel">
        <h2>团队活动 · {{ board.campaigns.length }}</h2>
        <p v-if="!board.campaigns.length">暂无活动。提交一篇文案后，可在这里审核并查看模拟结果。</p>
        <article v-for="c in board.campaigns" :key="c.id">
          <div class="bar"><strong>{{ c.title }}</strong><b>{{ states[c.state] }}</b></div>
          <p>{{ c.channel }} · {{ c.segment }} · {{ c.audience }} 人</p>
          <p>最早执行时间 · {{ date(c.scheduled) }}</p>
          <details :open="c.state === 'PENDING'"><summary>活动文案</summary><p>{{ c.body }}</p></details>
          <div v-if="c.state === 'PENDING' && manager" class="bar">
            <button class="btn secondary" :disabled="busy" @click="run(() => review(c,false))">驳回</button>
            <button class="btn primary" :disabled="busy" @click="run(() => review(c,true))">审核通过</button>
          </div>
          <div v-if="c.state === 'DONE'" class="preview">
            模拟触达 {{ c.reached }} 人 · 点击 {{ c.clicks }} 人 · 点击率 {{ c.reached ? (100*c.clicks/c.reached).toFixed(1)+'%' : '—' }}
          </div>
        </article>
      </div>
    </div>
  </section>
</template>

<style scoped>
.campaigns,.columns,.panel,article { display:grid; gap:16px; min-width:0; grid-template-columns:minmax(0,1fr); align-content:start }
.columns { grid-template-columns:minmax(315px, 2fr) minmax(0,3fr); align-items:start }
.panel { padding:clamp(16px,2vw,28px); overflow-wrap:anywhere }
.bar,h2 { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
.bar { justify-content:space-between }
h2 { font-size:19px }
p { color:var(--muted); font-size:14px; line-height:1.7; white-space:pre-wrap }
input,select { width:100%; min-width:0; display:block; margin-top:8px; border:1px solid var(--line); border-radius:10px; background:white; padding:10px; color:var(--ink); min-height:44px }
label,strong { font-weight:600; min-width:0 }
.preview { background:var(--surf); padding:16px; border-radius:12px; line-height:1.7 }
article { border-top:1px solid var(--line); padding:18px 0; gap:9px }
summary,b,.link { cursor:pointer; color:var(--accent); font-size:14px; line-height:2 }
b { cursor:default }
button,summary { min-height:44px }
.link { justify-self:start }
button:disabled { opacity:.55; cursor:not-allowed }
@media(max-width:1000px){.columns{grid-template-columns:minmax(0,1fr)}input,select{font-size:16px}}
</style>
