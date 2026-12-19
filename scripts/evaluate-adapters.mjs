// Use a new local workspace. Score the public test fixtures after actual pgvector retrieval.
import { account } from './test-account.mjs'
import assert from 'node:assert/strict'
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { randomUUID } from 'node:crypto'

const api = await account()
const modes = ['base','lora','nf4','qlora']
assert.deepEqual((await api('/knowledge/models')).modes, modes, 'Start the local model service and reload Compose')
const rows = readFileSync(new URL('../training/sft/cases.tsv', import.meta.url),'utf8')
  .trim().split(/\r?\n/).map(line=>line.split('\t')).filter(([split])=>split==='test')
assert.equal(rows.length,8)
const files = []
const details = []
try {
  for(const [,first,second] of rows) {
    const upload = new FormData()
    upload.append('file',new Blob([first+second]),'policy-'+(files.length+1)+'.txt')
    const file = await api('/knowledge/files','POST',upload)
    files.push(file.id)
  }
  for(const [,first,second,gold,positive,negative] of rows) {
    for(const text of [positive,negative]) {
      const {evidence,predictions} = await api('/knowledge/answers','POST',{text})
      assert.deepEqual(predictions.map(p=>p.mode), evidence.length ? modes : [])
      for(const p of predictions) if(p.status==='quoted') assert.ok(evidence[p.citation-1].body.includes(p.output))
      const expected = text===positive ? [first,second][Number(gold)-1] : null
      details.push({text,expected,documents:evidence.map(e=>e.filename),predictions})
      console.log(text,evidence.length,predictions.map(p=>p.status).join(','))
    }
  }
  const summary = {}
  for(const mode of modes) {
    const served = details.map(r=>r.predictions.find(p=>p.mode===mode))
    const latency = served.filter(Boolean).map(p=>p.ms).sort((a,b)=>a-b)
    const quotes = served.map(p=>p?.status==='quoted' ? p.output : null)
    const count = fn=>details.filter(fn).length
    summary[mode] = {
      inferred:latency.length,
      skipped:details.length-latency.length,
      exact:count((r,i)=>r.expected && quotes[i]===r.expected),
      falseRefusals:count((r,i)=>r.expected && !quotes[i]),
      wrongQuotes:count((r,i)=>r.expected && quotes[i] && quotes[i]!==r.expected),
      refused:count((r,i)=>!r.expected && !quotes[i]),
      unsupported:count((r,i)=>!r.expected && quotes[i]),
      unverified:served.filter(p=>p?.status==='unverified').length,
      p50ms:latency[Math.ceil(latency.length/2)-1] ?? null
    }
  }
  assert.ok(summary.base.inferred>0)
  const dir = new URL('../.local/',import.meta.url)
  mkdirSync(dir,{recursive:true})
  writeFileSync(new URL('evaluation15.json',dir),JSON.stringify({summary,details},null,2)+'\n')
  console.table(summary)
  const run = async (documentModel,message)=>api('/runs','POST',{appId:'support',message,documentModel,threadId:randomUUID()})
  for(const mode of ['lora','qlora']){
    const row = details.find(r=>r.expected && r.predictions.some(p=>p.mode===mode && p.output===r.expected))
    assert.ok(row)
    const {answer}=await run(mode,row.text)
    assert.equal(answer.mode,mode)
    assert.equal(answer.reply,row.expected)
    assert.ok(answer.evidence[0].body.includes(answer.reply))
  }
  const other = await account()
  assert.deepEqual((await other('/knowledge/answers','POST',{text:rows[0][4]})).evidence,[])
  await api('/runs','POST',{appId:'support',message:'test',documentModel:'unknown'},400)
} finally {
  for(const id of files) await api('/knowledge/files/'+id,'DELETE')
}
assert.deepEqual((await api('/knowledge/answers','POST',{text:rows[0][4]})).predictions,[])
console.log('OK: paired inference, support, tenant isolation, invalid selection and removal')
