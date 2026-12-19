<script setup lang="ts">
import { computed, ref } from 'vue'
import data from './evaluation16.json'
import { Activity, ChevronRight } from 'lucide-vue-next'

const names = {base:'BF16 原模型',lora:'LoRA',nf4:'NF4 原模型',qlora:'QLoRA'}
type Mode = keyof typeof names
const modes = Object.keys(names) as Mode[]
type Prediction = { mode:string; output:string; status:string; flags:string[]; faith:number|null; relevance:number|null;
  relevanceTrace?:{question:string}[]; faithTrace?:{statements:unknown[]}[] }
type Row = {text:string; expected:string|null; contexts:string[]; precision:number|null; recall:number|null; predictions:Prediction[];
  precisionTrace?:{reason:string;verdict:number}[]}
const rows:Row[] = data.details
const picked = ref<Mode>('lora')
const filter = ref('all')
const prediction = (row:Row) => row.predictions.find(p => p.mode===picked.value)
const visible = computed(()=>rows.filter(row=>{
  const p=prediction(row)
  if (filter.value==='risk') return !!p?.flags.length
  if (filter.value==='miss') return !p
  if (filter.value==='refused') return p?.status==='refused'
  return true
}))
const format = (v:number|null) => v==null ? '—' : v.toFixed(3)
function statements(row:Row) {
  return (prediction(row)?.faithTrace?.[1]?.statements ?? []) as {statement:string; reason:string; verdict:number}[]
}
const metrics = computed(()=>{
  const s=data.summary, current=s.modes[picked.value]
  return [
    ['忠实度',current.faith,'回答中的陈述有多少得到原文支持'],
    ['回答相关性',current.relevance,'从回答反推问题，再与原问题比较'],
    ['上下文精确率',s.precision,'有用片段是否排在前面'],
    ['上下文召回率',s.recall,'标准答案的要点能否从片段中找到'],
  ] as const
})
function choose(mode:Mode) {
  picked.value=mode
  filter.value='all'
}
function verdict(row:Row) {
  const p=prediction(row)
  if (!p) return '无命中'
  if (p.status==='refused') return row.expected ? '误拒' : '主动拒答'
  if (p.flags.length) return '需核查'
  return p.status==='quoted' ? '匹配原句' : '已拦截'
}
</script>
<template>
  <section class="evaluation" aria-label="RAGAS 评测看板">
    <div class="eval-intro">
      <h3><Activity :size="19" /> 回答质量与幻觉风险</h3>
      <span>离线样例 · RAGAS {{ data.ragas }}</span>
    </div>
    <p>第 15 阶段的 {{ data.summary.questions }} 道模拟题中，{{ data.summary.retrieved }} 道命中文档。此报告与当前企业数据无关。</p>
    <div class="choices" role="group" aria-label="选择评测模型">
      <button v-for="m in modes" :key="m" :aria-pressed="picked===m" @click="choose(m)">{{ names[m] }}</button>
    </div>
    <div class="metrics">
      <div v-for="[label,stat,help] in metrics" :key="label">
        <strong>{{ label }}</strong>
        <div class="value">{{ format(stat.value) }} <small>{{ stat.n }} 题</small></div>
        <div class="bar"><i :style="{width:Math.max(0,Math.min(1,stat.value??0))*100+'%'}"></i></div>
        <small>{{ help }}</small>
      </div>
    </div>
    <p>前两项按非拒答的模型原始输出计分。后两项共用有标准答案的 8 题，检索为空记 0。裁判为本机千问 1.5B。</p>
    <div class="status-line" role="status">
      <strong>{{ names[picked] }}</strong>
      <span>精确回答 {{ data.summary.modes[picked].exact }}/8</span>
      <span>原始输出需核查 {{ data.summary.modes[picked].risks }} 条</span>
      <span>其中通过原句核对 {{ data.summary.modes[picked].passed_risks }} 条</span>
    </div>
    <div class="drill">
      <strong>逐题核对 · {{ visible.length }} 条</strong>
      <select v-model="filter" aria-label="筛选评测结果">
        <option value="all">全部结果</option><option value="risk">需核查</option>
        <option value="miss">无命中</option><option value="refused">模型拒答</option>
      </select>
    </div>
    <p v-if="!visible.length">当前筛选没有记录。裁判也可能漏报，请结合原文判断。</p>
    <div v-else class="records" tabindex="0" aria-label="逐题评测列表">
      <details v-for="row in visible" :key="picked+row.text">
        <summary><ChevronRight :size="15" /><span>{{ row.text }}</span><b>{{ verdict(row) }}</b></summary>
        <div class="eval-body">
          <p><strong>检索原文</strong> {{ row.contexts.join(' ｜ ') || '无命中，未调用模型' }}</p>
          <p><strong>标准答案</strong> {{ row.expected || '材料不足，应拒答' }}</p>
          <p v-if="row.expected">上下文精确率 {{ format(row.precision) }} · 上下文召回率 {{ format(row.recall) }}</p>
          <p v-for="(check,i) in row.precisionTrace" :key="'context'+i">
            片段 {{ i+1 }} · 裁判认为{{ check.verdict?'有用':'无用' }} · {{ check.reason }}
            <strong v-if="!check.verdict && row.expected && row.contexts[i]?.includes(row.expected)">原文包含标准答案，请复核裁判</strong>
          </p>
          <template v-if="prediction(row)">
            <p><strong>模型原答</strong> {{ prediction(row)?.output || '空输出' }}</p>
            <p v-if="prediction(row)?.flags.length" class="eval-warning">{{ prediction(row)?.flags.join(' · ') }}</p>
            <p>忠实度 {{ format(prediction(row)?.faith??null) }} · 回答相关性 {{ format(prediction(row)?.relevance??null) }}</p>
            <p v-if="prediction(row)?.relevanceTrace?.[0]">裁判反推问题 · {{ prediction(row)?.relevanceTrace?.[0]?.question }}</p>
            <p v-for="(s,i) in statements(row)" :key="i">裁判{{ s.verdict?'认可':'质疑' }}「{{ s.statement }}」 · {{ s.reason }}</p>
            <p>{{ prediction(row)?.status==='quoted'?'通过原句核对，仅代表文字匹配':prediction(row)?.status==='refused'?'模型主动拒答':'不符合原句要求，已拦截' }}</p>
          </template>
        </div>
      </details>
    </div>
    <p>数字未在原文出现、无答案题仍作答、裁判发现无依据陈述，均标记为需核查。标记不等于确认幻觉。</p>
  </section>
</template>
<style scoped>
.evaluation {margin:20px 0 28px;line-height:1.65;overflow-wrap:anywhere}
.eval-intro,.eval-intro h3,.choices,.status-line,.drill,summary {display:flex;align-items:center;gap:10px}
.eval-intro,.choices,.status-line,.drill {flex-wrap:wrap}
.eval-intro,.drill {justify-content:space-between}
.eval-intro h3 {margin:0;font-size:18px}
.eval-intro span,.choices button[aria-pressed=true] {background:var(--tint);color:var(--accent)}
.eval-intro span {padding:4px 10px;border-radius:10px;font-size:13px}
p,small {color:var(--muted);font-size:13px}
p {margin:8px 0}
.choices {margin:16px 0}
.choices button,.drill select {min-height:44px;padding:8px 14px;border:1px solid var(--line);border-radius:12px}
.choices button[aria-pressed=true] {border-color:var(--accent);font-weight:650}
.metrics {display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}
.metrics>div {border:1px solid var(--line);border-radius:16px;padding:16px}
.value {font-size:25px;font-weight:650;font-variant-numeric:tabular-nums}
.bar {height:6px;margin:6px 0 10px;background:var(--line);border-radius:9px}
.bar i {display:block;height:100%;background:var(--accent);border-radius:9px}
.status-line {padding:14px;background:var(--surf);border-radius:12px;column-gap:22px}
.drill {margin:14px 0 8px}
.records {max-height:390px;overflow:auto;overscroll-behavior:contain}
details {border-top:1px solid var(--line)}
summary {min-height:48px;padding:8px 4px;cursor:pointer}
summary svg,summary b {flex-shrink:0}
summary b {margin-left:auto;color:var(--accent);font-size:13px}
details[open] svg {transform:rotate(90deg)}
.eval-body {padding:4px 16px;background:var(--surf);border-radius:12px}
.eval-body strong {margin-right:8px}
.eval-warning {font-weight:650;color:var(--accent);padding:8px 12px;background:var(--tint);border-radius:8px}
@media(max-width:1050px){.metrics{grid-template-columns:1fr 1fr}}
@media(max-width:540px){.metrics>div{padding:10px}.choices{display:grid;grid-template-columns:1fr 1fr}.value{font-size:20px}}
</style>
