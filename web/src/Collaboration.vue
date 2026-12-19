<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ChartColumn, Copy, FilePenLine, ListChecks, Play, RefreshCw, ShieldCheck } from 'lucide-vue-next'
import { api } from './demo'

const roles = {
  analyst: { title: '分析员', icon: ChartColumn, task: '从业务数据中确定优先事项' },
  writer: { title: '撰写员', icon: FilePenLine, task: '起草行动建议和验收方式' },
  reviewer: { title: '审核员', icon: ShieldCheck, task: '核对依据，决定通过或退回' },
}
const sources = { current: '本周团队数据', sample: '示例数据' }
const focuses = { auto: '自动选择', support: '客服工单', marketing: '模拟营销' }
type Step = {
  role: keyof typeof roles; mode: 'model' | 'rules'; round: number; output: string
  decision: '' | 'approve' | 'revise'
}
type Stats = {
  waiting: number; active: number; resolved: number; campaigns: number
  completed: number; reached: number; clicks: number
}
type Run = {
  id: string; created: number; source: keyof typeof sources
  input: { stats: Stats; focus: keyof typeof focuses }
  result: { approved: boolean; steps: Step[] }
}
const source = ref<Run['source']>('current')
const focus = ref<keyof typeof focuses>('auto')
const history = ref<Run[]>([])
const active = ref<Run>()
const busy = ref('')
const error = ref('')
const notice = ref('')
const panel = ref<HTMLElement>()
const steps = computed(() => active.value?.result.steps ?? [])
const final = computed(() => steps.value.at(-2))
const stats = computed(() => active.value?.input.stats)
const time = (ms: number) => new Date(ms).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai',hour12:false})
const date = (run: Run) => sources[run.source]+' · '+time(run.created)
function label(run: Run) {
  if (!run.result.approved) return '需人工复核'
  return run.result.steps.at(-1)?.mode === 'rules' ? '规则通过' : 'AI 审核通过'
}
function input(i: number) {
  const step = steps.value[i]
  if (step.role === 'reviewer') return '优先事项与第 '+step.round+' 稿'
  if (step.role === 'analyst') return '团队统计与分析重点'
  return step.round === 1 ? '分析员确定的优先事项' : '优先事项、上一稿和审核意见'
}
async function show(run: Run) {
  active.value = run
  error.value = notice.value = ''
  await nextTick()
  panel.value?.focus()
}
async function load(start = false) {
  if (busy.value) return
  busy.value = start ? '正在协作，审核退回时将自动改写…' : '正在读取团队记录…'
  error.value = notice.value = ''
  try {
    if (start) {
      const run = await api<Run>('/collaborations','POST',{source:source.value,focus:focus.value})
      history.value = [run,...history.value].slice(0,20)
      await show(run)
    } else {
      history.value = await api<Run[]>('/collaborations')
      active.value = history.value[0]
    }
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = ''
  }
}
async function copy() {
  if (!active.value || !final.value || !active.value.result.approved) return
  try {
    await navigator.clipboard.writeText([date(active.value),steps.value[0].output,final.value.output].join('\n\n'))
    notice.value = '已复制计划和数据来源'
  } catch {
    notice.value = '复制失败，请手动选择文本复制。'
  }
}
onMounted(() => load())
</script>
<template>
  <section class="collab">
    <div class="spread">
      <div><h1>多智能体协作</h1><p>根据团队运营数据，制定下周行动计划</p></div>
      <button class="btn secondary" :disabled="!!busy" @click="load()"><RefreshCw/>刷新记录</button>
    </div>
    <div class="panel">
      <div class="agents">
        <div v-for="role in roles" :key="role.title" class="agent">
          <component :is="role.icon" aria-hidden="true"/>
          <div><strong>{{ role.title }}</strong><p>{{ role.task }}</p></div>
        </div>
      </div>
      <form @submit.prevent="load(true)">
        <label>数据来源
          <select v-model="source" :disabled="!!busy">
            <option v-for="(name,key) in sources" :key="key" :value="key">{{ name }}</option>
          </select>
        </label>
        <label>分析重点
          <select v-model="focus" :disabled="!!busy">
            <option v-for="(name,key) in { auto: focuses.auto, support: focuses.support }" :key="key" :value="key">{{ name }}</option>
          </select>
        </label>
        <button class="btn primary" :disabled="!!busy"><Play/>开始协作</button>
      </form>
      <p>{{ source === 'sample' ? '使用内置示例，不读取企业业务数据。' : '按北京时间统计本周一至今的新记录。' }}最多改写两次，结果仅供参考，不会自动执行。</p>
      <p v-if="busy" role="status">{{ busy }}</p>
      <p v-if="error" role="alert" class="error">{{ error }}</p>
    </div>
    <div v-if="active && stats && final" class="columns">
      <article class="panel" ref="panel" tabindex="-1" aria-label="行动计划">
        <div class="spread">
          <h2>{{ active.result.approved ? '下周行动计划' : '待复核草稿' }}</h2>
          <b :class="{error:!active.result.approved}">{{ label(active) }}</b>
        </div>
        <p>{{ date(active) }} 北京时间 · {{ focuses[active.input.focus] }}</p>
        <div class="paper">
          <strong>第 {{ final.round }} 稿</strong>
          <div class="text">{{ final.output }}</div>
          <button v-if="active.result.approved" class="btn secondary" @click="copy"><Copy/>复制计划</button>
          <p v-else>已达到改写上限，请人工核对最后一轮意见。</p>
          <p role="status" v-if="notice">{{ notice }}</p>
        </div>
        <h3>协作依据</h3>
        <p>工单 · 待接单 {{ stats.waiting }}，处理中 {{ stats.active }}，已办结 {{ stats.resolved }}</p>
        <p v-if="stats.campaigns">历史模拟活动 · 新增 {{ stats.campaigns }} 场，模拟完成 {{ stats.completed }} 场，触达 {{ stats.reached }} 人次，点击 {{ stats.clicks }} 人次</p>
      </article>
      <div class="panel">
        <h2><ListChecks/>协作过程 · {{ steps.length }} 步</h2>
        <ol>
          <li v-for="(step,i) in steps" :key="active.id+i">
            <div class="spread">
              <strong>{{ i+1 }}. {{ roles[step.role].title }} {{ step.round ? '· 第 '+step.round+' 轮' : '' }}</strong>
              <small>{{ step.mode === 'model' ? '本地模型' : '规则' }}{{ step.decision === 'approve' ? ' · 通过' : step.decision === 'revise' ? ' · 退回' : '' }}</small>
            </div>
            <p>输入 · {{ input(i) }}</p>
            <div class="text">{{ step.output }}</div>
          </li>
        </ol>
      </div>
    </div>
    <div class="panel">
      <h2>团队记录 · 最近 20 次</h2>
      <p v-if="!busy && !history.length">还没有协作记录。没有业务数据时，可选用示例数据体验。</p>
      <button v-for="run in history" :key="run.id" class="record-choice spread" :disabled="!!busy"
        :aria-pressed="active?.id===run.id" @click="show(run)">
        <span>{{ date(run) }} · {{ focuses[run.input.focus] }}</span>
        <span>{{ label(run) }} · {{ run.result.steps.length }} 步</span>
      </button>
    </div>
  </section>
</template>
<style scoped>
.collab,.panel,.columns,.agents,.paper,form {display:grid;grid-template-columns:minmax(0,1fr);gap:14px;min-width:0;align-content:start}
.panel {padding:clamp(16px,2vw,26px);overflow-wrap:anywhere}
.spread,.agent,h2 {display:flex;align-items:center;flex-wrap:wrap;gap:10px}
.spread {justify-content:space-between}
.agents {grid-template-columns:repeat(3,minmax(0,1fr));padding-bottom:16px;border-bottom:1px solid var(--line)}
.agent {flex-wrap:nowrap}
.agent svg {color:var(--accent);flex-shrink:0}
form {grid-template-columns:1fr 1fr auto;align-items:end}
select {width:100%;display:block;color:var(--ink);background:white;min-height:44px;border:1px solid var(--line);border-radius:10px;margin-top:6px;padding:8px;font-size:16px}
button {min-height:44px}
.columns {grid-template-columns:minmax(0,1fr) minmax(0,1.1fr);align-items:start}
p,small {color:var(--muted);line-height:1.65}
small {font-size:13px}
h2 {font-size:18px}
h3 {font-size:15px}
b,.paper strong {color:var(--accent)}
.error {color:#a02e2e}
.text {white-space:pre-wrap;line-height:1.9;color:var(--ink)}
.paper {background:var(--surf);padding:18px;border-radius:12px}
.paper .btn {justify-self:start}
ol {padding:0;margin:0;list-style:none}
li {border-left:3px solid var(--accent);padding:0 0 0 14px;margin-bottom:18px}
li:last-child {margin-bottom:0}
li p {margin:4px 0;font-size:13px}
.record-choice {border:1px solid var(--line);padding:12px;text-align:left;border-radius:11px}
.record-choice:hover,.record-choice[aria-pressed=true] {border-color:var(--accent);background:var(--surf);color:var(--accent)}
@media(max-width:980px){.columns,.agents,form{grid-template-columns:minmax(0,1fr)}}
</style>
