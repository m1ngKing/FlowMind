// Node 22+. Run only against a disposable local test workspace. Uses the public HTTP API.
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { setTimeout as delay } from 'node:timers/promises'
const origin = process.argv[2] || 'http://127.0.0.1:15173'
if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(origin)) throw Error('Expected a local test port')
async function account(owner) {
  const cookies = new Map()
  let token = ''
  async function api(path, method = 'GET', body, status = 200) {
    const upload = body instanceof FormData
    const res = await fetch(origin+'/api'+path, {
      method,redirect:'error',signal:AbortSignal.timeout(130000),
      headers:{ Cookie:[...cookies.values()].join('; '), ...(upload?{}:{'Content-Type':'application/json'}),'X-XSRF-TOKEN':token },
      body:upload ? body : JSON.stringify(body)
    })
    for (const cookie of res.headers.getSetCookie()) cookies.set(cookie.split('=')[0],cookie.split(';')[0])
    assert.equal(res.status,status,method+' '+path+' returned '+res.status)
    const text = await res.text()
    return text ? JSON.parse(text) : null
  }
  token = (await api('/auth/session')).csrf
  const email = randomUUID()+'@example.invalid'
  const invite = owner ? (await owner('/team/invites','POST',{email,role:'EDITOR'})).code : null
  await api('/auth/register','POST',{email,password:randomUUID(),name:owner?'申请人':'值班客服',organization:'部署验收',invite})
  return api
}
const desk = await account()
const buyer = await account(desk)
const threadId = randomUUID()
async function ask(message,thread = threadId) {
  return (await buyer('/runs','POST',{appId:'support',threadId:thread,message})).answer
}
const policy = await ask('收到商品后多久可以退货？')
assert.match(policy.source,/退货/)
if (process.env.FLOWMIND_CONTENT_GGUF) {
  assert.equal((await buyer('/runs/model')).location,'loopback')
  assert.equal(policy.mode,'model')
  const chat = await buyer('/runs','POST',{appId:'chat',threadId:randomUUID(),message:'请用中文打个招呼'})
  assert.equal(chat.answer.mode,'model')
  assert.ok(chat.answer.reply.trim())
  console.log('OK: local GGUF responded to both support and chat')
}
assert.match((await ask('查物流')).reply,/订单号/)
const [order] = await buyer('/orders/examples','POST')
assert.match((await ask(order.number)).reply,/运单/)
const draft = await buyer('/runs','POST',{appId:'support',threadId,message:'我要申请售后'})
assert.equal(draft.answer.action.number,order.number)
const confirm = () => buyer('/tickets/'+draft.id+'/confirm','POST',{confirmed:true,share:true,reason:'验收用示例'})
const [ticket,again] = await Promise.all([confirm(),confirm()])
assert.equal(ticket.number,again.number)
assert.equal((await ask('会员生日礼品有哪些？',randomUUID())).action.tool,'handoff')
assert.match((await ask('申请售后需要哪些材料？',randomUUID())).reply,/材料清单/)
assert.equal((await desk('/desk/tickets')).length,1)
await buyer('/desk/tickets','GET',undefined,403)
const path = '/desk/tickets/'+ticket.number
await desk(path+'/claim','POST')
await desk(path+'/resolve','POST',{reply:'验收回复'})
assert.equal((await buyer('/tickets'))[0].reply,'验收回复')
console.log('OK: policy, order, MCP, fallback, confirmation, claim and reply')
const inbox = '/notifications/tickets'
for(let i=0;i<90;i++){
  if ((await buyer(inbox)).length) break
  await delay(1000)
}
assert.deepEqual((await buyer(inbox)).map(row=>row.number),[ticket.number])
assert.equal((await desk(inbox)).length,0)
await buyer(inbox+'/'+ticket.number+'/read','PUT')
assert.equal((await buyer(inbox)).length,0)
console.log('OK: requester received one notification and marked it read')

const brief = { product:'旅行杯', facts:'容量 350 毫升，杯身为不锈钢。', tone:'自然亲切', channels:['小红书','商品详情页'] }
const {mode} = await buyer('/content/mode')
assert.ok(['model','local'].includes(mode))
await buyer('/content','POST',{...brief,channels:['小红书','小红书']},400)
assert.deepEqual(await buyer('/content'),[])
const copy = await buyer('/content','POST',brief)
assert.ok(mode==='model' ? ['model','mixed','filtered'].includes(copy.mode) : copy.mode==='local')
assert.deepEqual(copy.items.map(item=>item.channel),brief.channels)
assert.ok(copy.items.every(item=>item.title && item.body.includes(brief.facts)))
assert.deepEqual((await buyer('/content')).map(row=>row.id),[copy.id])
const copyPath = '/content/'+copy.id
const edit = {revision:copy.revision,items:copy.items}
edit.items[0].title = '修改后的标题'
assert.deepEqual(await desk('/content'),[])
await desk(copyPath,'GET',undefined,404)
await desk(copyPath,'PUT',edit,404)
assert.equal((await buyer(copyPath,'PUT',edit)).revision,2)
await buyer(copyPath,'PUT',edit,409)
assert.deepEqual((await buyer(copyPath)).items,edit.items)
console.log('OK: content ('+copy.mode+'), original facts, draft isolation, editing and stale revision rejection')

const campaign = { draft:copy.id,revision:2,channel:brief.channels[0],segment:'全部订阅者' }
await desk('/campaigns','POST',campaign,404)
await buyer('/campaigns','POST',{...campaign,revision:1},409)
const rejected = await buyer('/campaigns','POST',campaign)
const review = id => '/campaigns/'+id+'/review'
await buyer(review(rejected.id),'POST',{approve:true},403)
await desk(review(rejected.id),'POST',{approve:false})
await desk(review(rejected.id),'POST',{approve:true},409)
const scheduled = Date.now()+4500
const submitted = await buyer('/campaigns','POST',{...campaign,scheduled})
await desk(review(submitted.id),'POST',{approve:true})
const results = async () => (await buyer('/campaigns')).campaigns
for(let i=0;i<25;i++){
  const start = Date.now()
  const rows = await results()
  const row = rows.find(c=>c.id===submitted.id)
  if(start<scheduled && Date.now()<scheduled) assert.equal(row.state,'READY')
  if(row.state==='DONE') break
  await delay(1000)
}
const activities = await results()
assert.equal(activities.find(c=>c.id===rejected.id).state,'REJECTED')
const completed = activities.find(c=>c.id===submitted.id)
assert.equal(completed.state,'DONE')
assert.equal(completed.title,edit.items[0].title)
assert.equal(completed.audience,54)
assert.ok(completed.clicks<=completed.reached && completed.reached<=completed.audience)
console.log('OK: campaign review permissions, rejection, scheduling, opt-outs and simulated metrics')

const report = question => desk('/analytics','POST',{question})
await buyer('/analytics','POST',{question:'工单状态'},403)
await desk('/analytics','POST',{question:'今天的销售额'},400)
const counts = await report('近 7 天工单状态分布')
assert.equal(counts.plan.days,7)
assert.deepEqual(counts.rows.map(row=>[row.label,row.count]),[['已办结',1]])
const totals = await report('营销活动审核状态')
assert.deepEqual(totals.rows.map(r=>r.label).sort(),['已驳回','模拟完成'].sort())
const channels = await report('各渠道点击率是多少？')
const segments = await report('近 30 天客户分群效果')
assert.equal(segments.plan.days,30)
for (const [data,label] of [[channels,completed.channel],[segments,completed.segment]]) {
  assert.deepEqual(data.rows,[{label,count:1,reached:completed.reached,clicks:completed.clicks}])
  assert.match(data.sql,/org_id=\?/)
}
console.log('OK: verified four analytics reports, access and range', [counts,totals,channels,segments].map(d=>d.plan.mode))

await buyer('/weekly','GET',undefined,403)
await buyer('/weekly/schedule','PUT',{enabled:true},403)
assert.deepEqual(await desk('/weekly'),{next:null,reports:[]})
await desk('/weekly','POST',{period:'unknown'},400)
const weekly = await desk('/weekly','POST',{period:'current'})
assert.deepEqual(weekly.stats,{waiting:0,active:0,resolved:1,campaigns:2,completed:1,
  reached:completed.reached,clicks:completed.clicks})
assert.ok(weekly.summary && weekly.action)
assert.deepEqual((await desk('/weekly')).reports,[weekly])
await desk('/weekly/schedule','PUT',{enabled:true})
assert.ok((await desk('/weekly')).next>Date.now())
await desk('/weekly/schedule','PUT',{enabled:false})
assert.equal((await desk('/weekly')).next,null)
console.log('OK: weekly totals, role checks, archive and schedule. AI summary:',weekly.ai)

const task = {source:'current',focus:'marketing'}
await buyer('/collaborations','GET',undefined,403)
await buyer('/collaborations','POST',task,403)
await desk('/collaborations','POST',{...task,source:'unknown'},400)
const teamPlan = await desk('/collaborations','POST',task)
assert.deepEqual(teamPlan.input.stats,weekly.stats)
const {steps,approved} = teamPlan.result
assert.equal(steps[0].role,'analyst')
assert.match(steps[0].output,/模拟营销/)
assert.ok([3,5,7].includes(steps.length))
for(let i=1;i<steps.length;i+=2){
  assert.equal(steps[i].role,'writer')
  assert.equal(steps[i+1].role,'reviewer')
  assert.equal(steps[i+1].decision,i+2===steps.length && approved?'approve':'revise')
}
if(!approved) assert.equal(steps.length,7)
assert.deepEqual(await desk('/collaborations'),[teamPlan])
console.log('OK: collaboration permissions, evidence, review and history', steps.map(s=>s.mode), approved)

if (process.env.FLOWMIND_RAG_RECOVER==='true') {
  const upload = new FormData()
  const handbook = readFileSync(new URL('../web/src/售后服务手册（演示）.md',import.meta.url))
  upload.append('file',new Blob([handbook]),'handbook.md')
  const file = await desk('/knowledge/files','POST',upload)
  const query = {text:'退货时赠品要一起退吗？'}
  const {rankings,size} = await buyer('/knowledge/compare','POST',query)
  assert.equal(size,8)
  assert.deepEqual(rankings.baseline,[])
  assert.equal(rankings.cascade[0].evidence.part,1)
  assert.deepEqual(await buyer('/knowledge/search','POST',query),rankings.cascade.map(hit=>hit.evidence))
  assert.deepEqual(await buyer('/knowledge/search','POST',{text:'天气预报怎么看？'}),[])
  const other = await account()
  await other('/knowledge/compare','POST',query,400)
  await desk('/knowledge/files/'+file.id,'DELETE')
  assert.deepEqual(await buyer('/knowledge/search','POST',query),[])
  console.log('OK: retrieval comparison, reranking, abstention, tenant isolation and index removal')
}
