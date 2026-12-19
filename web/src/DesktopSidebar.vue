<script setup lang="ts">
import { computed, ref, watch, type Component } from 'vue'
import {
  Boxes, ChartNoAxesColumn, ChevronDown, ChevronRight, Database, History, LayoutDashboard, MessagesSquare,
  Plus, Search, Settings2, SlidersHorizontal, Sparkles, Star, Workflow,
} from 'lucide-vue-next'
import { symbols, types, type Entry, type Workspace } from './demo'
import { editable, roles, user } from './session'

type Link = { name: string; icon: Component }
type Menu = Link & { children?: Link[]; count?: number }
const props = defineProps<{
  profile: Workspace
  page: string
  now: Date
  compact: boolean
  automation: Link[]
  build: Link[]
  manage: Link[]
  unread: number
  busy: boolean
}>()
const emit = defineEmits<{
  go: [name: string]
  show: [name: string]
  view: [app: Entry]
  favorite: [app: Entry]
  expand: []
  create: []
}>()
const menus = computed<Menu[]>(() => [
  { name: '工作台', icon: LayoutDashboard },
  { name: 'AI 对话', icon: MessagesSquare },
  { name: 'AI 自动化', icon: Sparkles, children: props.automation },
  { name: '应用与工作流', icon: Workflow, children: [
    { name: '我的应用', icon: Boxes }, ...props.build.filter(link => link.name !== '知识库')
  ] },
  { name: '知识库', icon: Database, count: props.profile.docs.length },
  { name: '运行记录', icon: History, count: props.profile.runs.length },
  { name: '空间管理', icon: SlidersHorizontal, children: props.manage.filter(link => link.name !== '运行记录') },
])
const currentGroup = computed(() =>
  menus.value.find(item => item.children?.some(link => link.name === props.page))?.name
)
const opened = ref<string>()
watch(() => props.page, () => {
  opened.value = currentGroup.value
}, { immediate: true })
function navigate(item: Menu) {
  if (!item.children) return emit('go', item.name)
  if (props.compact) emit('expand')
  opened.value = !props.compact && opened.value === item.name ? undefined : item.name
}
const activity = computed(() => {
  const end = props.now.getTime()
  const hour = 3600000
  const bars = Array.from({ length: 24 }, (_, i) => ({
    time: new Date(end - (24-i)*hour).toTimeString().slice(0, 5), count: 0, errors: 0,
  }))
  const counts = new Map<string, number>()
  let total = 0, failed = 0
  for (const run of props.profile.runs) {
    counts.set(run.appId, (counts.get(run.appId) ?? 0) + 1)
    const bar = bars[23 - Math.floor((end - run.started) / hour)]
    if (!bar) continue
    total++
    bar.count++
    if (run.error && run.error !== '已停止') {
      bar.errors++
      failed++
    }
  }
  return { bars, counts, total, failed, max: Math.max(1, ...bars.map(bar => bar.count)) }
})
const shortcuts = computed(() => [...props.profile.apps].sort((a,b) =>
  Number(b.favorite) - Number(a.favorite) || b.updated - a.updated
).slice(0, 3))
</script>

<template>
  <aside class="rail">
    <div class="rail-head">
      <button title="返回工作台" aria-label="返回工作台" class="wordmark" @click="emit('go','工作台')">
        <svg viewBox="0 0 36 36" width="34" height="34" aria-hidden="true">
          <rect width="36" height="36" rx="10" fill="currentColor"/>
          <path fill="white" d="M8 9h21l-5 5H13zm0 8h16l-5 5h-6v4l-5 4z"/>
        </svg>
        <strong v-if="!compact">FlowMind</strong>
      </button>
      <button v-if="!compact && editable" class="square" title="新建应用" aria-label="新建应用" @click="emit('create')"><Plus :size="18"/></button>
    </div>
    <button v-if="!compact" class="finder" aria-label="搜索应用" @click="emit('show','搜索')">
      <Search :size="17"/>搜索应用<kbd>Ctrl K</kbd>
    </button>
    <nav aria-label="主导航">
      <div v-for="item in menus" :key="item.name">
        <button :title="item.name" :aria-label="item.name" :class="{ parent: currentGroup === item.name }"
          :aria-current="page === item.name ? 'page' : undefined"
          :aria-expanded="item.children ? !compact && opened === item.name : undefined"
          @click="navigate(item)">
          <component :is="item.icon"/>
          <span v-if="!compact">{{ item.name }}</span>
          <i v-if="item.name === '运行记录' && unread" />
          <ChevronDown v-if="!compact && item.children" class="caret"/>
          <small v-else-if="!compact && item.count !== undefined">{{ item.count }}</small>
        </button>
        <div v-if="item.children && !compact && opened === item.name" class="submenu">
          <button v-for="link in item.children" :key="link.name"
            :aria-current="page === link.name ? 'page' : undefined" @click="emit('go',link.name)">
            <component :is="link.icon"/>{{ link.name }}
          </button>
        </div>
      </div>
    </nav>
    <section v-if="!compact && shortcuts.length" class="shortcuts">
      <button class="caption" title="查看我的收藏" @click="emit('go','我的收藏')">常用应用 <Star :size="15"/></button>
      <div v-for="app in shortcuts" :key="app.id" class="shortcut">
        <button class="open-app" :aria-label="app.name" :title="app.name" @click="emit('view',app)">
          <b>{{ app.name }}</b>
          <span class="route">
            <component :is="symbols[app.icon]" class="app-glyph"/>
            <ChevronRight :size="13"/>
            {{ app.nodes.length ? types[app.nodes[0].type] : app.kind }}
            <small>{{ activity.counts.get(app.id) ?? 0 }} 次运行</small>
          </span>
        </button>
        <button class="pin" :disabled="busy" :aria-pressed="app.favorite"
          :title="(app.favorite ? '取消收藏 ' : '收藏 ') + app.name" @click="emit('favorite',app)">
          <Star :size="16" :fill="app.favorite ? 'currentColor' : 'none'"/>
        </button>
      </div>
    </section>
    <button v-if="!compact" class="activity" title="查看用量" @click="emit('show','用量详情')">
      <span>近 24 小时 <small>{{ activity.failed }} 次失败</small></span>
      <span class="bars" aria-hidden="true">
        <i v-for="bar in activity.bars" :key="bar.time" :title="bar.time + ' 起 · ' + bar.count + ' 次运行'"
          :class="{ 'bar-error': bar.errors, 'bar-idle': !bar.count }" :style="{ height: 4 + 32 * bar.count / activity.max + 'px' }" />
      </span>
      <span>{{ activity.total }} 次运行 <small>用量详情 ›</small></span>
    </button>
    <button v-else class="usage" title="查看用量" aria-label="查看用量" @click="emit('show','用量详情')"><ChartNoAxesColumn :size="18"/></button>
    <button class="identity" aria-label="空间设置" title="空间设置" @click="emit('show','空间设置')">
      <img v-if="profile.avatar" class="initial" :src="profile.avatar" alt="" />
      <b v-else class="initial">{{ profile.name.slice(0,1).toUpperCase() }}</b>
      <span v-if="!compact" class="who"><b>{{ profile.name }}</b><small v-if="user">{{ user.organization }} · {{ roles[user.role] }}</small></span>
      <Settings2 v-if="!compact" :size="17"/>
    </button>
  </aside>
</template>


<style scoped>
@media (min-width: 851px) {
  :global(.shell:not(.collapsed)) { --nav: clamp(236px, 20vw, 294px); }
}
.rail {
  --paper: #f7f8f8;
  --text: #202426;
  --dim: #60686c;
  --edge: #e3e6e6;
  --active: #e8eaea;
  inset: 12px auto 12px 12px;
  width: calc(var(--nav) - 12px);
  padding: 0 clamp(10px, 1vw, 16px);
  background: var(--paper);
  border: 1px solid #dfe5e5;
  border-radius: 22px;
  color: var(--text);
  box-shadow: 0 8px 28px #17343d09;
  scrollbar-color: #ccd4d4 transparent;
  scrollbar-width: thin;
  overscroll-behavior: contain;
}
:global(.night .rail) { --paper: #f7f8fc; --active: #e4e9f6; --text: #1b2a48; }
.rail :focus-visible { outline: 2px solid var(--accent); outline-offset: -2px }
.rail-head,.rail .identity,.rail .caption,.activity > span { display:flex; align-items:center; justify-content:space-between }
.rail-head { padding: 20px 6px 16px }
.wordmark { gap: 10px; letter-spacing: -.9px; font-size: 21px; }
.square,.finder,.shortcut {
  background:white;
  box-shadow: 0 2px 4px #132c3905, 0 1px 2px #132c3905;
  border:1px solid var(--edge);
  border-radius: 10px;
}
.square { height:32px; width:32px }
.finder { height:41px; padding:0 11px; color:var(--dim); justify-content:flex-start; margin-bottom:12px; font-size:13px }
.finder kbd { margin-left:auto; font:12px/20px monospace; color:var(--dim); border:1px solid var(--edge); padding:0 5px; border-radius:5px }
.finder:hover,.square:hover,.shortcut:hover { border-color:#b2bdbc; box-shadow:0 3px 9px #1627330c }
.rail nav button {
  color:var(--text);
  height:40px;
  padding:0 12px;
  margin:1px 0;
  gap:12px;
  box-shadow:none;
  font-weight:500;
  font-size:14px;
}
.rail nav button:hover,.rail .identity:hover { background:#edf0f0; color:var(--text) }
.rail nav button:is([aria-current],.parent,[aria-current]:hover) { background:var(--active); color:var(--text); font-weight:600 }
.rail nav button svg { color:var(--dim); stroke-width:1.7 }
.rail nav button:is([aria-current],.parent,:hover) svg { color:var(--text) }
.rail nav .caret,.rail small { margin-left:auto; color:var(--dim); font: 12px/1.5 'Segoe UI',sans-serif; font-variant-numeric:tabular-nums }
.rail nav .caret { width:15px; transition:transform .18s }
.rail [aria-expanded=true] .caret { transform:rotate(180deg) }
.submenu { margin:4px 0 6px 20px; padding-left:8px; border-left:1px solid #d9dedd }
.rail .submenu button { height:36px; font-size:13px }
.rail .submenu svg { width:16px }
.rail .submenu button[aria-current] { color:var(--accent); background:var(--tint) }
.shortcuts { margin:14px 0 16px }
.rail .caption { width:100%; padding:8px; color:var(--dim); font-size:12px; letter-spacing:1px; font-weight:600 }
.shortcut { position:relative; margin:4px 0 8px; border-radius:14px; transition:box-shadow .16s }
.open-app { width:100%; padding:12px 13px; display:block; text-align:left; border-radius:inherit }
.open-app b,.who > * { display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis }
.open-app b { padding-right:25px; font-weight:600 }
.pin { position:absolute; right:4px; top:4px; height:34px; width:34px; color:var(--dim); border-radius:9px }
.pin:hover { background:var(--paper) }
.pin[aria-pressed=true] { color:#b67717 }
.route { display:flex; align-items:center; gap:5px; margin-top:9px; font-size:12px; color:var(--dim) }
.app-glyph { padding:4px; width:26px; height:26px; color:#6556ca; background:#f0effe; border-radius:7px }
.shortcut:nth-of-type(2) .app-glyph { background:#fdf0e6; color:#bc571c }
.shortcut:nth-of-type(3) .app-glyph { background:#e3f4ed; color:#087864 }
.activity { display:block; text-align:left; margin-top:auto; padding:12px 8px 17px; font-size:12px; color:var(--dim) }
.activity .bars { height:38px; align-items:flex-end; gap:2px; margin:7px 0 }
.bars i { flex:1; border-radius:2px; background:#688778 }
.bars .bar-idle { background:#ccd9d5 }
.bars .bar-error { background:#c28c43 }
.rail .identity { border-top:1px solid var(--edge); padding:15px 6px; gap:10px; text-align:left }
.initial { display:grid; place-items:center; width:34px; height:34px; border-radius:50%; background:var(--wash); font-weight:700; color:var(--accent) }
.who { min-width:0; flex:1 }
.who small { margin-top:2px }
.rail .identity svg { color:var(--dim) }
.collapsed .rail { padding:0 6px }
.collapsed .rail :is(.rail-head,.identity) { justify-content:center; padding-inline:0 }
.usage { margin-top:auto; height:44px }
@media (max-height: 930px) {
  .open-app { padding-block:9px }
  .route { margin-top:6px }
  .rail-head { padding-block:14px }
  .rail nav button { height:37px }
  .shortcuts { margin-block:9px }
}
@media (max-height: 899px) {
  .shortcut:nth-of-type(n+3) { display:none }
}
@media (max-height: 781px) {
  .shortcut:nth-of-type(n+2) { display:none }
}
@media (prefers-reduced-motion:reduce) {
  .rail * { transition:none !important }
}
</style>
