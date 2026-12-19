<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { ArrowUpRight, Inbox, MailCheck, ShieldCheck, RefreshCw, Send, Zap, Search, Mail } from 'lucide-vue-next'
import { api } from './demo'
import { user } from './session'

type Letter = {
  id:string; sender:string; subject:string; body:string; received:number; complete:boolean
  category:string; reason:string; blocked:string; state:string; draft:string
}
type Box = {
  address:string; messages:Letter[]; synced:number; notice:string
  rule:{enabled:boolean; sender:string; template:string}
}
const props=defineProps<{ suggested:string }>()
const address=ref(props.suggested || (user.value?.email.endsWith('@gmail.com') ? user.value.email : ''))
const secret=ref('')
const oauth=ref(false), clientId=ref('')
const origin=location.origin
let popup:Window|null=null
function authorize(){
  if(!/^[a-z0-9-]+[.]apps[.]googleusercontent[.]com$/i.test(clientId.value)){
    error.value='请填写 Google Web 客户端 ID'
    return
  }
  error.value=''
  popup?.close()
  popup=window.open('/google-mail.html#'+clientId.value,'_blank','popup,width=520,height=560')
  if(!popup)error.value='请允许此站点打开授权窗口'
}
function granted(event:MessageEvent){
  if(!popup || event.origin!==origin || event.source!==popup || event.data?.type!=='flowmind-gmail')return
  popup=null
  if(oauth.value && !box.value?.address) void request('/google','POST',{address:address.value,token:event.data.token})
}
const box=ref<Box>()
const error=ref(''), busy=ref(false), loading=ref(true)
const tab=ref('全部'), query=ref(''), selected=ref(''), draft=ref('')
const settings=ref(false), sender=ref(''), template=ref('')
const tabs=['全部','高优先级','普通','疑似垃圾']
const rows=computed(()=>box.value?.messages.filter(item=>
  (tab.value==='全部'||item.category===tab.value) &&
  (item.subject+' '+item.sender+' '+item.body).toLowerCase().includes(query.value.trim().toLowerCase())
) || [])
const current=computed(()=>rows.value.find(item=>item.id===selected.value) || rows.value[0])
watch(()=>current.value?.id,()=>{draft.value=current.value?.draft || ''})
const time=(ms:number)=>ms ? new Date(ms).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'}) : ''
async function request(path='',method='GET',data?:unknown) {
  if(busy.value)return
  busy.value=true
  error.value=''
  try {
    const result=await api<Box>('/mail'+path,method,data)
    box.value=result
    if(path==='/rule')settings.value=false
    if(!result?.address) {
      settings.value=false
      tab.value='全部'
      query.value=sender.value=template.value=selected.value=''
    }
  } catch(e) {
    error.value=(e as Error).message
    if(error.value.includes('过期'))box.value=undefined
  } finally {
    busy.value=false
    loading.value=false
  }
}
function connect(){
  void request('/connect','POST',{address:address.value.trim(),password:secret.value})
  secret.value=''
}
function editRule(){
  sender.value=box.value!.rule.sender
  template.value=box.value!.rule.template
  settings.value=!settings.value
}
function enable(){
  if(window.confirm('启用后，每次同步最多向 '+sender.value+' 自动发送一封下方模板回复。确认启用？'))
    void request('/rule','PUT',{enabled:true,sender:sender.value,template:template.value})
}
function send(){
  const item=current.value
  if(item && window.confirm('将通过 Gmail 发送给 '+item.sender+'。确认发送？'))
    void request('/reply','POST',{id:item.id,text:draft.value})
}
let timer:number
onMounted(()=>{
  window.addEventListener("message",granted)
  void request()
  timer=window.setInterval(()=>{
    if(box.value?.rule.enabled && !document.hidden && !error.value && !settings.value)
      void request('/sync','POST')
  },60000)
})
onBeforeUnmount(()=>{
  window.removeEventListener('message',granted)
  popup?.close()
  clearInterval(timer)
})
</script>

<template>
  <section class="mailbox">
    <p v-if="error" role="alert" class="error panel">{{error}}</p>
    <p v-if="loading">正在检查邮箱连接…</p>
    <div v-else-if="!box?.address" class="connect panel">
      <div class="intro">
        <span class="emblem"><Inbox :size="28"/></span>
        <h2>让重要邮件先被看见</h2>
        <p>只读同步 Gmail 收件箱最近 20 封邮件，按主题和正文标注优先级。不会更改已读状态、移动或删除原邮件。</p>
        <div class="tags"><span v-for="label in tabs.slice(1)" :key="label" :data-kind="label">{{label}}</span></div>
        <div class="benefit"><ShieldCheck/>邮件仅在本机服务内处理，不提交给大模型。</div>
        <div class="benefit"><Zap/>自动回复默认关闭，可单独指定发件人。</div>
      </div>
      <form @submit.prevent="oauth ? authorize() : connect()">
        <h2>连接 Gmail</h2>
        <div class="filters">
          <button type="button" :aria-pressed="!oauth" @click="oauth=false">应用专用密码</button>
          <button type="button" :aria-pressed="oauth" @click="oauth=true;secret=''">Google 授权</button>
        </div>
        <label>邮箱地址<input type="email" v-model.trim="address" required autocomplete="off" placeholder="name@gmail.com" maxlength="128" /></label>
        <template v-if="oauth">
          <label>Web 客户端 ID<input v-model.trim="clientId" required placeholder="…apps.googleusercontent.com"/></label>
          <small>在 Google Cloud 启用 Gmail API，将 {{origin}} 加入已授权的 JavaScript 来源。无需填写客户端密钥。</small>
          <a target="_blank" rel="noopener noreferrer" href="https://console.cloud.google.com/auth/clients">管理 OAuth 客户端 <ArrowUpRight :size="15"/></a>
        </template>
        <template v-else>
        <label>Google 应用专用密码<input type="password" v-model="secret" autocomplete="new-password" required maxlength="32" placeholder="16 位应用专用密码" /></label>
        <a href="https://myaccount.google.com/apppasswords" target="_blank" rel="noopener noreferrer">开启两步验证后创建应用专用密码 <ArrowUpRight :size="15"/></a>
        </template>
        <button class="btn primary" :disabled="busy"><MailCheck/>{{busy?'正在验证收发服务…':oauth?'授权并同步':'连接并同步'}}</button>
        <small>请勿填写 Google 登录密码。连接凭据与来信仅暂存于当前登录会话，断开或连续 30 分钟未同步后失效。</small>
      </form>
    </div>
    <template v-else>
      <div class="toolbar">
        <div><b>{{box.address}}</b><small>同步于 {{time(box.synced)}} · 最近 20 封</small></div>
        <button class="btn secondary" :disabled="busy" @click="request('/sync','POST')"><RefreshCw/>{{busy?'处理中':'同步邮件'}}</button>
        <button class="btn secondary" :disabled="busy" @click="editRule"><Zap/>自动回复 · {{box.rule.enabled?'已开启':'关闭'}}</button>
        <button class="link" :disabled="busy" @click="request('','DELETE')">断开邮箱</button>
      </div>
      <p v-if="box.notice" role="status">{{box.notice}}</p>
      <p v-if="box.rule.enabled">仅向 {{box.rule.sender}} 回复。此页在前台时每分钟同步一次，手动同步也会触发。离开后暂停定时同步。</p>
      <form class="rule panel" v-if="settings" @submit.prevent="enable">
        <p>仅处理启用后新收到、通过域名验证且直接发给你的独立邮件。跳过群发、自动通知、正文不完整和疑似垃圾邮件。每次同步最多回复一封，其他来信由你处理。</p>
        <label>仅允许此发件人<input type="email" required v-model.trim="sender" placeholder="contact@example.com"/></label>
        <label>自动回复内容<textarea required v-model.trim="template" rows="3" maxlength="500"/></label>
        <button class="btn primary" :disabled="busy">确认并开启</button>
        <button v-if="box.rule.enabled" :disabled="busy" type="button" class="btn secondary" @click="request('/rule','PUT',{enabled:false})">关闭自动回复</button>
      </form>
      <div class="inbox panel">
        <section class="letters">
          <label class="find"><Search :size="17"/><input v-model="query" type="search" aria-label="搜索邮件" placeholder="搜索主题、发件人或正文"/></label>
          <div class="filters"><button v-for="label in tabs" :key="label" :aria-pressed="tab===label" @click="tab=label">{{label}}</button></div>
          <button v-for="item in rows" :key="item.id" class="letter" :aria-current="item.id===current?.id" @click="selected=item.id">
            <small>{{item.sender || '发件人不明'}}</small>
            <b>{{item.subject || '无主题'}}</b>
            <div><span :data-kind="item.category">{{item.category}}</span><small>{{time(item.received)}}</small></div>
          </button>
          <p v-if="!rows.length">暂无匹配的邮件</p>
        </section>
        <article v-if="current">
          <span :data-kind="current.category">{{current.category}}</span> {{current.reason}}
          <h2>{{current.subject || '无主题'}}</h2>
          <small>{{current.sender}} · {{time(current.received)}}</small>
          <div class="body-text">{{current.body || '仅显示邮件标题，请前往 Gmail 阅读原文。'}}</div>
          <p v-if="!current.complete">正文不完整或过大，未读取附件。请在 Gmail 核对原文。</p>
          <p v-if="current.state">{{current.state==='sent'?'已发送回复':'发送状态待核实，请查看 Gmail 已发送邮件，勿重复发送。'}}</p>
          <p v-else-if="current.blocked">{{current.blocked}}</p>
          <form v-else @submit.prevent="send">
            <label>回复草稿 · 可编辑模板<textarea v-model="draft" required rows="4" maxlength="2000"/></label>
            <button class="btn primary" :disabled="busy || !draft.trim()"><Send/>确认发送</button>
          </form>
        </article>
        <article v-else class="blank"><Mail/>选择一封邮件查看内容</article>
      </div>
    </template>
  </section>
</template>

<style scoped>
.mailbox {color:var(--ink);font-size:14px;line-height:1.7}
.connect,.inbox {display:grid;grid-template-columns:minmax(295px, 2fr) minmax(0,3fr);overflow:hidden}
.connect {grid-template-columns:1fr 1fr;max-width:1040px;margin:32px auto}
.intro,.connect form {padding:clamp(24px,3.5vw,54px)}
.intro {background:radial-gradient(ellipse at 10% 0,var(--wash),transparent 70%),var(--surf)}
.emblem {display:inline-grid;place-items:center;width:58px;height:58px;border-radius:18px;color:white;background:var(--action);margin-bottom:22px}
h2 {font-size:21px;margin-bottom:12px}
p,small,.benefit {color:var(--muted)}
p.error {color:#a33224;padding:12px 18px;margin-bottom:14px}
small {display:block;font-size:12px}
.tags,.toolbar,.benefit,.filters,.find,.letter div {display:flex;align-items:center;gap:10px}
.tags {margin:20px 0 36px}
[data-kind] {display:inline-block;font-size:12px;border-radius:7px;padding:3px 9px;background:var(--tint);color:var(--accent)}
[data-kind="高优先级"] {background:#ffe9d8;color:#914108}
[data-kind="疑似垃圾"] {background:#fce7e7;color:#9b302a}
.benefit {margin:12px 0;font-size:13px}
.benefit svg {width:18px;flex:none;color:var(--accent)}
label {display:block;margin:16px 0 9px;font-weight:600}
label input,label textarea {display:block;width:100%;margin-top:6px;font:inherit;font-weight:400;resize:vertical}
a {display:inline-flex;align-items:center;gap:4px;color:var(--accent);font-size:13px}
.connect .btn {width:100%;margin:24px 0 12px}
.toolbar {flex-wrap:wrap;margin:12px 0}
.toolbar div {margin-right:auto}
.rule {padding:20px;margin:14px 0}
.rule button {margin-right:12px}
.inbox {margin-top:18px;min-height:490px}
.letters {padding:14px;border-right:1px solid var(--line);max-height:74vh;overflow:auto}
.find {border:1px solid var(--line);border-radius:10px;padding-left:10px;margin:0}
.find input {border:0;margin:0}
.filters {gap:4px;margin:12px 0;flex-wrap:wrap}
.filters button {font-size:13px;padding:6px 8px;border-radius:8px}
.filters [aria-pressed=true],.letter[aria-current=true] {color:var(--accent);background:var(--tint)}
.letter {display:block;padding:14px;text-align:left;width:100%;border-radius:12px}
.letter:hover {box-shadow:inset 0 0 0 1px var(--accent)}
.letter b,.letter small {display:block;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.letter b {margin:4px 0 8px}
.letter div {justify-content:space-between}
article {padding:26px}
article h2 {margin:14px 0 3px}
.body-text {white-space:pre-wrap;max-height:36vh;overflow:auto;margin:20px 0;padding:16px 0;border-block:1px solid var(--line)}
.blank {display:grid;place-content:center;justify-items:center;color:var(--muted)}
@media(max-width:1040px){.connect,.inbox {grid-template-columns:1fr}.letters{max-height:340px}.tags{margin:14px 0}.intro,.connect form {padding:22px}}
</style>
