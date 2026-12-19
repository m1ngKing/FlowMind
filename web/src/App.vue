<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  ArrowDownRight,
  ArrowRight,
  ArrowUpRight,
  Bell,
  Bot,
  Boxes,
  ChevronDown,
  ChevronRight,
  ChevronsUpDown,
  CircleCheck,
  CircleHelp,
  Coins,
  Database,
  Ellipsis,
  Feather,
  Megaphone,
  ChartColumn,
  CalendarDays,
  Network,
  FileText,
  History,
  Headset,
  Layers,
  LayoutDashboard,
  LayoutTemplate,
  Menu,
  MessagesSquare,
  PanelLeft,
  Plus,
  Search,
  Settings2,
  Shapes,
  SlidersHorizontal,
  Star,
  Users,
  Workflow,
  X,
  Zap,
} from 'lucide-vue-next'
import Landscape from './Landscape.vue'
import Tides from './Tides.vue'
import SceneControls from './SceneControls.vue'
import Trend from './Trend.vue'
import {
  api,
  newNode,
  symbols,
  stamp,
  readLegacy,
  type Entry,
  type Workspace,
  type Run,
  type Doc,
} from './demo'

import RunInfo from './RunInfo.vue'
import Studio from './Studio.vue'
import ContentStudio from './ContentStudio.vue'
import Campaigns from './Campaigns.vue'
const Analytics = defineAsyncComponent(() => import('./Analytics.vue'))
const Weekly = defineAsyncComponent(() => import('./Weekly.vue'))
const Collaboration = defineAsyncComponent(() => import('./Collaboration.vue'))
import Team from './Team.vue'
import Desk from './Desk.vue'
import Library from './Library.vue'
import { roles, user, editable, manager, resetSession } from './session'
import './workspace.css'
import AvatarPicker from './AvatarPicker.vue'
import DesktopSidebar from './DesktopSidebar.vue'
const automation = [
  { name: '内容创作', icon: Feather },
  ...(editable.value ? [{ name: '营销活动', icon: Megaphone }] : []),
  ...(manager.value ? [{ name: '数据分析', icon: ChartColumn }] : []),
  ...(manager.value ? [{ name: '自动化办公', icon: CalendarDays }] : []),
  ...(manager.value ? [{ name: '多智能体协作', icon: Network }] : []),
]
const groups = [
  {
    title: '',
    links: [
      { name: '工作台', icon: LayoutDashboard },
      { name: 'AI 对话', icon: MessagesSquare },
      ...automation,
      { name: '我的应用', icon: Boxes },
    ],
  },
  {
    title: '构建',
    links: [
      { name: '智能体', icon: Bot },
      { name: '工作流', icon: Workflow },
      { name: '知识库', icon: Database },
      ...(editable.value ? [{ name: '模板中心', icon: LayoutTemplate }] : []),
    ],
  },
  {
    title: '管理',
    links: [
      { name: '运行记录', icon: History },
      { name: '工单中心', icon: Headset },
      { name: '我的收藏', icon: Star },
      ...(manager.value ? [{ name: '成员管理', icon: Users }] : []),
    ],
  },
]

const profile = ref<Workspace>({ name: '', avatar: '', readUntil: 0, apps: [], templates: [], docs: [], runs: [] })
const drafts = user.value?.id === 'legacy-owner' ? readLegacy() : []
const oldPass = ref(''),
  newPass = ref('')
async function accountAction(change: boolean) {
  if (busy.value) return
  busy.value = true
  try {
    if (change) await api('/auth/password', 'PUT', { previous: oldPass.value, next: newPass.value })
    else await api('/auth/logout', 'POST')
    resetSession()
  } catch (e) {
    inputError.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
const leftovers = computed(() =>
  drafts.filter((d) => !profile.value.apps.some((a) => a.name === d.name)),
)
const ready = ref(false),
  busy = ref(false),
  fatal = ref(''),
  docSearch = ref('')
const doc = ref<Doc>({ id: '', title: '', body: '', keywords: '' })
const docs = computed(() =>
  profile.value.docs.filter((d) =>
    (d.title + d.keywords + d.body).toLowerCase().includes(docSearch.value.trim().toLowerCase()),
  ),
)
function linkedPage() {
  if (location.hash === '#collaboration' && manager.value) return '多智能体协作'
  if (location.hash === '#weekly' && manager.value) return '自动化办公'
  if (location.hash === '#analytics' && manager.value) return '数据分析'
  if (location.hash === '#campaigns' && editable.value) return '营销活动'
  if (location.hash === '#content') return '内容创作'
}
const suggestedMail = ref('')
function readMailboxLink() {
  if (!location.hash.startsWith('#mail?')) return
  const value = new URLSearchParams(location.hash.slice(6)).get('address') || ''
  suggestedMail.value = /^[a-z0-9.]+@gmail[.]com$/i.test(value) ? value : ''
  history.replaceState(null, '', '#mail')
}
readMailboxLink()
const activeId = ref(linkedPage() ? '' : location.hash.slice(1)),
  active = computed(() => profile.value.apps.find((a) => a.id === activeId.value))
const jump = ref<Run>()
const unread = computed(() =>
  profile.value.runs.filter(
    (r) => r.error && r.error !== '已停止' && r.started > profile.value.readUntil,
  ),
)
const apps = computed(() => profile.value.apps)
const notices = ref<{ number: string; delivered: number }[]>([])
const noticeError = ref(false)
const noticeTotal = computed(() => unread.value.length + notices.value.length)
const openNumber = ref('')
let noticeGeneration = 0
async function getNotices() {
  if (document.hidden) return
  const version = ++noticeGeneration
  try {
    const rows = await api<typeof notices.value>('/notifications/tickets')
    if (version === noticeGeneration) {
      notices.value = rows
      noticeError.value = false
    }
  } catch {
    if (version === noticeGeneration) noticeError.value = true
  }
}
const noticeTimer = window.setInterval(getNotices, 15000)
onMounted(() => {
  void getNotices()
  document.addEventListener('visibilitychange', getNotices)
})
onBeforeUnmount(() => {
  clearInterval(noticeTimer)
  document.removeEventListener('visibilitychange', getNotices)
})
async function openTicket(number: string) {
  go('工单中心')
  openNumber.value = number
  try {
    await api('/notifications/tickets/' + number + '/read', 'PUT')
    await getNotices()
  } catch {
    notify('已打开工单，未能同步已读状态')
  }
}
const selected = ref<Entry>()
const selectedRun = ref<Run>()
const template = ref<Entry>()
const now = ref(new Date())
const month = computed(() =>
  profile.value.runs.filter(
    (r) => r.started >= new Date(now.value.getFullYear(), now.value.getMonth(), 1).getTime(),
  ),
)
function usage(list: Run[]) {
  return list.some((r) => r.answer.tokens == null)
    ? null
    : list.reduce((s, r) => s + (r.answer.tokens ?? 0), 0)
}
function knownUsage(list: Run[]) {
  const total = list.reduce((sum, r) => sum + (r.answer.tokens ?? 0), 0)
  return list.some((r) => r.answer.tokens == null) ? (total ? '≥ ' + total : '未返回') : String(total)
}
const timer = window.setInterval(() => (now.value = new Date()), 60000)
onBeforeUnmount(() => clearInterval(timer))
let generation = 0
async function refresh() {
  const version = ++generation
  try {
    const result = await api<Workspace>('/workspace')
    if (generation !== version) return
    profile.value = result
    ready.value = true
    fatal.value = ''
    now.value = new Date()
    if (activeId.value && !active.value) go('工作台')
  } catch (e) {
    if (generation === version) fatal.value = (e as Error).message
  }
}
onMounted(refresh)
const page = ref(linkedPage() || (activeId.value === 'chat' ? 'AI 对话' : activeId.value ? '应用空间' : '工作台'))
const collapsed = ref(false)
const mobile = ref(false)
const narrow = window.matchMedia('(max-width: 850px)')
const drawer = ref<HTMLDialogElement>()
const modal = ref<HTMLDialogElement>()
const overlay = ref('')
const query = ref('')
const state = ref('全部状态')
const kind = ref<Entry['kind']>('智能体')
const newName = ref('')
const summary = ref('')
const editedName = ref('')
const editedAvatar = ref('')
const readingAvatar = ref(false)
const inputError = ref('')
const statIndex = ref(0)
const toast = ref('')
let timeout: number
function notify(message: string) {
  toast.value = message
  clearTimeout(timeout)
  timeout = window.setTimeout(() => (toast.value = ''), 3100)
}
function go(to: string) {
  openNumber.value = ''
  if (to === 'AI 对话') {
    const chat = apps.value.find((a) => a.id === 'chat')
    if (chat) view(chat)
    else notify('请确认 Java 工作台已更新并启动')
    return
  }
  activeId.value = ''
  jump.value = undefined
  const hashes: Record<string,string> = {
    多智能体协作:'#collaboration', 自动化办公:'#weekly', 数据分析:'#analytics', 营销活动:'#campaigns', 内容创作:'#content'
  }
  history.replaceState(null, '', hashes[to] || location.pathname)
  page.value = to
  document.title = 'FlowMind · ' + to
  state.value = '全部状态'
  query.value = ''
  close()
  drawer.value?.close()
  window.scrollTo(0, 0)
}
function show(title: string) {
  if (title === '通知') void getNotices()
  inputError.value = ''
  overlay.value = title
  if (title === '搜索') query.value = ''
  if (title === '空间设置') {
    editedName.value = profile.value.name
    editedAvatar.value = profile.value.avatar
    readingAvatar.value = false
  }
  drawer.value?.close()
  nextTick(() => {
    if (!modal.value?.open) modal.value?.showModal()
    modal.value?.querySelector<HTMLElement>('input:not([type=file])')?.focus()
  })
}
function close() {
  if (busy.value) return
  newPass.value = ''
  oldPass.value = ''
  modal.value?.close()
  overlay.value = ''
}
function menu() {
  if (narrow.matches) drawer.value?.showModal()
  else collapsed.value = !collapsed.value
}
function resize() {
  mobile.value = narrow.matches
  drawer.value?.close()
}
function onKey(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k' && !modal.value?.open) {
    e.preventDefault()
    show('搜索')
  }
}
onMounted(() => {
  resize()
  narrow.addEventListener('change', resize)
  window.addEventListener('keydown', onKey)
})
onBeforeUnmount(() => {
  clearTimeout(timeout)
  narrow.removeEventListener('change', resize)
  window.removeEventListener('keydown', onKey)
})
const hour = new Date().getHours()
const greeting = hour < 6 ? '夜深了' : hour < 12 ? '早上好' : hour < 18 ? '下午好' : '晚上好'

function view(app: Entry, run?: Run, classic = false) {
  if (app.id === 'copy' && !classic && (!run || run.answer.mode.startsWith('content-'))) {
    go('内容创作')
    jump.value = run
    return
  }
  go('应用空间')
  if (app.id === 'chat') page.value = 'AI 对话'
  activeId.value = app.id
  jump.value = run
  history.replaceState(null, '', '#' + app.id)
  document.title = 'FlowMind · ' + app.name
}
function followLink() {
  readMailboxLink()
  const target = linkedPage()
  if (target) return go(target)
  const linked = apps.value.find((a) => a.id === location.hash.slice(1))
  if (linked) view(linked, undefined, true)
  else if (ready.value) go('工作台')
}
onMounted(() => window.addEventListener('hashchange', followLink))
onBeforeUnmount(() => window.removeEventListener('hashchange', followLink))
const home = computed(() => page.value === '工作台')
const templates = computed(() => page.value === '模板中心')
const listing = computed(() =>
  home.value
    ? apps.value.slice(0, 3)
    : templates.value
      ? profile.value.templates
      : apps.value.filter(
          (a) =>
            page.value === '我的应用' ||
            a.kind === page.value ||
            (page.value === '我的收藏' && a.favorite),
        ),
)
const results = computed(() =>
  apps.value.filter((a) =>
    (a.name + a.summary + a.kind).toLowerCase().includes(query.value.trim().toLowerCase()),
  ),
)
function appFor(r: Run) {
  return apps.value.find((a) => a.id === r.appId)!
}
const filteredRuns = computed(() =>
  profile.value.runs
    .map((r) => ({
      ...r,
      app: appFor(r),
      state: r.error === '已停止' ? '已停止' : r.error ? '失败' : '成功',
    }))
    .filter((r) => state.value === '全部状态' || r.state === state.value),
)
const stats = computed(() => {
  const days = Array.from({ length: 8 }, (_, i) => {
    const d = new Date(now.value)
    d.setHours(0, 0, 0, 0)
    const from = d.setDate(d.getDate() - 7 + i)
    const to = d.setDate(d.getDate() + 1)
    const list = profile.value.runs.filter((r) => r.started >= from && r.started < to)
    const finished = list.filter((r) => r.error !== '已停止')
    return [
      apps.value.filter((a) => a.created < to).length,
      list.length,
      finished.length
        ? Math.round((1000 * finished.filter((r) => !r.error).length) / finished.length) / 10
        : null,
      usage(list),
    ]
  })
  return ['应用总数', '今日运行次数', '运行成功率', '今日 Token 消耗'].map((label, i) => {
    const history = days.slice(1).map((day) => day[i]),
      metric = history[6],
      prior = days[i === 0 ? 0 : 6][i]
    const delta = metric == null || prior == null ? null : Math.round((metric - prior) * 10) / 10
    return {
      label,
      history,
      metric:
        metric ??
        (i === 3
          ? knownUsage(
              profile.value.runs.filter((r) => r.started >= new Date(now.value).setHours(0, 0, 0, 0)),
            )
          : '—'),
      unit: i === 2 && metric != null ? '%' : '',
      color: ['green', 'blue', 'purple', 'orange'][i],
      icon: [Shapes, Zap, CircleCheck, Coins][i],
      delta,
      compare: i ? '较昨日' : '较上周',
    }
  })
})
async function mutate(path: string, method: string, data?: unknown, to?: string) {
  if (busy.value) return
  busy.value = true
  inputError.value = ''
  try {
    const result = await api<Entry | undefined>(path, method, data)
    if (path === '/notifications/read') await getNotices()
    await refresh()
    busy.value = false
    close()
    if (result?.id) view(result)
    else if (to) go(to)
    notify('已保存')
  } catch (e) {
    inputError.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
function showTrend(index: number) {
  statIndex.value = index
  show('数据概览')
}
function showFailures() {
  go('运行记录')
  state.value = '失败'
}
function detail(run: Run) {
  selectedRun.value = run
  show('运行详情')
}
async function toggleFavorite(app: Entry) {
  if (busy.value) return
  busy.value = true
  try {
    await api('/apps/' + app.id + '/favorite', 'PUT', !app.favorite)
    await refresh()
  } catch (err) {
    notify((err as Error).message)
  } finally {
    busy.value = false
  }
}
function showActions(app: Entry) {
  selected.value = app
  show('应用操作')
}
function create(base?: Entry, legacy = false) {
  template.value = base
  newName.value = base ? base.name + (legacy ? '' : ' 副本') : ''
  summary.value = base?.summary || ''
  kind.value = base?.kind ?? (page.value === '工作流' ? '工作流' : '智能体')
  show('新建应用')
}
function submit() {
  const base = template.value?.kind === kind.value ? template.value : undefined
  mutate('/apps', 'POST', {
    name: newName.value,
    kind: kind.value,
    summary: summary.value,
    icon: base?.icon,
    nodes: base?.nodes ?? [newNode(kind.value === '智能体' ? 'support' : 'format')],
  })
}
function editDoc(item?: Doc) {
  doc.value = item ? { ...item } : { id: '', title: '', keywords: '', body: '' }
  show('知识条目')
}
async function upload(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (!file) return
  inputError.value = ''
  try {
    if (file.size > 16000) throw Error('请上传 4000 字以内的 UTF-8 文本')
    const body = await file.text()
    if (body.length > 4000 || body.includes('�') || !body.trim())
      throw Error('请检查文本编码、内容和长度')
    doc.value.body = body
    doc.value.title ||= file.name.replace(/\.[^.]+$/, '')
  } catch (e) {
    inputError.value = (e as Error).message
  }
}
</script>
<template>
  <a class="skip" href="#main">跳到主内容</a>
  <div class="shell" :class="{ collapsed: collapsed && !mobile }">
    <dialog ref="drawer" class="drawer" aria-label="导航菜单" @click.self="drawer?.close()"></dialog>
    <DesktopSidebar v-if="!mobile" :profile="profile" :page="page" :now="now"
      :compact="collapsed" :automation="automation" :build="groups[1].links"
      :manage="groups[2].links" :unread="unread.length" :busy="busy"
      @expand="collapsed = false" @go="go" @create="create()" @show="show" @view="view"
      @favorite="toggleFavorite" />
    <Teleport v-else to=".drawer" :disabled="!mobile" defer>
      <aside>
        <div class="brand">
          <svg width="35" height="35" viewBox="0 0 38 38" fill="none" aria-hidden="true">
            <path fill="#08a68a" d="M3 13C3 7.5 7.5 3 13 3H36L29 10Q27 12 23 12H12V24L3 33Z" />
            <path fill="#05786e" d="M3 25C3 19 7 15.5 13 15.5H28L21.5 22Q19 24.5 15 24.5H12V30L3 37Z" />
            <path fill="#59d9ba" d="M3 13Q3 3 13 3L22 3L12 12L3 21Z" />
          </svg>
          <strong>FlowMind</strong>
          <button
            class="icon mobile-only"
            aria-label="收起菜单"
            title="收起菜单"
            @click="drawer?.close()"
          >
            <X />
          </button>
        </div>
        <button class="workspace" title="空间设置" @click="show('空间设置')">
          <span class="space-logo"><Layers :size="17" /></span><span>{{ user?.organization }}</span
          ><ChevronsUpDown :size="15" />
        </button>
        <SceneControls />
        <nav aria-label="主导航">
          <section v-for="group in groups" :key="group.title">
            <p v-if="group.title">{{ group.title }}</p>
            <button
              v-for="link in group.links"
              :key="link.name"
              :title="link.name"
              :aria-current="page === link.name ? 'page' : undefined"
              @click="go(link.name)"
            >
              <component :is="link.icon" /><span>{{ link.name }}</span>
              <i v-if="link.name === '运行记录' && unread.length"></i>
            </button>
          </section>
        </nav>
        <div class="side-foot">
          <div class="quota">
            <div>
              <span>本月 Token 用量</span
              ><button class="mini" title="查看用量" aria-label="查看用量" @click="show('用量详情')">
                <ChevronRight :size="15" />
              </button>
            </div>
            <div style="margin-top: 8px">
              <b>{{ knownUsage(month) }}</b
              ><span>共 {{ month.length }} 次运行</span>
            </div>
          </div>
          <button class="side-link mobile-only" @click="show('使用帮助')">
            <CircleHelp /><span>使用帮助</span>
          </button>
          <button class="side-link" title="空间设置" @click="show('空间设置')">
            <Settings2 /><span>空间设置</span>
          </button>
        </div>
      </aside>
    </Teleport>
    <div class="body">
      <header>
        <button class="icon" aria-label="切换导航菜单" title="切换导航菜单" @click="menu">
          <component :is="mobile ? Menu : PanelLeft" />
        </button>
        <span class="divider"></span>
        <strong>{{ page }}</strong>
        <span class="demo" v-if="user">{{ roles[user.role] }}</span>
        <div class="tools">
          <SceneControls />
          <button v-if="mobile || collapsed" class="search" title="搜索应用" aria-label="搜索应用" @click="show('搜索')">
            <Search :size="16" /><span>搜索应用...</span><kbd>Ctrl K</kbd>
          </button>
          <button class="icon help" title="使用帮助" aria-label="使用帮助" @click="show('使用帮助')">
            <CircleHelp />
          </button>
          <button
            class="icon bell"
            title="通知"
            :aria-label="noticeTotal ? '通知，' + noticeTotal + ' 条未读' : '通知'"
            @click="show('通知')"
          >
            <Bell /><i v-if="noticeTotal"></i>
          </button>
          <span class="divider"></span>
          <button class="account" aria-label="个人设置" title="个人设置" @click="show('空间设置')">
            <img v-if="profile.avatar" class="avatar" :src="profile.avatar" alt="" />
            <span v-else class="avatar">{{ profile.name.slice(0, 1).toUpperCase() }}</span
            ><b>{{ profile.name }}</b
            ><ChevronDown :size="15" />
          </button>
        </div>
      </header>

      <main id="main" tabindex="-1" :class="{ dashboard: home }">
        <p v-if="fatal" role="alert" class="panel warning">
          {{ fatal }} <button class="link" @click="refresh">重新连接</button>
        </p>
        <p v-if="!ready && !fatal" class="panel empty">正在读取工作空间…</p>
        <KeepAlive>
          <ContentStudio
            v-if="ready && page === '内容创作'"
            :initial="jump?.id"
            @refresh="refresh"
            @notice="notify"
            @classic="view(apps.find(a => a.id === 'copy')!, undefined, true)" />
        </KeepAlive>
        <template v-if="ready && page !== '内容创作'">
          <Collaboration v-if="page === '多智能体协作' && manager" />
          <Weekly v-else-if="page === '自动化办公' && manager" />
          <Analytics v-else-if="page === '数据分析' && manager" />
          <Campaigns v-else-if="page === '营销活动' && editable" @write="go('内容创作')" />
          <Team v-else-if="page === '成员管理' && manager" />
          <Desk
            v-else-if="page === '工单中心'"
            :key="openNumber"
            :initial="openNumber"
            @support="view(apps.find((a) => a.id === 'support')!)" />
          <Studio
            v-else-if="active"
            :key="active.id"
            :entry="active"
            :suggested-mail="suggestedMail"
            :runs="profile.runs.filter((r) => r.appId === active!.id)"
            :jump="jump"
            @back="go('我的应用')"
            @refresh="refresh"
            @notice="notify" />
          <template v-else>
            <template v-if="home">
              <section class="hero">
                <Landscape />
                <div class="intro">
                  <div class="dateline">
                    {{
                      new Date().toLocaleDateString('zh-CN', {
                        month: 'long',
                        day: 'numeric',
                        weekday: 'long',
                      })
                    }}
                  </div>
                  <h1>{{ greeting }}，{{ profile.name }}</h1>
                  <p>
                    今天应用已运行 <b>{{ stats[1].metric }}</b> 次，<button
                      v-if="unread.length"
                      @click="showFailures"
                    >
                      {{ unread.length }} 条异常待查看</button
                    ><button v-else @click="view(apps.find((a) => a.id === 'support')!)">
                      打开智能客服助手</button
                    >。
                  </p>
                  <div class="actions" v-if="editable">
                    <button class="btn primary" @click="create()"><Plus />新建应用</button>
                    <button class="btn secondary" @click="go('模板中心')">
                      <LayoutTemplate />浏览模板
                    </button>
                  </div>
                </div>
              </section>
              <section class="stats" aria-label="运行概览">
                <button
                  v-for="(item, index) in stats"
                  :key="item.label"
                  class="stat panel"
                  :class="item.color"
                  @click="showTrend(index)"
                >
                  <span class="stat-label"
                    ><component :is="item.icon" :size="17" />{{ item.label }}</span
                  >
                  <strong
                    >{{ item.metric }}<small>{{ item.unit }}</small></strong
                  >
                  <span class="compare"
                    >{{ item.compare }}
                    <b v-if="item.delta != null" :class="{ down: item.delta < 0 }"
                      ><component
                        v-if="item.delta"
                        :is="item.delta < 0 ? ArrowDownRight : ArrowUpRight"
                        :size="15"
                      />{{
                        item.delta ? Math.abs(item.delta) + (index === 2 ? ' 个百分点' : '') : '持平'
                      }}</b
                    ><span v-else>暂无对比</span></span
                  >
                  <Trend
                    v-if="item.history.every((v) => v != null)"
                    :id="item.color"
                    :data="item.history as number[]"
                  />
                </button>
              </section>
            </template>
            <div v-else class="page-title">
              <Tides />
              <h1>{{ page }}</h1>
              <button
                class="btn primary"
                v-if="editable && ['我的应用', '智能体', '工作流'].includes(page)"
                @click="create()"
              >
                <Plus />新建应用
              </button>
              <button v-else-if="page === '知识库' && editable" class="btn primary" @click="editDoc()">
                <Plus />添加条目</button
              ><button v-else class="link" @click="go('工作台')">返回工作台<ArrowRight /></button>
            </div>

            <section v-if="page === '知识库'">
              <Library @ask="view(apps.find((a) => a.id === 'support')!)" />
              <h2 style="margin-bottom: 12px">关键词条目</h2>
              <label class="docquery"
                >筛选条目标题、关键词或原文<input v-model="docSearch" placeholder="例如 退货"
              /></label>
              <div class="docs">
                <article v-for="d in docs" :key="d.id" class="panel">
                  <FileText />
                  <h2>{{ d.title }}</h2>
                  <span class="citation">{{ d.keywords }}</span>
                  <p class="clamp">{{ d.body }}</p>
                  <button class="link" @click="editDoc(d)">
                    {{ editable ? '查看和编辑' : '查看原文' }}<ChevronRight />
                  </button>
                </article>
              </div>
              <div v-if="!docs.length" class="empty panel">
                没有找到资料，可添加文本条目或导入 TXT、Markdown。
              </div>
            </section>
            <section v-else-if="page !== '运行记录'" class="recent">
              <div v-if="home" class="section-title">
                <h2>最近使用</h2>
                <button class="link" @click="go('我的应用')">全部应用<ChevronRight /></button>
              </div>
              <div v-if="page === '我的应用' && leftovers.length" class="panel warning">
                原型草稿
                <button v-for="d in leftovers" class="link" :key="d.id" @click="create(d, true)">
                  导入「{{ d.name }}」
                </button>
              </div>
              <div class="grid">
                <article v-for="app in listing" :key="app.id" class="panel tile" :class="app.color">
                  <button class="app-link" @click="templates ? create(app) : view(app)">
                    <span class="badge" :class="app.color"><component :is="symbols[app.icon]" /></span>
                    <strong>{{ app.name }}</strong>
                    <span class="description">{{ app.summary }}</span>
                    <span class="meta"
                      ><span>{{ app.kind }}</span>
                      <template v-if="!templates"
                        ><i></i
                        >{{ app.version ? '已发布 v' + app.version : stamp(app.updated) }}</template
                      >
                      <template v-else>使用模板 <ArrowRight :size="14" /></template>
                    </span>
                  </button>
                  <button
                    v-if="!templates"
                    class="icon more"
                    :aria-label="app.name + ' 更多操作'"
                    title="更多操作"
                    @click="showActions(app)"
                  >
                    <Star v-if="app.favorite" class="star" /><Ellipsis v-else />
                  </button>
                </article>
              </div>
              <div class="empty panel" v-if="!listing.length">
                <Star />
                <p>还没有收藏的应用</p>
                <button class="btn secondary" @click="go('我的应用')">浏览我的应用</button>
              </div>
            </section>
            <section v-if="home || page === '运行记录'" class="panel record">
              <div class="section-title">
                <h2>{{ home ? '最近运行' : '全部记录' }}</h2>
                <label class="filter"
                  ><SlidersHorizontal :size="14" /><select aria-label="按运行状态筛选" v-model="state">
                    <option>全部状态</option>
                    <option>成功</option>
                    <option>失败</option>
                    <option>已停止</option></select
                  ><ChevronDown :size="14"
                /></label>
                <button v-if="home" class="link" @click="go('运行记录')">
                  查看全部<ChevronRight />
                </button>
              </div>
              <p class="empty" v-if="!filteredRuns.length">
                {{
                  state === '全部状态' ? '还没有运行记录，打开应用试一下。' : '没有符合此状态的记录。'
                }}
              </p>
              <table v-else>
                <thead>
                  <tr>
                    <th>应用名称</th>
                    <th>运行版本</th>
                    <th>运行状态</th>
                    <th>耗时</th>
                    <th>Token 消耗</th>
                    <th>运行时间</th>
                    <th aria-label="查看"></th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="r in filteredRuns.slice(0, home ? 4 : undefined)"
                    :key="r.id"
                    @click="detail(r)"
                  >
                    <td>
                      <button class="row-name">
                        <span class="badge" :class="r.app.color"
                          ><component :is="symbols[r.app.icon]" /></span
                        >{{ r.app.name }}
                      </button>
                    </td>
                    <td>{{ r.version ? 'v' + r.version : '草稿' }}</td>
                    <td>
                      <span
                        class="state"
                        :class="{ failed: r.state === '失败', stopped: r.state === '已停止' }"
                        ><i></i>{{ r.state }}</span
                      >
                    </td>
                    <td>{{ r.elapsedMs }} ms</td>
                    <td>{{ r.answer.tokens ?? '—' }}</td>
                    <td>{{ stamp(r.started) }}</td>
                    <td><ChevronRight :size="16" /></td>
                  </tr>
                </tbody>
              </table>
            </section> </template
        ></template>
      </main>
    </div>
  </div>

  <dialog
    ref="modal"
    class="modal"
    aria-labelledby="modal-title"
    @click.self="close"
    @cancel.prevent="close"
  >
    <div class="inside">
      <div class="dialog-title">
        <h2 id="modal-title">{{ overlay }}</h2>
        <button class="icon" title="关闭" aria-label="关闭" :disabled="busy" @click="close">
          <X />
        </button>
      </div>
      <template v-if="overlay === '搜索'">
        <input v-model="query" placeholder="按名称、类型或描述查找" aria-label="搜索应用" />
        <div class="options">
          <button v-for="app in results" :key="app.id" @click="view(app)">
            <span class="badge" :class="app.color"><component :is="symbols[app.icon]" /></span
            >{{ app.name }}<ChevronRight />
          </button>
          <p v-if="!results.length">没有找到匹配的应用，试试“客服”或“工作流”。</p>
        </div>
      </template>
      <form v-if="overlay === '新建应用'" @submit.prevent="submit">
        <div class="choose">
          <button
            v-for="k in ['智能体', '工作流'] as const"
            :key="k"
            type="button"
            :aria-pressed="kind === k"
            @click="kind = k"
          >
            <component :is="k === '智能体' ? Bot : Workflow" />{{ k }}
          </button>
        </div>
        <label
          >应用名称<input
            v-model="newName"
            placeholder="给应用起个名字"
            maxlength="32"
            @input="inputError = ''"
        /></label>

        <label
          >描述（可选）<textarea
            v-model="summary"
            rows="3"
            placeholder="这个应用可以做什么？"
            maxlength="120"
          ></textarea>
        </label>
        <p>草稿将保存到工作空间，可继续配置并试运行。</p>
        <div class="actions">
          <button type="button" class="btn secondary" @click="close">取消</button
          ><button class="btn primary" :disabled="busy">创建草稿</button>
        </div>
      </form>

      <template v-if="overlay === '应用操作' && selected">
        <div class="selected">
          <span class="badge" :class="selected.color"><component :is="symbols[selected.icon]" /></span
          ><b>{{ selected.name }}</b>
        </div>
        <div class="options">
          <button @click="view(selected)"><Bot />打开应用</button>
          <button
            :disabled="busy"
            @click="mutate('/apps/' + selected.id + '/favorite', 'PUT', !selected.favorite)"
          >
            <Star />{{ selected.favorite ? '取消收藏' : '加入收藏' }}
          </button>
          <button v-if="editable" @click="create(selected)"><Plus />复制为新应用</button>
        </div></template
      >
      <template v-if="overlay === '运行详情' && selectedRun">
        <h2>{{ appFor(selectedRun).name }}</h2>
        <p class="prose">输入 · {{ selectedRun.message }}</p>
        <div class="prose" :class="{ error: selectedRun.error }">
          {{ selectedRun.error || selectedRun.answer.reply }}
        </div>
        <RunInfo :run="selectedRun" />
        <button class="btn primary" @click="view(appFor(selectedRun), selectedRun)">
          {{
            selectedRun.answer.mode.startsWith('content-')
              ? '查看文案草稿'
              : selectedRun.resumable
              ? '返回会话选择恢复方式'
              : selectedRun.error
                ? '带入原输入重试'
                : '继续会话'
          }}
        </button>
      </template>
      <template v-if="overlay === '数据概览'">
        <b>{{ stats[statIndex].label }} · 最近 7 天</b>
        <div class="breakdown" v-for="(v, i) in stats[statIndex].history" :key="i">
          <span>{{ i === 6 ? '今天' : 6 - i + ' 天前' }}</span
          ><meter
            min="0"
            :max="Math.max(1, ...stats[statIndex].history.map((x) => x ?? 0))"
            :value="v ?? 0"
          ></meter
          ><b>{{ v == null ? '—' : v + (statIndex === 2 ? '%' : '') }}</b>
        </div>
        <p>按本机日期统计。没有运行或缺少用量时，相应比率或用量显示为「—」。</p>
      </template>
      <template v-if="overlay === '通知'">
        <p v-if="noticeError" role="alert">
          工单通知加载失败。<button class="link" @click="getNotices">重试</button>
        </p>
        <p v-if="notices.length" role="status" aria-atomic="true">
          有 {{ notices.length }} 张工单已办结
        </p>
        <div class="options">
          <button v-for="n in notices" :key="n.number" @click="openTicket(n.number)">
            工单 {{ n.number }} 已回复 · {{ stamp(n.delivered) }}<ChevronRight />
          </button>
          <button v-for="r in unread" :key="r.id" @click="detail(r)">
            {{ appFor(r).name }} 运行失败 · {{ stamp(r.started) }}<ChevronRight />
          </button>
        </div>
        <button
          v-if="noticeTotal"
          :disabled="busy"
          class="btn secondary"
          @click="mutate('/notifications/read', 'PUT')"
        >
          全部标为已读
        </button>
        <p v-else-if="!noticeError">暂无未读通知。</p></template
      >
      <template v-if="overlay === '用量详情'"
        ><h2>本月 {{ knownUsage(month) }} Token</h2>
        <p>
          共运行 {{ month.length }} 次。本地规则和直接引用知识库不消耗模型 Token。共
          {{ month.filter((r) => r.answer.tokens == null).length }}
          条记录未返回用量，「≥」仅统计已知部分。Token 表示文本用量，本机推理不产生云端调用费。
        </p></template
      >
      <form
        v-if="overlay === '空间设置'"
        @submit.prevent="!readingAvatar && mutate('/profile', 'PUT', {
          name: editedName, avatar: editedAvatar === profile.avatar ? undefined : editedAvatar
        })"
      >
        <AvatarPicker v-model="editedAvatar" :name="editedName" :busy="busy" @reading="readingAvatar = $event" />
        <label>显示名称<input v-model="editedName" maxlength="16" required /></label>
        <p v-if="user">{{ user.organization }} · {{ roles[user.role] }}<br />{{ user.email }}</p>
        <button class="btn primary" :disabled="busy || readingAvatar">保存修改</button>
        <div class="account-actions">
          <button type="button" class="link" @click="show('修改密码')">修改密码</button>
          <button type="button" class="link error" :disabled="busy" @click="accountAction(false)">
            退出登录
          </button>
        </div>
      </form>
      <form v-if="overlay === '修改密码'" @submit.prevent="accountAction(true)">
        <label
          >当前密码<input type="password" v-model="oldPass" required autocomplete="current-password"
        /></label>
        <label
          >新密码<input
            type="password"
            v-model="newPass"
            required
            minlength="10"
            maxlength="72"
            autocomplete="new-password"
        /></label>
        <p>请设置至少 10 个字符。修改后所有设备都需要重新登录。</p>
        <button class="btn primary" :disabled="busy">修改密码并退出</button>
      </form>
      <template v-if="overlay === '知识条目' && !editable"
        ><h2>{{ doc.title }}</h2>
        <div class="prose">{{ doc.body }}</div></template
      >
      <form
        v-if="overlay === '知识条目' && editable"
        @submit.prevent="mutate(doc.id ? '/docs/' + doc.id : '/docs', doc.id ? 'PUT' : 'POST', doc)"
      >
        <label>导入文本（可选）<input type="file" accept=".txt,.md" @change="upload" /></label>
        <label>标题<input v-model="doc.title" maxlength="64" required /></label>
        <label
          >关键词（用空格或逗号分隔）<input v-model="doc.keywords" maxlength="256" required
        /></label>
        <label
          >正文 · {{ doc.body.length }} / 4000<textarea
            v-model="doc.body"
            rows="6"
            maxlength="4000"
            required
          />
        </label>
        <p>保存后，知识库问答节点按关键词检索此条目。</p>
        <div class="actions">
          <button v-if="doc.id" class="btn secondary" type="button" @click="show('确认删除')">
            删除条目</button
          ><button :disabled="busy" class="btn primary">保存资料</button>
        </div>
      </form>
      <template v-if="overlay === '确认删除'"
        ><p>确认删除「{{ doc.title }}」？新问答将无法检索此条目，历史回答仍会保留。</p>
        <div class="actions">
          <button class="btn secondary" @click="show('知识条目')">取消</button
          ><button class="btn primary" :disabled="busy" @click="mutate('/docs/' + doc.id, 'DELETE')">
            确认删除
          </button>
        </div></template
      >
      <template v-if="overlay === '使用帮助'"
        ><p>
          在「AI
          对话」连续提问或停止生成。智能客服先检索条款，未命中时提示人工核实。模型来源显示在对话区顶部。
        </p>
        <p>
          按 Ctrl / Command + K
          搜索应用。工作流草稿保存后可发布独立版本。失败或停止后可在会话中恢复未完成节点，也可修改输入后完整重跑。
        </p></template
      >
      <p class="error" role="alert" v-if="inputError">{{ inputError }}</p>
    </div>
  </dialog>
  <div class="toast" role="status">
    <span v-if="toast">{{ toast }}</span>
  </div>
</template>
