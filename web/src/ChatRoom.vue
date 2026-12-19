<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ArrowDown, ArrowUp, ArrowUpRight, BookOpen, Check, ChevronDown, Copy, History,
  Lightbulb, MessageSquare, PencilLine, PenLine, Plus, RotateCcw, Search, Settings2,
  Sparkles, Square, X, CircleAlert, Cpu, ChevronLeft } from 'lucide-vue-next'
import { stamp, type Run, type Entry } from './demo'
import { editable } from './session'
import RunInfo from './RunInfo.vue'
import ChatAurora from './ChatAurora.vue'

const props = defineProps<{
  avatar?:string; name:string; entry:Entry; messages:Run[]; sessions:Run[]; runs:Run[]; thread:string; model:string
  pending:string; live:string; submitted:string; started:boolean; stopping:boolean; error:string
}>()
const emit = defineEmits<{
  choose:[id:string]; create:[]; submit:[run?:Run]; stop:[]; edit:[]; back:[]; notice:[message:string]
}>()
const input = defineModel<string>('input',{required:true})
const published = defineModel<boolean>('published',{required:true})
const welcome = computed(()=>!props.messages.length && !props.pending)
const history = ref<HTMLDialogElement>()
const query = ref('')
const scroll = ref<HTMLElement>()
const composer = ref<HTMLTextAreaElement>()
const away = ref(false)
const copied = ref('')
const samples = [
  { icon:Lightbulb, title:'理清思路', text:'用一个例子解释什么是工作流' },
  { icon:PenLine, title:'帮我写作', text:'帮我写一封会议邀请' },
  { icon:BookOpen, title:'学习新知', text:'给我三条学习 Java 的建议' },
]
const filtered = computed(()=>{
  const term=query.value.trim().toLowerCase()
  const ids=new Set(props.runs.filter(r=>!term || (r.message+' '+r.answer.reply).toLowerCase().includes(term)).map(r=>r.threadId))
  return props.sessions.filter(s=>ids.has(s.threadId))
})
function openHistory(){
  query.value=''
  history.value?.showModal()
  history.value?.querySelector('input')?.focus()
}
function select(id?:string){
  history.value?.close()
  if(id)emit('choose',id)
  else emit('create')
  nextTick(()=>{bottom();composer.value?.focus()})
}
function fill(text:string){
  input.value=text
  nextTick(()=>{composer.value?.focus();composer.value?.setSelectionRange(text.length,text.length)})
}
async function copy(run:Run){
  try {
    await navigator.clipboard.writeText(run.answer.reply)
    copied.value=run.id
    window.setTimeout(()=>{if(copied.value===run.id)copied.value=''},1800)
  } catch {emit('notice','复制失败，请选中回答后手动复制')}
}
function track(){
  const el=scroll.value
  away.value=!!el && el.scrollHeight-el.scrollTop-el.clientHeight>70
}
function bottom(){
  if(scroll.value)scroll.value.scrollTop=scroll.value.scrollHeight
  away.value=false
}
watch(()=>props.pending,(id)=>{
  if(id)away.value=false
  else nextTick(()=>composer.value?.focus({preventScroll:true}))
})
watch(()=>props.live,()=>{if(!away.value)nextTick(bottom)})
defineExpose({follow(){if(!away.value)bottom()}})
</script>
<template>
  <div class="room" :class="{'first-turn':welcome}">
    <ChatAurora :class="{backdrop:!welcome}" />
    <div class="room-bar">
      <button class="tool" title="我的应用" aria-label="我的应用" @click="emit('back')"><ChevronLeft/></button>
      <div class="model"><Cpu :size="17"/>{{ model || '读取模型信息…' }}</div>
      <select v-if="entry.version" v-model="published" :disabled="!!pending" aria-label="运行版本">
        <option :value="false">当前草稿</option><option :value="true">发布版 v{{entry.version}}</option>
      </select>
      <span v-else class="version">草稿</span>
      <div class="spacer"></div>
      <button class="tool" title="历史会话" aria-label="历史会话" :disabled="!!pending" @click="openHistory"><History/><span>历史会话</span></button>
      <button class="tool" v-if="editable" title="配置智能体" aria-label="配置智能体" :disabled="!!pending" @click="emit('edit')"><Settings2/></button>
      <button class="tool new-thread" :disabled="!!pending" @click="select()"><Plus/>新会话</button>
    </div>
    <div v-if="welcome" class="invitation">
      <ChatAurora orb/>
      <h1>今天，<span>想聊点什么？</span></h1>
      <p>从一个问题、一段文字，或一个还没成形的想法开始。</p>
    </div>
    <div v-else ref="scroll" class="transcript" @scroll="track" tabindex="0" aria-label="对话内容">
      <div class="reading">
        <section v-for="r in messages" :key="r.id" class="exchange">
          <div class="ask-line"><div class="ask">{{r.message}}</div><img v-if="avatar" :src="avatar" alt="我"/><b v-else>{{name.slice(0,1)}}</b></div>
          <div class="author"><Sparkles/>FlowMind <time>{{stamp(r.started)}}</time></div>
          <div v-if="r.error" class="issue"><CircleAlert :size="18"/>{{r.error}}</div>
          <div v-else class="reply">{{r.answer.reply}}</div>
          <div class="operations">
            <button v-if="!r.error" class="tool" @click="copy(r)"><Check v-if="copied===r.id"/><Copy v-else/>{{copied===r.id?'已复制':'复制'}}</button>
            <button class="tool" :disabled="!!pending" @click="fill(r.message)"><PencilLine/>编辑提问</button>
            <button v-if="r.resumable && !messages.some(m=>m.resumedFrom===r.id)" class="tool retry"
              :disabled="!!pending" @click="emit('submit',r)"><RotateCcw/>{{r.error==='已停止'?'从断点继续':'重试未完成节点'}}</button>
          </div>
          <details class="more-info">
            <summary><ChevronDown :size="15"/>运行详情</summary>
            <RunInfo :run="r"/>
            <p v-if="r.resumable">重试会沿用原输入，复用已完成节点，重新调用未完成的模型。</p>
          </details>
        </section>
        <section v-if="pending" class="exchange" aria-busy="true">
          <div class="ask-line"><div class="ask">{{submitted}}</div><img v-if="avatar" :src="avatar" alt="我"/><b v-else>{{name.slice(0,1)}}</b></div>
          <div class="author"><Sparkles/>FlowMind</div>
          <div class="reply" v-if="live">{{live}}</div>
          <div role="status" class="processing">{{stopping?'正在停止':live?'正在生成':started?'正在思考':'正在连接'}}<i/><i/><i/></div>
        </section>
      </div>
    </div>
    <div class="compose-wrap">
      <button v-if="away && !welcome" class="latest" @click="bottom"><ArrowDown :size="16"/>回到最新</button>
      <form @submit.prevent="emit('submit')">
        <p v-if="error" role="alert" class="issue">{{error}}</p>
        <textarea ref="composer" v-model="input" rows="2" maxlength="500" aria-label="输入消息"
          :disabled="!!pending" :placeholder="welcome?'把你的想法告诉 FlowMind…':'继续提问…'"
          @keydown.ctrl.enter.prevent="emit('submit')" @keydown.meta.enter.prevent="emit('submit')"/>
        <div class="compose-bottom">
          <span>{{input.length}} / 500</span>
          <div class="spacer"></div>
          <small>Ctrl + Enter 发送</small>
          <button v-if="pending" type="button" class="send" :disabled="!started||stopping" aria-label="停止生成" @click="emit('stop')"><Square :size="17" fill="currentColor"/></button>
          <button v-else class="send" :disabled="!input.trim()" aria-label="发送" title="发送"><ArrowUp :size="22"/></button>
        </div>
      </form>
    </div>
    <div v-if="welcome" class="ideas">
      <button v-for="item in samples" :key="item.title" @click="fill(item.text)">
        <span><component :is="item.icon" :size="18"/>{{item.title}}<ArrowUpRight :size="15"/></span>
        {{item.text}}
      </button>
    </div>
    <dialog ref="history" class="archive" aria-label="历史会话" @click.self="history?.close()">
      <div>
        <div class="archive-head"><h2>历史会话</h2><button class="tool" aria-label="关闭历史会话" @click="history?.close()"><X/></button></div>
        <label><Search :size="16"/><input type="search" v-model="query" placeholder="搜索问题或回答" aria-label="搜索历史会话"/></label>
        <button v-for="s in filtered" :key="s.threadId" class="past" :aria-pressed="thread===s.threadId" @click="select(s.threadId)">
          <MessageSquare :size="17"/><span>{{s.message}}</span><time>{{stamp(s.started)}}</time>
        </button>
        <p v-if="!filtered.length">{{sessions.length?'没有匹配的会话':'第一条消息发送后，会话将保存在这里。'}}</p>
      </div>
    </dialog>
  </div>
</template>

<style src="./chat-room.css"></style>
