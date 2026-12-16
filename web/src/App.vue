<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  Activity,
  ArrowDownRight,
  ArrowRight,
  ArrowUpRight,
  Bell,
  BookOpen,
  Bot,
  Boxes,
  Check,
  ChevronDown,
  ChevronRight,
  ChevronsUpDown,
  CircleCheck,
  CircleHelp,
  CircleX,
  Coins,
  Database,
  Ellipsis,
  FileText,
  History,
  Layers,
  LayoutDashboard,
  LayoutTemplate,
  Menu,
  PanelLeft,
  Plus,
  Search,
  Settings2,
  Shapes,
  SlidersHorizontal,
  Star,
  Workflow,
  X,
  Zap,
} from 'lucide-vue-next'
import Landscape from './Landscape.vue'
import Trend from './Trend.vue'
import { examples, runs, symbols, type Kind, type Entry, type Run } from './demo'

const groups = [
  {
    title: '',
    links: [
      { name: '工作台', icon: LayoutDashboard },
      { name: '我的应用', icon: Boxes },
    ],
  },
  {
    title: '构建',
    links: [
      { name: '智能体', icon: Bot },
      { name: '工作流', icon: Workflow },
      { name: '知识库', icon: Database },
      { name: '模板中心', icon: LayoutTemplate },
    ],
  },
  {
    title: '管理',
    links: [
      { name: '运行记录', icon: History },
      { name: '我的收藏', icon: Star },
    ],
  },
]
const storageKey = 'flowmind.preview.v1'
type Profile = { name: string; apps: Entry[]; stars: string[]; read: boolean }
function readProfile(): Profile {
  const empty = { name: 'Ming', apps: [], stars: [], read: false }
  try {
    return JSON.parse(localStorage.getItem(storageKey) || 'null') ?? empty
  } catch {
    return empty
  }
}
const profile = ref(readProfile())
const page = ref('工作台')
const collapsed = ref(false)
const mobile = ref(false)
const narrow = window.matchMedia('(max-width: 850px)')
const drawer = ref<HTMLDialogElement>()
const modal = ref<HTMLDialogElement>()
const overlay = ref('')
const query = ref('')
const state = ref('全部状态')
const kind = ref<Kind>('智能体')
const newName = ref('')
const summary = ref('')
const editedName = ref('')
const inputError = ref('')
const selected = ref<Entry>(examples[0])
const selectedRun = ref<Run>(runs[0])
const template = ref<Entry>()
const statIndex = ref(0)
const toast = ref('')
let timeout: number
function notify(message: string) {
  toast.value = message
  clearTimeout(timeout)
  timeout = window.setTimeout(() => (toast.value = ''), 3100)
}
function save(message: string) {
  try {
    localStorage.setItem(storageKey, JSON.stringify(profile.value))
    notify(message)
  } catch {
    notify('无法访问本地存储，本次修改仅在当前页面有效')
  }
}
function go(to: string) {
  page.value = to
  document.title = 'FlowMind · ' + to
  state.value = '全部状态'
  query.value = ''
  close()
  drawer.value?.close()
  window.scrollTo(0, 0)
}
function show(title: string) {
  inputError.value = ''
  overlay.value = title
  if (title === '搜索') query.value = ''
  if (title === '空间设置') editedName.value = profile.value.name
  drawer.value?.close()
  nextTick(() => {
    if (!modal.value?.open) modal.value?.showModal()
    modal.value?.querySelector<HTMLElement>('input')?.focus()
  })
}
function close() {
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
const all = computed(() => [...profile.value.apps, ...examples])
const home = computed(() => page.value === '工作台')
const templates = computed(() => page.value === '模板中心')
const listing = computed(() => {
  if (home.value) return all.value.slice(0, 3)
  if (templates.value) return examples
  if (page.value === '我的收藏') return all.value.filter((app) => isStar(app))
  return all.value.filter((app) => page.value === '我的应用' || app.kind === page.value)
})
const filteredRuns = computed(() =>
  runs.filter((r) => state.value === '全部状态' || state.value === r.state),
)
const results = computed(() =>
  all.value.filter((app) =>
    (app.name + app.kind + app.summary).toLowerCase().includes(query.value.trim().toLowerCase()),
  ),
)
const stats = computed(() => [
  {
    label: '应用总数',
    icon: Shapes,
    metric: all.value.length,
    unit: '',
    compare: '较上周',
    change: String(all.value.length - 4),
    color: 'green',
    history: [4, 4, 5, 4, 5, 5, all.value.length],
  },
  {
    label: '今日运行次数',
    icon: Zap,
    metric: '1,284',
    unit: '',
    compare: '较昨日',
    change: '18.6%',
    color: 'blue',
    history: [846, 1011, 932, 1152, 1044, 1083, 1284],
  },
  {
    label: '运行成功率',
    icon: CircleCheck,
    metric: '98.6',
    unit: '%',
    compare: '较昨日',
    change: '1.2%',
    color: 'purple',
    history: [95.7, 97, 96.2, 98, 97.2, 97.4, 98.6],
  },
  {
    label: '今日 Token 消耗',
    icon: Coins,
    metric: '326.4',
    unit: 'K',
    compare: '较昨日',
    change: '5.3%',
    color: 'orange',
    history: [379.4, 417.5, 363.4, 402.9, 333.5, 344.7, 326.4],
  },
])
const knowledge = [
  { title: '售后政策', text: '签收后 7 天内，商品及配件完好且未影响二次销售，可在订单详情中申请退货。' },
  { title: '物流说明', text: '现货商品通常在付款后 48 小时内发出，预售商品以商品页标注的时间为准。' },
  { title: '发票指南', text: '订单完成后，请在订单详情中选择「申请开票」，填写抬头和接收邮箱。' },
]
function showFailures() {
  go('运行记录')
  state.value = '失败'
}
function showTrend(index: number) {
  statIndex.value = index
  show('数据概览')
}
function showActions(app: Entry) {
  selected.value = app
  show('应用操作')
}
function view(app: Entry) {
  selected.value = app
  show('应用详情')
}
function isStar(app: Entry) {
  return profile.value.stars.includes(app.id)
}
function star(app: Entry) {
  const old = isStar(app)
  profile.value.stars = old
    ? profile.value.stars.filter((id) => id !== app.id)
    : [...profile.value.stars, app.id]
  close()
  save(old ? '已取消收藏' : '已添加到我的收藏')
}
function detail(run: Run) {
  if (run.error && !profile.value.read) {
    profile.value.read = true
    save('通知已读')
  }
  selectedRun.value = run
  show('运行详情')
}
function create(base?: Entry) {
  template.value = base
  newName.value = base ? base.name + ' 副本' : ''
  summary.value = base?.summary || ''
  kind.value = base?.kind ?? (page.value === '工作流' ? '工作流' : '智能体')
  show('新建应用')
}
function submit() {
  const name = newName.value.trim()
  if (!name || all.value.some((a) => a.name === name)) {
    inputError.value = name ? '名称已存在，请换个名字' : '请输入应用名称'
    return
  }
  const agent = kind.value === '智能体'
  const base = template.value?.kind === kind.value ? template.value : undefined
  profile.value.apps.unshift({
    name,
    kind: kind.value,
    id: 'draft-' + Date.now(),
    summary: summary.value.trim() || '本地草稿',
    icon: base?.icon || (agent ? 'Bot' : 'Workflow'),
    color: base?.color || (agent ? 'green' : 'blue'),
    steps: base?.steps ?? (agent ? ['接收提问', '生成答复'] : ['开始', '结束']),
    edited: '本地草稿',
  })
  save('应用草稿已保存在此浏览器')
  go('我的应用')
}
function settings() {
  if (!editedName.value.trim()) {
    inputError.value = '请输入显示名称'
    return
  }
  profile.value.name = editedName.value.trim()
  close()
  save('空间设置已更新')
}
</script>

<template>
  <a class="skip" href="#main">跳到主内容</a>
  <div class="shell" :class="{ collapsed: collapsed && !mobile }">
    <dialog ref="drawer" class="drawer" aria-label="导航菜单" @click.self="drawer?.close()"></dialog>
    <Teleport to=".drawer" :disabled="!mobile" defer>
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
          <span class="space-logo"><Layers :size="17" /></span><span>个人工作空间</span
          ><ChevronsUpDown :size="15" />
        </button>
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
              <i v-if="link.name === '运行记录' && !profile.read"></i>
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
            <meter min="0" max="10" value="3.68" aria-label="Token 已用 36.8%"></meter>
            <div>
              <span><b>3.68M</b> / 10M</span><span>36.8%</span>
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
        <span class="demo">演示数据</span>
        <div class="tools">
          <button class="search" title="搜索应用" aria-label="搜索应用" @click="show('搜索')">
            <Search :size="16" /><span>搜索应用...</span><kbd>Ctrl K</kbd>
          </button>
          <button class="icon help" title="使用帮助" aria-label="使用帮助" @click="show('使用帮助')">
            <CircleHelp />
          </button>
          <button
            class="icon bell"
            title="通知"
            :aria-label="profile.read ? '通知' : '通知，有一条未读'"
            @click="show('通知')"
          >
            <Bell /><i v-if="!profile.read"></i>
          </button>
          <span class="divider"></span>
          <button class="account" aria-label="个人设置" title="个人设置" @click="show('空间设置')">
            <span class="avatar">{{ profile.name.slice(0, 1).toUpperCase() }}</span
            ><b>{{ profile.name }}</b
            ><ChevronDown :size="15" />
          </button>
        </div>
      </header>

      <main id="main" tabindex="-1">
        <template v-if="home">
          <section class="hero">
            <Landscape />
            <div class="intro">
              <h1>{{ greeting }}，{{ profile.name }}</h1>
              <p>
                今天应用已运行 <b>1,284</b> 次，<button @click="showFailures">
                  {{ profile.read ? '查看异常记录' : '1 条异常记录待查看' }}</button
                >。
              </p>
              <div class="actions">
                <button class="btn primary" @click="create()"><Plus />新建应用</button>
                <button class="btn secondary" @click="go('模板中心')"><LayoutTemplate />浏览模板</button>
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
              <span class="stat-label"><component :is="item.icon" :size="17" />{{ item.label }}</span>
              <strong
                >{{ item.metric }}<small>{{ item.unit }}</small></strong
              >
              <span class="compare"
                >{{ item.compare }}
                <b :class="{ down: index === 3 }"
                  ><component :is="index === 3 ? ArrowDownRight : ArrowUpRight" :size="15" />{{
                    item.change
                  }}</b
                ></span
              >
              <Trend :id="item.color" :data="item.history" />
            </button>
          </section>
        </template>
        <div v-else class="page-title">
          <h1>{{ page }}</h1>
          <button
            class="btn primary"
            v-if="['我的应用', '智能体', '工作流'].includes(page)"
            @click="create()"
          >
            <Plus />新建应用
          </button>
          <button v-else class="link" @click="go('工作台')">返回工作台<ArrowRight /></button>
        </div>

        <section v-if="page === '知识库'" class="docs">
          <article class="panel" v-for="doc in knowledge" :key="doc.title">
            <FileText />
            <h2>{{ doc.title }}</h2>
            <p>{{ doc.text }}</p>
          </article>
        </section>
        <section v-else-if="page !== '运行记录'" class="recent">
          <div v-if="home" class="section-title">
            <h2>最近使用</h2>
            <button class="link" @click="go('我的应用')">全部应用<ChevronRight /></button>
          </div>
          <div class="grid">
            <article v-for="app in listing" :key="app.id" class="panel tile">
              <button class="app-link" @click="templates ? create(app) : view(app)">
                <span class="badge" :class="app.color"><component :is="symbols[app.icon]" /></span>
                <strong>{{ app.name }}</strong>
                <span class="description">{{ app.summary }}</span>
                <span class="meta"
                  ><span>{{ app.kind }}</span>
                  <template v-if="!templates"><i></i>{{ app.edited }}</template>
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
                <Star v-if="isStar(app)" class="star" /><Ellipsis v-else />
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
                <option>失败</option></select
              ><ChevronDown :size="14"
            /></label>
            <button v-if="home" class="link" @click="go('运行记录')">查看全部<ChevronRight /></button>
          </div>
          <table>
            <thead>
              <tr>
                <th>应用名称</th>
                <th>触发方式</th>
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
                :key="r.app.id"
                @click="detail(r)"
              >
                <td>
                  <button class="row-name">
                    <span class="badge" :class="r.app.color"
                      ><component :is="symbols[r.app.icon]" /></span
                    >{{ r.app.name }}
                  </button>
                </td>
                <td>{{ r.source }}</td>
                <td>
                  <span class="state" :class="{ failed: r.error }"><i></i>{{ r.state }}</span>
                </td>
                <td>{{ r.cost }}</td>
                <td>{{ r.tokens }}</td>
                <td>{{ r.time }}</td>
                <td><ChevronRight :size="16" /></td>
              </tr>
            </tbody>
          </table>
        </section>
      </main>
    </div>
  </div>

  <dialog
    ref="modal"
    class="modal"
    aria-labelledby="modal-title"
    @click.self="close"
    @cancel="overlay = ''"
  >
    <div class="inside">
      <div class="dialog-title">
        <h2 id="modal-title">{{ overlay }}</h2>
        <button class="icon" title="关闭" aria-label="关闭" @click="close"><X /></button>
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
        <small class="error" role="alert" v-if="inputError">{{ inputError }}</small>
        <label
          >描述（可选）<textarea
            v-model="summary"
            rows="3"
            placeholder="这个应用可以做什么？"
            maxlength="120"
          ></textarea>
        </label>
        <p>草稿只保存在当前浏览器中。</p>
        <div class="actions">
          <button type="button" class="btn secondary" @click="close">取消</button
          ><button class="btn primary">创建草稿</button>
        </div>
      </form>
      <template v-if="overlay === '应用操作' || overlay === '应用详情'">
        <div class="selected">
          <span class="badge" :class="selected.color"><component :is="symbols[selected.icon]" /></span
          ><b>{{ selected.name }}</b>
        </div>
        <template v-if="overlay === '应用详情'">
          <p>{{ selected.summary }}</p>
          <ol class="steps">
            <li v-for="step in selected.steps" :key="step">{{ step }}</li>
          </ol>
          <button class="btn primary" @click="create(selected)">复制为新应用</button>
        </template>
        <div v-else class="options">
          <button @click="view(selected)"><BookOpen />查看详情</button>
          <button @click="star(selected)">
            <Star />{{ isStar(selected) ? '取消收藏' : '加入收藏' }}
          </button>
          <button @click="create(selected)"><Plus />复制为新应用</button>
        </div>
      </template>
      <template v-if="overlay === '运行详情'">
        <div class="selected">
          <span class="badge" :class="selectedRun.app.color"
            ><component :is="symbols[selectedRun.app.icon]" /></span
          ><b>{{ selectedRun.app.name }}</b
          ><span class="state" :class="{ failed: selectedRun.error }">{{ selectedRun.state }}</span>
        </div>
        <p>
          {{ selectedRun.source }} · {{ selectedRun.time }} · 耗时 {{ selectedRun.cost }} ·
          {{ selectedRun.tokens }} Token
        </p>
        <ol class="steps">
          <li v-for="(step, i) in selectedRun.app.steps" :key="step">
            {{ step
            }}<span :class="{ error: selectedRun.error && !i }">{{
              selectedRun.error ? (i ? '未执行' : '失败') : '已完成'
            }}</span>
          </li>
        </ol>
        <p v-if="selectedRun.error" class="error">{{ selectedRun.error }}</p>
        <button class="btn secondary" @click="view(selectedRun.app)">查看应用</button>
      </template>
      <template v-if="overlay === '数据概览'">
        <div class="selected">
          <Activity /><b>{{ stats[statIndex].label }}</b
          ><b>{{ stats[statIndex].metric }}{{ stats[statIndex].unit }}</b>
        </div>
        <p>最近 7 天的演示趋势</p>
        <div class="breakdown" v-for="(v, i) in stats[statIndex].history" :key="i">
          <span>{{ i === 6 ? '今天' : 6 - i + ' 天前' }}</span
          ><meter min="0" :max="Math.max(...stats[statIndex].history)" :value="v"></meter
          ><b>{{ v }}{{ stats[statIndex].unit }}</b>
        </div>
      </template>
      <template v-if="overlay === '通知'">
        <div class="selected"><CircleX class="error" /><b>销售数据分析运行失败</b></div>
        <p>{{ runs[2].error }}</p>
        <button class="btn primary" @click="detail(runs[2])">查看运行详情</button>
      </template>
      <template v-if="overlay === '用量详情'">
        <p>个人工作空间 · 本月演示额度</p>
        <h2>已用 3.68M / 10M Token</h2>
        <meter min="0" max="10" value="3.68" aria-label="本月已用 36.8%"></meter>
        <p>本月还可使用 6.32M Token。预览中的数据不会产生费用。</p>
      </template>
      <form v-if="overlay === '空间设置'" @submit.prevent="settings">
        <label>显示名称<input v-model="editedName" maxlength="16" @input="inputError = ''" /></label>
        <small class="error" role="alert" v-if="inputError">{{ inputError }}</small>
        <p>当前是个人演示空间。名称、收藏和应用草稿保存在本地。</p>
        <button class="btn primary"><Check />保存修改</button>
      </form>
      <template v-if="overlay === '使用帮助'">
        <p>这是 FlowMind 工作台原型。运行记录和用量均为示例，未连接真实模型。</p>
        <div class="options">
          <button @click="show('搜索')"><Search />搜索应用（Ctrl K）</button>
          <button @click="go('模板中心')"><LayoutTemplate />从模板创建草稿</button>
          <button @click="showFailures"><History />查看失败记录</button>
        </div>
      </template>
    </div>
  </dialog>
  <div class="toast" role="status">
    <span v-if="toast">{{ toast }}</span>
  </div>
</template>
