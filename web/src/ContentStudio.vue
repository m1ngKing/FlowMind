<script setup lang="ts">
import { computed, nextTick, onActivated, onMounted, onUnmounted, ref } from 'vue'
import {
  Check,
  ChevronRight,
  Copy,
  Feather,
  Files,
  History,
  LoaderCircle,
  Plus,
  Save,
  Sparkles,
  Workflow,
  X,
} from 'lucide-vue-next'
import { api, stamp } from './demo'

const props = defineProps<{ initial?: string }>()
const emit = defineEmits<{ refresh: []; notice: [text: string]; classic: [] }>()
const channels = ['小红书', '朋友圈', '商品详情页']
const tones = ['自然亲切', '简洁专业', '轻松活泼']
const sources = {
  local: '本地模板',
  model: 'AI 生成',
  mixed: '部分渠道因风险过滤改用模板',
  filtered: '风险过滤后改用模板',
}
type Brief = { product: string; facts: string; audience: string; tone: string; channels: string[] }
type Item = { channel: string; title: string; body: string }
type Draft = {
  id: string
  brief: Brief
  items: Item[]
  mode: keyof typeof sources
  revision: number
  updated: number
}
type Summary = { id: string; product: string; updated: number }
function empty(): Brief {
  return { product: '', facts: '', audience: '', tone: tones[0], channels: [...channels] }
}
const brief = ref(empty())
const draft = ref<Draft>()
const edited = ref<Item[]>([])
const index = ref(0)
const item = computed(() => edited.value[index.value])
const dirty = computed(
  () => !!draft.value && JSON.stringify(edited.value) !== JSON.stringify(draft.value.items),
)
const changed = computed(
  () => JSON.stringify(brief.value) !== JSON.stringify(draft.value?.brief ?? empty()),
)
const pending = ref('')
const error = ref('')
const status = ref('')
const mode = ref('')
const history = ref<HTMLDialogElement>()
const rows = ref<Summary[]>([])
const fetching = ref(false)
const listError = ref('')
const more = ref(false)
const result = ref<HTMLElement>()
const name = ref<HTMLInputElement>()
const canGenerate = computed(
  () => brief.value.product.trim() && brief.value.facts.trim() && brief.value.channels.length,
)
function discard() {
  return (
    !(dirty.value || changed.value) ||
    window.confirm('放弃当前未保存的修改？已保存的文案仍可在草稿箱中查看。')
  )
}
function reset(example = false) {
  if (!discard()) return
  draft.value = undefined
  brief.value = empty()
  edited.value = []
  status.value = error.value = ''
  if (example)
    Object.assign(brief.value, {
      product: '山岚随行杯',
      facts: '容量 350 毫升，杯身为不锈钢，配可拆卸提带。',
      audience: '通勤上班族',
    })
  name.value?.focus()
}
function load(data: Draft) {
  draft.value = data
  edited.value = data.items.map((it) => ({ ...it }))
  brief.value = { ...data.brief, channels: [...data.brief.channels] }
  index.value = 0
}
async function generate() {
  if (pending.value || !canGenerate.value) return
  if (dirty.value && !window.confirm('当前文案有未保存的修改，放弃修改并生成新稿？')) return
  pending.value = 'generate'
  status.value = error.value = ''
  try {
    const data = await api<Draft>('/content', 'POST', brief.value)
    load(data)
    status.value = '已自动保存到个人草稿箱'
    emit('refresh')
    await nextTick()
    result.value?.focus()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    pending.value = ''
  }
}
async function save() {
  if (!draft.value || pending.value) return
  const invalid = edited.value.findIndex((it) => !it.title.trim() || !it.body.trim())
  if (invalid !== -1) {
    index.value = invalid
    error.value = '请填写标题和正文再保存。'
    return
  }
  pending.value = 'save'
  error.value = status.value = ''
  try {
    const saved = await api<Draft>('/content/' + draft.value.id, 'PUT', {
      revision: draft.value.revision,
      items: edited.value,
    })
    draft.value = saved
    edited.value = saved.items.map((it) => ({ ...it }))
    status.value = '已保存全部渠道的文案'
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    pending.value = ''
  }
}
async function showHistory(append = false) {
  if (!history.value?.open) history.value?.showModal()
  fetching.value = true
  listError.value = ''
  if (!append) rows.value = []
  try {
    const moreRows = await api<Summary[]>('/content?offset=' + rows.value.length)
    rows.value.push(...moreRows)
    more.value = moreRows.length === 20
  } catch (e) {
    listError.value = (e as Error).message
  } finally {
    fetching.value = false
  }
}
async function open(id: string) {
  if (pending.value || !discard()) return
  history.value?.close()
  pending.value = 'open'
  status.value = error.value = ''
  try {
    load(await api<Draft>('/content/' + id))
    await nextTick()
    result.value?.focus()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    pending.value = ''
  }
}
async function copy(all: boolean) {
  try {
    await navigator.clipboard.writeText(
      (all ? edited.value : [item.value])
        .map((it) => (all ? '【' + it.channel + '】' : '') + it.title + '\n\n' + it.body)
        .join('\n\n'),
    )
    emit('notice', all ? '已复制全部文案' : '已复制当前渠道文案')
  } catch {
    emit('notice', '复制失败，请选中文字后手动复制')
  }
}
function guard(e: BeforeUnloadEvent) {
  if (dirty.value || changed.value || pending.value) {
    e.preventDefault()
    e.returnValue = true
  }
}
onMounted(() => window.addEventListener('beforeunload', guard))
onUnmounted(() => window.removeEventListener('beforeunload', guard))
onActivated(async () => {
  if (props.initial && props.initial !== draft.value?.id) void open(props.initial)
  try {
    mode.value = (await api<{ mode: string }>('/content/mode')).mode
  } catch {
    mode.value = 'offline'
  }
})
</script>
<template>
  <section class="writer">
    <div class="spread">
      <div>
        <h1>内容创作</h1>
        <p>为同一款商品撰写不同渠道的文案</p>
      </div>
      <div class="actions">
        <button class="btn secondary" :disabled="!!pending" @click="showHistory()">
          <History />草稿箱
        </button>
        <button class="btn secondary" :disabled="!!pending" @click="reset()"><Plus />新建</button>
      </div>
    </div>
    <div class="layout">
      <form class="panel" @submit.prevent="generate">
        <div class="spread">
          <h2>商品资料</h2>
          <button type="button" class="link" :disabled="!!pending" @click="reset(true)">填入示例</button>
        </div>
        <fieldset :disabled="!!pending">
          <label
            >商品名称<input
              ref="name"
              v-model="brief.product"
              required
              maxlength="60"
              placeholder="例如，山岚随行杯"
          /></label>
          <label
            >商品卖点与规格<textarea
              v-model="brief.facts"
              required
              rows="4"
              maxlength="500"
              placeholder="填写已确认的材质、功能、尺寸或使用场景"
            ></textarea
            ><small>{{ brief.facts.length }} / 500</small></label
          >
          <label
            >目标人群 <span>选填</span
            ><input v-model="brief.audience" maxlength="80" placeholder="例如，每天乘地铁的上班族"
          /></label>
          <label
            >文案语气<select v-model="brief.tone">
              <option v-for="tone in tones" :key="tone">{{ tone }}</option>
            </select></label
          >
          <div role="group" aria-label="投放渠道">
            <strong>投放渠道</strong> <span>可多选</span>
            <div class="channels">
              <button
                v-for="c in channels"
                :key="c"
                type="button"
                :aria-pressed="brief.channels.includes(c)"
                @click="
                  brief.channels = brief.channels.includes(c)
                    ? brief.channels.filter((x) => x !== c)
                    : [...brief.channels, c]
                "
              >
                <Check v-if="brief.channels.includes(c)" :size="15" />{{ c }}
              </button>
            </div>
          </div>
          <p v-if="!brief.channels.length" role="alert">请至少选择一个渠道。</p>
          <button class="btn primary generate" :disabled="!canGenerate">
            <LoaderCircle v-if="pending === 'generate'" class="spin" /><Sparkles v-else />{{
              pending === 'generate' ? '正在生成…' : draft ? '生成新稿' : '生成文案'
            }}
          </button>
        </fieldset>
        <p class="source">
          {{
            mode === 'model'
              ? 'AI 模型已接入'
              : mode === 'local'
                ? '本地模板模式，未调用模型'
                : mode === 'offline'
                  ? '生成服务暂不可用'
                  : '正在检查生成服务…'
          }}
          · 成功后自动存稿
        </p>
      </form>
      <section
        class="panel paper"
        ref="result"
        tabindex="-1"
        aria-label="文案编辑区"
        :aria-busy="!!pending"
      >
        <div class="spread">
          <h2>文案草稿</h2>
          <span v-if="draft">{{ sources[draft.mode] }}</span>
        </div>
        <p role="alert" v-if="error">{{ error }}</p>
        <p role="status" v-if="pending" class="progress">
          <LoaderCircle class="spin" :size="18" />{{
            pending === 'generate'
              ? '正在逐个撰写渠道文案，请稍候…'
              : pending === 'save'
                ? '正在保存…'
                : '正在打开草稿…'
          }}
        </p>
        <template v-if="draft && item">
          <div class="switcher" role="group" aria-label="切换文案渠道">
            <button
              v-for="(it, i) in edited"
              :key="it.channel"
              :aria-pressed="index === i"
              @click="index = i"
            >
              {{ it.channel }}
            </button>
          </div>
          <p v-if="changed" class="hint">
            此处仍是「{{ draft.brief.product }}」的原稿。更改商品资料后，请生成新稿。
          </p>
          <label>标题<input v-model="item.title" maxlength="100" :disabled="!!pending" /></label>
          <label class="copy-body"
            >正文<textarea v-model="item.body" :disabled="!!pending" maxlength="1600" rows="9"></textarea
            ><small>{{ item.body.length }} / 1600</small></label
          >
          <div class="spread">
            <span role="status"
              >{{ dirty ? '有未保存的修改' : status || '已保存' }} · {{ stamp(draft.updated) }}</span
            >
          </div>
          <div class="actions">
            <button class="btn secondary" @click="copy(false)"><Copy />复制本篇</button>
            <button class="btn secondary" v-if="edited.length > 1" @click="copy(true)">
              <Files />全部复制
            </button>
            <button class="btn primary" :disabled="!dirty || !!pending" @click="save">
              <Save />保存修改
            </button>
          </div>
          <p>发布前请核对商品参数和宣传用语。文案仅本人可见，不会自动发布。</p>
        </template>
        <div v-else class="blank">
          <div class="art" aria-hidden="true">
            <i></i><i></i>
            <div><Feather :size="36" /></div>
          </div>
          <h2>一份资料，多种写法</h2>
          <p>填写商品资料，选择渠道。生成后可以切换、编辑和复制每一篇文案。</p>
        </div>
      </section>
    </div>
    <button class="link" @click="emit('classic')"><Workflow :size="16" />打开原有文案模板工作流</button>
    <dialog ref="history" aria-labelledby="draft-heading" class="modal">
      <div class="inside">
        <div class="spread">
          <h2 id="draft-heading">个人草稿箱</h2>
          <button class="icon" aria-label="关闭草稿箱" @click="history?.close()"><X /></button>
        </div>
        <button v-for="row in rows" :key="row.id" class="row" :disabled="fetching" @click="open(row.id)">
          <strong>{{ row.product }}</strong
          ><span>{{ stamp(row.updated) }}</span
          ><ChevronRight :size="16" />
        </button>
        <p v-if="listError" role="alert">
          {{ listError }} <button class="link" @click="showHistory()">重试</button>
        </p>
        <p v-else-if="fetching" role="status">正在读取草稿…</p>
        <button v-else-if="more" class="link" @click="showHistory(true)">加载更多</button>
        <p v-else-if="!rows.length">还没有文案。首次生成后会自动保存在这里。</p>
      </div>
    </dialog>
  </section>
</template>
<style scoped>
.writer {
  max-width: 1400px;
  margin: auto;
  display: grid;
  gap: 18px;
  min-width: 0;
  color: var(--ink);
}
.writer p,
.writer span,
.writer small {
  color: var(--muted);
  font-size: 13px;
  line-height: 1.65;
  overflow-wrap: anywhere;
}
.writer small {
  font-size: 12px;
  display: block;
  text-align: right;
}
.writer button {
  min-height: 42px;
}
.writer button:disabled {
  cursor: not-allowed;
  opacity: 0.58;
}
.writer > .link {
  justify-self: start;
}
.spread,
.actions,
.channels,
.switcher,
.progress,
.row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.spread {
  justify-content: space-between;
}
.layout {
  display: grid;
  grid-template-columns: minmax(340px, 0.82fr) minmax(0, 1.25fr);
  gap: var(--gap);
}
.panel {
  padding: clamp(16px, 2vw, 26px);
  min-width: 0;
}
.writer label,
.writer strong {
  font-weight: 600;
  display: block;
}
.writer strong {
  display: inline;
}
.writer label span {
  font-weight: 400;
  margin-left: 3px;
}
.writer fieldset {
  border: 0;
  padding: 0;
  min-width: 0;
  margin: 9px 0;
  display: grid;
  gap: 14px;
}
.writer input,
.writer select,
.writer textarea {
  display: block;
  width: 100%;
  background: white;
  box-shadow: none;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 12px;
  color: var(--ink);
  font-weight: 400;
  line-height: 1.6;
  margin-top: 6px;
}
.writer textarea {
  resize: vertical;
  min-height: 88px;
}
.writer input::placeholder,
.writer textarea::placeholder {
  color: var(--muted);
}
.channels {
  margin-top: 6px;
  gap: 7px;
}
.channels button,
.switcher button {
  border-radius: 10px;
  min-height: 44px;
  padding: 7px 10px;
  display: flex;
  align-items: center;
  gap: 3px;
  border: 1px solid var(--line);
  font-weight: 500;
}
.writer button[aria-pressed='true'] {
  background: var(--tint);
  color: var(--accent);
  border-color: var(--accent);
}
.generate {
  margin-top: 4px;
  width: 100%;
  min-height: 46px !important;
}
.source {
  text-align: center;
}
.paper {
  display: flex;
  flex-direction: column;
  gap: 15px;
}
.paper:focus {
  outline-offset: 2px;
}
.paper > .spread:first-child {
  min-height: 42px;
}
.paper .copy-body {
  display: flex;
  flex-direction: column;
  flex: 1;
}
.copy-body textarea {
  flex: 1;
  font-size: 15px;
  line-height: 1.85;
}
.paper .primary {
  margin-left: auto;
}
.switcher {
  border-bottom: 1px solid var(--line);
  gap: 2px;
}
.switcher button,
.switcher button[aria-pressed='true'] {
  border-radius: 0;
  background: transparent;
  border: 0;
  border-bottom: 3px solid transparent;
  color: var(--muted);
}
.switcher button[aria-pressed='true'] {
  border-color: var(--accent);
  color: var(--accent);
  font-weight: 650;
}
.writer [role='alert'] {
  color: #aa382c;
}
.writer .progress,
.writer .hint {
  background: var(--tint);
  color: var(--accent);
  padding: 10px;
  border-radius: 10px;
}
.blank {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  gap: 12px;
  padding: 30px 10px;
  text-align: center;
  background: radial-gradient(ellipse at center, var(--surf), transparent 72%);
}
.blank p {
  max-width: 285px;
  font-size: 14px;
}
.art {
  position: relative;
  width: 148px;
  height: 120px;
  margin-bottom: 8px;
  color: var(--accent);
}
.art i,
.art div {
  position: absolute;
  inset: 8px 33px;
  background: var(--wash);
  border: 1px solid var(--line);
  border-radius: 13px;
  transform: rotate(-18deg) translate(-16px, 1px);
}
.art i + i {
  transform: rotate(18deg) translate(16px, 1px);
  background: var(--tint);
}
.art div {
  transform: none;
  display: grid;
  place-items: center;
  background: white;
  box-shadow: var(--drop);
}
.row {
  width: 100%;
  flex-wrap: nowrap;
  text-align: left;
  padding: 12px 4px;
  border-bottom: 1px solid var(--line);
}
.row strong {
  flex: 1;
  overflow-wrap: anywhere;
}
.row:hover,
.channels button:hover,
.switcher button:hover {
  color: var(--accent);
  background: var(--surf);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
@media (prefers-reduced-motion: reduce) {
  .spin {
    animation: none;
  }
}
@media (max-width: 1030px) {
  .layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .writer .paper .primary {
    margin-left: 0;
  }
  .writer .panel {
    padding: 16px;
  }
}
@media (max-width: 550px) {
  .writer input,
  .writer textarea,
  .writer select {
    font-size: 16px;
  }
  .writer button {
    min-height: 44px;
  }
  .actions {
    gap: 7px;
  }
  .actions .btn {
    padding: 0 10px;
  }
  .channels button,
  .switcher button {
    padding: 6px 7px;
  }
  .writer > .spread {
    gap: 12px;
  }
  .layout {
    gap: 14px;
  }
  .writer .paper .primary {
    flex: 1;
  }
}
</style>
