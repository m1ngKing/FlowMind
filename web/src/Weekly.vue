<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { CalendarDays, Download, FileText, RefreshCw, Sparkles } from 'lucide-vue-next'
import { api } from './demo'

type Stats = {
  waiting: number; active: number; resolved: number
  campaigns: number; completed: number; reached: number; clicks: number
}
type Report = {
  id: string; start: string; end: string; generated: number; automatic: boolean
  stats: Stats; summary: string; action: string; ai: boolean
}
type Board = { next: number | null; reports: Report[] }
const board = ref<Board>()
const selected = ref('')
const preview = ref<HTMLElement>()
async function showReport(id: string) {
  selected.value = id
  message.value = ''
  await nextTick()
  preview.value?.focus()
}
const period = ref('current')
const busy = ref('')
const message = ref('')
const error = ref('')
const current = computed(() => board.value?.reports.find(r => r.id === selected.value))
const time = (ms: number) => new Date(ms).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
const span = (r: Report) => r.start + ' 至 ' + r.end
const source = (r: Report) => (r.automatic ? '定时生成' : '手动生成') + ' · ' + (r.ai ? 'AI 摘要' : '模板摘要')
const scope = '按北京时间和创建日期统计，状态取自生成时。工单只含已转交企业的记录。'
function sections(r: Report) {
  const s = r.stats
  const rate = s.reached ? (100*s.clicks/s.reached).toFixed(1)+'%' : '暂无'
  return [
    ['本周摘要',r.summary],
    ['团队工单', '新增 '+(s.waiting+s.active+s.resolved)+' 单，待接单 '+s.waiting+' 单，处理中 '+s.active+' 单，已办结 '+s.resolved+' 单。'],
    ...(s.campaigns ? [['历史模拟活动','新增 '+s.campaigns+' 场，模拟完成 '+s.completed+' 场。触达 '+s.reached+' 人次，点击 '+s.clicks+' 人次，点击率 '+rate+'。']] : []),
    ['下周建议',r.action],
    ['统计口径',scope],
  ]
}
async function run(label: string, task: () => Promise<void>) {
  if (busy.value) return
  busy.value = label
  error.value = message.value = ''
  try { await task() }
  catch (e) { error.value = (e as Error).message }
  finally { busy.value = '' }
}
async function refresh() {
  board.value = await api<Board>('/weekly')
  if (!current.value) selected.value = board.value.reports[0]?.id || ''
}
onMounted(() => run('正在读取周报…',refresh))
async function generate() {
  const r = await api<Report>('/weekly','POST',{period:period.value})
  if (board.value) board.value.reports = [r,...board.value.reports].slice(0,30)
  await showReport(r.id)
  message.value = '已保存到团队周报，请核对摘要后再导出。'
}
async function toggle() {
  const enabled = !board.value?.next
  await api('/weekly/schedule','PUT',{enabled})
  await refresh()
  message.value = enabled ? '已开启团队周报定时生成。' : '已关闭定时生成，历史记录已保留。'
}
async function download(word: boolean) {
  const report = current.value
  if (!report) return
  const title = '运营周报'
  const subtitle = span(report)+'  |  '+source(report)+'  |  '+time(report.generated)+' 北京时间'
  const entries = sections(report)
  let blob: Blob
  if (word) {
    const { Document, Packer, Paragraph, TextRun } = await import('docx')
    const line = (text:string, size:number, bold=false, color='203649') => new Paragraph({
      spacing: { before:bold ? 220 : 50, after:80, line:350 },
      children:[new TextRun({text,bold,size,color,font:'Microsoft YaHei'})],
    })
    const doc = new Document({creator:'FlowMind', title, sections:[{children:[
      line(title,42,true), line(subtitle,18,false,'506772'),
      ...entries.flatMap(([heading,value])=>[line(heading,27,true,'007568'),line(value,22)]),
    ]}]})
    blob = await Packer.toBlob(doc)
  } else {
    const text = ['# '+title,subtitle,...entries.map(([k,v])=>'## '+k+'\n\n'+v)].join('\n\n')
    blob = new Blob([text],{type:'text/markdown;charset=utf-8'})
  }
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = title+'_'+report.start+'_'+report.end+(word?'.docx':'.md')
  link.click()
  window.setTimeout(()=>URL.revokeObjectURL(link.href),30000)
}
</script>

<template>
  <section class="weekly">
    <div class="row">
      <div><h1>自动化办公</h1><p>运营周报 · 汇总团队工单与处理进度</p></div>
      <button class="btn secondary" :disabled="!!busy" @click="run('正在刷新…',refresh)"><RefreshCw/>刷新</button>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="busy || message" role="status">{{ busy || message }}</p>
    <div v-if="board" class="columns">
      <div class="panel">
        <h2><CalendarDays/>生成周报</h2>
        <label>统计周期（北京时间）
          <select v-model="period" :disabled="!!busy">
            <option value="current">本周一至现在</option>
            <option value="previous">上周一至上周日</option>
          </select>
        </label>
        <button class="btn primary" :disabled="!!busy" @click="run('正在汇总数据并撰写周报…',generate)">
          <Sparkles/>生成周报
        </button>
        <div class="schedule">
          <h3>每周自动生成</h3>
          <p>每周一 09:00 生成上周报告，仅保存到本企业，不对外发送。</p>
          <p v-if="board.next">下次执行 · {{ time(board.next) }}</p>
          <button class="btn secondary" :disabled="!!busy" @click="run('正在保存设置…',toggle)">
            {{ board.next ? '关闭定时生成' : '开启定时生成' }}
          </button>
        </div>
        <h3>历史周报 · 最近 30 份</h3>
        <p v-if="!board.reports.length">还没有周报</p>
        <div v-else class="archive">
          <button v-for="r in board.reports" :key="r.id" :disabled="!!busy" :aria-pressed="selected===r.id"
            @click="showReport(r.id)">
            {{ span(r) }}<small>{{ time(r.generated) }} · {{ r.automatic ? '定时' : '手动' }}</small>
          </button>
        </div>
      </div>
      <article ref="preview" class="panel" tabindex="-1" aria-label="周报预览">
        <template v-if="current">
          <div class="row">
            <h2>运营周报</h2>
            <div class="downloads">
              <button class="btn secondary" :disabled="!!busy" @click="run('正在准备文档…',()=>download(false))">Markdown</button>
              <button class="btn primary" :disabled="!!busy" @click="run('正在准备文档…',()=>download(true))"><Download/>导出 Word</button>
            </div>
          </div>
          <p>{{ span(current) }} · {{ source(current) }}<br/>{{ time(current.generated) }} 北京时间</p>
          <div class="block" v-for="[heading,body] in sections(current)" :key="heading">
            <h3>{{ heading }}</h3><p>{{ body }}</p>
          </div>
        </template>
        <div v-else class="placeholder">
          <FileText :size="44"/><h2>周报预览</h2>
          <p>选择周期并生成周报，核对数据后可下载 Word 或 Markdown 文件。</p>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.weekly,.columns,.panel,.schedule,.archive,.placeholder {display:grid;gap:16px;grid-template-columns:minmax(0,1fr);min-width:0;align-content:start}
.columns {grid-template-columns:minmax(290px,1fr) minmax(0,2fr);align-items:start}
.panel {padding:clamp(16px,2vw,28px);overflow-wrap:anywhere}
.row,h2,.downloads {display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.row {justify-content:space-between}
h2 {font-size:19px}
h3 {font-size:15px}
p,small {color:var(--muted);line-height:1.8}
.error {color:#a02e2e}
button,select {min-height:44px}
button:disabled {opacity:.55;cursor:not-allowed}
select {display:block;width:100%;padding:8px;border:1px solid var(--line);border-radius:10px;background:white;font-size:16px;color:var(--ink);margin-top:6px}
.schedule,.block {border-top:1px solid var(--line);padding-top:16px}
.schedule {gap:9px;padding-bottom:16px;border-bottom:1px solid var(--line)}
.block p {margin-top:5px;color:var(--ink);font-size:15px}
.block:last-child p {font-size:13px;color:var(--muted)}
.archive {max-height:280px;overflow:auto;gap:8px;padding:3px}
.archive button {display:block;text-align:left;padding:10px;border-radius:10px;border:1px solid var(--line)}
.archive button[aria-pressed=true],.archive button:hover {background:var(--surf);color:var(--accent);border-color:var(--accent)}
small {display:block;font-size:12px}
.placeholder {justify-items:center;text-align:center;padding:60px 0;color:var(--accent)}
@media(max-width:950px){.columns{grid-template-columns:minmax(0,1fr)}.placeholder{padding:20px 0}}
</style>
