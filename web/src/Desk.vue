<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  Headset,
  RefreshCw,
  Inbox,
  Search,
  CheckCircle2,
  Clock3,
  UserRoundCheck,
  Send,
} from 'lucide-vue-next'
import { api, stamp, ticketState, type Ticket } from './demo'
import { editable, manager, user } from './session'
defineEmits<{ support: [] }>()
const props = defineProps<{ initial?: string }>()
const team = ref(manager.value && !props.initial),
  busy = ref(false),
  error = ref(''),
  notice = ref('')
const items = ref<Ticket[]>([]),
  selected = ref(props.initial || ''),
  query = ref(''),
  filter = ref('')
const drafts = ref<Record<string, string>>({})
const states = computed(() =>
  Object.entries(ticketState).filter(([key]) => !team.value || key !== 'LOCAL'),
)
const visible = computed(() =>
  items.value.filter((t) => {
    if (filter.value && t.state !== filter.value) return false
    return [t.number, t.product, t.orderNumber, t.reason, t.requester, t.handler]
      .join(' ')
      .toLowerCase()
      .includes(query.value.trim().toLowerCase())
  }),
)
const current = computed(
  () => visible.value.find((t) => t.number === selected.value) ?? visible.value[0],
)
const pending = computed(() => items.value.filter((t) => t.state === 'WAITING').length)
const working = computed(() => items.value.filter((t) => t.state === 'ACTIVE').length)
async function refresh() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    items.value = await api<Ticket[]>(team.value ? '/desk/tickets' : '/tickets')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
onMounted(refresh)
function choose(number: string) {
  selected.value = number
  notice.value = ''
}
function switchView(value: boolean) {
  if (team.value === value || busy.value) return
  team.value = value
  selected.value = query.value = filter.value = ''
  items.value = []
  void refresh()
}
const actions = {
  claim: '已接单，可填写处理回复。',
  release: '已退回待接单队列。',
  resolve: '已办结，提交人可在会话和工单中心查看回复。',
  share: '已转交企业客服。',
}
async function change(action: keyof typeof actions) {
  const t = current.value
  if (!t || busy.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    const url = (action === 'share' ? '/tickets/' : '/desk/tickets/') + t.number + '/' + action
    const result = await api<Ticket>(url, 'POST', {
      confirmed: true,
      reply: drafts.value[t.number]?.trim(),
    })
    items.value = [result, ...items.value.filter((item) => item.number !== result.number)]
    if (filter.value && filter.value !== result.state) filter.value = ''
    selected.value = result.number
    if (action === 'resolve') delete drafts.value[t.number]
    notice.value = actions[action]
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="desk" :aria-busy="busy">
    <div class="bar">
      <div>
        <h1>工单中心</h1>
        <p>{{ team ? '接手同事转交的咨询，回复后办结。' : '查看申请进度和客服回复。' }}</p>
      </div>
      <button class="btn secondary" :disabled="busy" @click="refresh">
        <RefreshCw aria-hidden="true" />{{ busy ? '更新中' : '刷新' }}
      </button>
    </div>
    <div class="panel board-desk">
      <div class="tools">
        <div v-if="manager" class="toggle" role="group" aria-label="工单范围">
          <button :aria-pressed="team" :disabled="busy" @click="switchView(true)">企业队列</button>
          <button :aria-pressed="!team" :disabled="busy" @click="switchView(false)">我的工单</button>
        </div>
        <label class="find"
          ><Search aria-hidden="true" :size="17" /><input
            v-model="query"
            type="search"
            aria-label="搜索工单"
            placeholder="搜索工单号、商品或说明"
        /></label>
        <select v-model="filter" aria-label="工单状态">
          <option value="">全部状态</option>
          <option v-for="[key, title] in states" :key="key" :value="key">{{ title }}</option>
        </select>
      </div>
      <p class="feedback error" role="alert" v-if="error">
        {{ error }} <button class="link" :disabled="busy" @click="refresh">重新加载</button>
      </p>
      <p class="feedback" role="status" v-if="notice">{{ notice }}</p>
      <div class="split" v-if="current">
        <div class="requests">
          <div class="counts">
            共 {{ items.length }} 张 · 待接单 {{ pending }} · 处理中 {{ working }}
          </div>
          <div class="rows">
            <button
              class="row-ticket"
              v-for="t in visible"
              :key="t.number"
              :aria-pressed="current.number === t.number"
              :disabled="busy"
              @click="choose(t.number)"
            >
              <span class="bar"
                ><b>{{ t.requester }}</b
                ><small class="tag" :class="t.state">{{ ticketState[t.state] }}</small></span
              >
              <span class="snippet">{{ t.reason }}</span>
              <small>{{ t.number }} · {{ stamp(t.updated) }}</small>
            </button>
          </div>
        </div>
        <article class="case" :key="current.number">
          <div class="bar">
            <h2>{{ current.number }}</h2>
            <b class="tag" :class="current.state">
              <CheckCircle2 v-if="current.reply" :size="16" /><UserRoundCheck
                v-else-if="current.handler"
                :size="16"
              /><Clock3 v-else :size="16" /> {{ ticketState[current.state] }}</b
            >
          </div>
          <p>{{ current.requester }} · {{ stamp(current.created) }} 提交</p>
          <h3>申请说明</h3>
          <div class="text">{{ current.reason }}</div>
          <dl>
            <dt>关联订单</dt>
            <dd>
              {{ current.orderNumber ? current.product + ' · ' + current.orderNumber : '一般咨询' }}
            </dd>
            <dt>检索记录</dt>
            <dd>{{ current.basis || '未附带条款' }}</dd>
            <dt>处理人</dt>
            <dd>{{ current.handler || '尚未接单' }}</dd>
          </dl>
          <div v-if="current.reply" class="reply">
            <b>客服回复 · {{ stamp(current.updated) }}</b>
            <div class="text">{{ current.reply }}</div>
          </div>
          <template v-else-if="team">
            <button
              v-if="current.state === 'WAITING'"
              class="btn primary"
              :disabled="busy"
              @click="change('claim')"
            >
              <Headset />接单
            </button>
            <template v-else>
              <label v-if="current.assignedToMe"
                >处理回复
                <textarea
                  v-model="drafts[current.number]"
                  rows="4"
                  maxlength="1000"
                  placeholder="说明核实结果和下一步，提交人将看到这段回复。"
                  :disabled="busy"
                />
              </label>
              <div class="buttons">
                <button
                  v-if="current.assignedToMe"
                  class="btn primary"
                  :disabled="busy || !drafts[current.number]?.trim()"
                  @click="change('resolve')"
                >
                  <Send />回复并办结
                </button>
                <button
                  v-if="current.assignedToMe || user?.role === 'OWNER'"
                  class="btn secondary"
                  :disabled="busy"
                  @click="change('release')"
                >
                  退回队列
                </button>
              </div>
            </template>
          </template>
          <template v-else-if="current.state === 'LOCAL' && editable">
            <p>转交后，企业所有者与管理员将看到显示名、此申请说明、商品和订单号。</p>
            <button class="btn primary" :disabled="busy" @click="change('share')">
              确认转交企业客服
            </button>
          </template>
          <p v-else-if="current.state !== 'LOCAL'">等待客服回复，可点击刷新查看最新状态。</p>
        </article>
      </div>
      <div v-else-if="!error" class="no-cases" role="status">
        <Inbox :size="36" />
        <h2>
          {{
            busy
              ? '正在读取工单…'
              : items.length
                ? '没有匹配的工单'
                : team
                  ? '暂无待处理的咨询'
                  : '还没有工单'
          }}
        </h2>
        <button v-if="!busy && items.length" class="link" @click="filter = query = ''">清空筛选</button>
        <button v-else-if="!busy" class="btn secondary" @click="$emit('support')">
          打开智能客服助手
        </button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.desk {
  max-width: 1200px;
  margin: auto;
  line-height: 1.65;
}
.bar,
.tools,
.buttons,
.toggle,
.tag,
.find {
  display: flex;
  align-items: center;
  gap: 10px;
}
.bar {
  justify-content: space-between;
  flex-wrap: wrap;
}
.desk p,
.desk small,
dt,
.counts {
  color: var(--muted);
  font-size: 13px;
}
.board-desk {
  margin-top: 20px;
  overflow: hidden;
  padding: 0;
}
.tools {
  padding: 16px 20px;
  border-bottom: 1px solid var(--line);
  flex-wrap: wrap;
}
.toggle,
.reply,
.feedback {
  background: var(--tint);
  border-radius: 12px;
}
.toggle {
  padding: 4px;
  gap: 4px;
}
.toggle button,
.desk select,
.desk button {
  min-height: 44px;
}
.desk select,
.case textarea {
  font: inherit;
  color: inherit;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 12px;
  background: white;
}
.case textarea {
  line-height: 1.7;
}
.toggle button {
  padding: 0 14px;
  color: var(--accent);
  border-radius: 9px;
  font-weight: 600;
}
.toggle button[aria-pressed='true'] {
  background: white;
  box-shadow: 0 1px 5px #14344720;
}
.find {
  margin-left: auto;
  min-width: 155px;
  flex: 1;
  max-width: 360px;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding-left: 12px;
  color: var(--muted);
}
.find input {
  width: 100%;
  min-width: 0;
  border: none;
  background: transparent;
  min-height: 44px;
}
.feedback {
  margin: 12px 20px;
  padding: 12px 16px;
}
.desk .error {
  background: #fff3ef;
  color: #a1372c;
}
.split {
  display: grid;
  grid-template-columns: minmax(244px, 34%) minmax(0, 1fr);
}
.requests {
  border-right: 1px solid var(--line);
  min-width: 0;
}
.counts {
  padding: 13px 20px;
}
.rows {
  max-height: 62vh;
  overflow: auto;
}
.row-ticket {
  display: block;
  width: 100%;
  text-align: left;
  padding: 15px 20px;
  border-top: 1px solid var(--line);
  overflow-wrap: anywhere;
}
.row-ticket:hover,
.row-ticket[aria-pressed='true'] {
  background: var(--tint);
}
.row-ticket[aria-pressed='true'] {
  box-shadow: inset 4px 0 var(--accent);
}
.snippet {
  display: block;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin: 6px 0;
}
.case {
  padding: clamp(18px, 3vw, 38px);
  min-width: 0;
  overflow-wrap: anywhere;
}
.tag,
.desk small.tag {
  font-weight: 600;
  background: var(--tint);
  color: var(--accent);
  border-radius: 20px;
  gap: 6px;
  padding: 3px 10px;
  font-size: 13px;
}
.tag.WAITING,
.desk small.WAITING {
  background: #fff2d6;
  color: #8b500a;
}
.tag.ACTIVE,
.desk small.ACTIVE {
  color: #305aa3;
  background: #eaf0ff;
}
.case h3 {
  font-size: 15px;
  margin: 24px 0 6px;
}
.text {
  white-space: pre-wrap;
}
dl {
  display: grid;
  grid-template-columns: 70px minmax(0, 1fr);
  gap: 10px;
  padding: 18px 0;
  margin: 20px 0;
  border-block: 1px solid var(--line);
  font-size: 14px;
}
dd {
  margin: 0;
}
.case textarea {
  display: block;
  width: 100%;
  resize: vertical;
  margin-top: 8px;
}
.buttons {
  flex-wrap: wrap;
  margin-top: 14px;
}
.reply {
  padding: 16px;
}
.reply b {
  color: var(--accent);
}
.no-cases {
  min-height: 300px;
  display: grid;
  justify-items: center;
  align-content: center;
  gap: 14px;
  color: var(--muted);
}
@media (max-width: 760px) {
  .split {
    display: block;
  }
  .rows {
    max-height: 200px;
  }
  .requests {
    border-right: none;
    border-bottom: 1px solid var(--line);
  }
  .find {
    max-width: none;
    margin-left: 0;
  }
  .tools {
    padding: 14px;
  }
  .toggle {
    width: 100%;
  }
  .toggle button {
    flex: 1;
  }
  .case h2 {
    font-size: 18px;
  }
}
</style>
