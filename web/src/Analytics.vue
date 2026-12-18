<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref } from 'vue'
import { ChartColumn, Database, Sparkles } from 'lucide-vue-next'
import { init, use, type ECharts } from 'echarts/core'
import { BarChart } from 'echarts/charts'
import { GridComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import { api } from './demo'

use([BarChart, GridComponent, SVGRenderer])
const examples = ['近 7 天工单状态分布', '各渠道点击率是多少？', '近 30 天客户分群效果', '营销活动审核状态']
const titles = { tickets: '工单状态分布', campaigns: '活动状态分布', channels: '各渠道模拟效果', segments: '各客群模拟效果' }
type Row = { label: string; count: number; reached: number; clicks: number }
type Report = {
  plan: { report: keyof typeof titles; mode: string; days: number }
  since: number; until: number; sql: string; rows: Row[]
}
const question = ref('')
const result = ref<Report>()
const error = ref('')
const loading = ref(false)
const plot = ref<HTMLDivElement>()
const performance = computed(() => ['channels','segments'].includes(result.value?.plan.report ?? ''))
const unit = computed(() => result.value?.plan.report === 'tickets' ? '单' : '场')
const time = (value: number) => new Date(value).toLocaleString('zh-CN', { hour12: false })
const rate = (r: Row) => r.reached ? (100*r.clicks/r.reached).toFixed(1)+'%' : '—'
const total = computed(() => result.value?.rows.reduce((sum,r) => ({
  label: '合计', count: sum.count+r.count, clicks: sum.clicks+r.clicks, reached: sum.reached+r.reached,
}), { label: '合计', count: 0, clicks: 0, reached: 0 })!)
let chart: ECharts | undefined
let resize: ResizeObserver | undefined
function clearChart() {
  resize?.disconnect()
  chart?.dispose()
  chart = undefined
}
onUnmounted(clearChart)
function draw(rows: Row[]) {
  if (!plot.value) return
  chart = init(plot.value, undefined, { renderer:'svg' })
  const ratios = performance.value
  chart.setOption({
    animation: false,
    grid: { left: 110, right: 62, top: 6, bottom: 6 },
    xAxis: { type:'value', show:false, max:ratios ? 100 : undefined },
    yAxis: { type:'category', inverse:true, data:rows.map(r=>r.label), axisTick:{show:false},
      axisLine:{show:false}, axisLabel:{color:'#284452',interval:0} },
    series: [{ type:'bar', barWidth:18, showBackground:true, backgroundStyle:{color:'#eef5f5',borderRadius:5},
      itemStyle:{color:'#007c73',borderRadius:5},
      data:rows.map(r=>ratios ? (r.reached ? 100*r.clicks/r.reached : 0) : r.count),
      label:{show:true, position:'right', color:'#193848', formatter:({dataIndex:i}:{dataIndex:number}) =>
        ratios ? rate(rows[i]) : rows[i].count+unit.value} }],
  })
  resize = new ResizeObserver(() => chart?.resize())
  resize.observe(plot.value)
}
async function ask(text: string) {
  if (!text.trim() || loading.value) return
  clearChart()
  result.value = undefined
  question.value = text
  error.value = ''
  loading.value = true
  try {
    const data = await api<Report>('/analytics','POST',{question:text})
    result.value = data
    await nextTick()
    if (data.rows.length) draw(data.rows)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <section class="analysis">
    <div><h1>数据分析</h1><p>仅查询本企业的团队工单与营销活动 · 支持近 7 天、近 30 天或全部时间</p></div>
    <div class="panel">
      <form @submit.prevent="ask(question)">
        <input v-model="question" :disabled="loading" aria-label="分析问题" required maxlength="200"
          placeholder="例如，近 7 天工单状态分布" />
        <button class="btn primary" :disabled="loading || !question.trim()"><Sparkles />开始分析</button>
      </form>
      <div class="examples">
        <button v-for="q in examples" :key="q" :disabled="loading" @click="ask(q)">{{ q }}</button>
      </div>
      <p v-if="loading" role="status">正在识别问题并核对数据…</p>
      <p v-if="error" role="alert" class="error">{{ error }}</p>
    </div>
    <div class="panel" v-if="result">
      <h2><ChartColumn />{{ titles[result.plan.report] }}</h2>
      <p>{{ result.plan.mode === 'model' ? 'AI 识别' : '规则识别' }} · 按创建时间统计 ·
        {{ result.since ? time(result.since)+' 至 ' : '全部时间，截至 ' }}{{ time(result.until) }}</p>
      <p v-if="!result.rows.length" role="status">所选范围暂无{{ performance ? '已完成的营销活动' : '数据' }}。可以换个时间范围再试。</p>
      <template v-else>
        <strong role="status">共 {{ total.count }} {{ unit }}
          <template v-if="performance"> · 触达 {{ total.reached }} 人次 · 点击 {{ total.clicks }} 人次 · 总点击率 {{ rate(total) }}</template>
        </strong>
        <p>{{ performance ? '模拟点击率' : '数量' }}</p>
        <div ref="plot" aria-hidden="true" :style="{height: result.rows.length*52+12+'px'}"></div>
        <table :aria-label="titles[result.plan.report]">
          <thead><tr><th scope="col">分组</th><th scope="col">数量</th>
            <template v-if="performance"><th scope="col">触达</th><th scope="col">点击</th><th scope="col">点击率</th></template>
          </tr></thead>
          <tbody><tr v-for="r in result.rows" :key="r.label">
            <th scope="row">{{ r.label }}</th><td>{{ r.count }}</td>
            <template v-if="performance"><td>{{ r.reached }}</td><td>{{ r.clicks }}</td><td>{{ rate(r) }}</td></template>
          </tr></tbody>
        </table>
      </template>
      <p v-if="performance">仅统计模拟完成的活动。点击率 = 点击人次 ÷ 触达人次，未触达时显示「—」。同一客户可能参与多场活动。</p>
      <p v-else-if="result.plan.report === 'tickets'">仅包含已转交企业的工单，按当前状态统计。</p>
      <details><summary><Database :size="16" /> 核对只读 SQL</summary>
        <pre>{{ result.sql }}</pre>
        <p>参数依次为当前企业、起始时间（{{ result.since }}）、结束时间（{{ result.until }}）。时间使用毫秒时间戳。</p>
      </details>
    </div>
  </section>
</template>

<style scoped>
.analysis,.analysis .panel {display:grid;grid-template-columns:minmax(0,1fr);gap:16px;min-width:0}
.analysis .panel {padding:clamp(16px,2vw,26px)}
form,h2,.examples {display:flex;align-items:center;gap:10px;flex-wrap:wrap}
h2 {font-size:19px}
input {flex:1;min-width:0;border:1px solid var(--line);border-radius:11px;padding:12px;font-size:16px;color:var(--ink)}
button,summary {min-height:44px;cursor:pointer}
.examples button {padding:8px 12px;background:var(--surf);color:var(--accent);border-radius:11px;border:1px solid var(--line)}
.examples button:hover {border-color:var(--accent)}
p {font-size:14px;color:var(--muted);line-height:1.7}
p.error {color:#a02e2e}
strong {font-size:17px}
table {width:100%;min-width:0;border-collapse:collapse;table-layout:fixed;font-variant-numeric:tabular-nums}
.analysis tr > :is(td,th) {display:table-cell;width:auto;padding:12px 2px;text-align:right;overflow-wrap:anywhere;border-bottom:1px solid var(--line);white-space:normal;color:var(--ink)}
.analysis tr > :first-child {text-align:left;width:28%}
.analysis tr > :last-child {width:22%}
.analysis tr > :last-child:nth-child(2) {width:50%}
summary {color:var(--accent);line-height:44px}
pre {white-space:pre-wrap;overflow-wrap:anywhere;background:var(--surf);padding:14px}
@media(max-width:600px){form{display:grid;grid-template-columns:minmax(0,1fr)}.analysis table{font-size:12px}.examples{gap:6px}}
</style>
