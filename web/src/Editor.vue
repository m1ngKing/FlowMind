<script setup lang="ts">
import { ref, computed, onBeforeUnmount } from 'vue'
import { manager } from './session'
import {
  VueFlow,
  Background,
  Controls,
  Position,
  type Node,
  type Edge,
  type Connection,
  type VueFlowInstance,
} from '@xyflow/vue'
import '@xyflow/vue/dist/style.css'
import { api, newNode, types, type Entry, type Task, type FlowNode } from './demo'
const templateHint = '模板（用 {{input}} 插入上游内容）'
const props = defineProps<{ entry: Entry }>()
const emit = defineEmits<{ saved: [message: string] }>()
const draft = ref<Entry>(JSON.parse(JSON.stringify(props.entry)))
const canvas = ref<HTMLElement>()
let observer: ResizeObserver | undefined
let fitFrame = 0
function observeCanvas(flow: VueFlowInstance) {
  observer?.disconnect()
  observer = new ResizeObserver(() => {
    cancelAnimationFrame(fitFrame)
    fitFrame = requestAnimationFrame(() => {
      void flow.fitView({ maxZoom: 1.1, padding: '24px' })
    })
  })
  if (canvas.value) observer.observe(canvas.value)
}
onBeforeUnmount(() => {
  observer?.disconnect()
  cancelAnimationFrame(fitFrame)
})
const list = computed(() => draft.value.nodes)
const selected = ref(list.value[0].id),
  adding = ref<Task>('format'),
  error = ref(''),
  busy = ref(false)
const current = computed(() => list.value.find((n) => n.id === selected.value)!)
const paths = computed(() =>
  list.value.flatMap((n, i) => {
    const hit = n.branches?.[selected.value]
    return hit === undefined ? [] : [{ hit, label: i + 1 + ' · ' + types[n.type] }]
  }),
)
const nodes = computed<Node[]>({
  get: () =>
    list.value.map((n, i) => ({
      id: n.id,
      position: { x: n.x, y: n.y },
      data: { label: i + 1 + ' · ' + types[n.type] },
      sourcePosition: Position.Right,
      targetPosition: Position.Left,
      selected: selected.value === n.id,
    })),
  set(changed) {
    for (const node of changed) {
      if (node.selected) selected.value = node.id
      move({ node })
    }
  },
})
const selectedEdge = ref('')
const edges = computed<Edge[]>({
  get: () =>
    list.value.flatMap((n) =>
      n.after.map((source) => ({
        id: source + '_' + n.id,
        source,
        target: n.id,
        label: n.branches?.[source] === undefined ? undefined : n.branches[source] ? '命中' : '未命中',
        selected: selectedEdge.value === source + '_' + n.id,
      })),
    ),
  set(changed) {
    selectedEdge.value = changed.find((edge) => edge.selected)?.id || ''
  },
})
function linkNode(n: FlowNode, source: string, hit?: boolean) {
  if (!n.after.includes(source)) n.after.push(source)
  if (list.value.find((p) => p.id === source)?.type === 'condition') {
    n.branches ??= {}
    n.branches[source] = hit ?? !list.value.some((p) => p.branches?.[source] === true)
  }
}
function unlink(n: FlowNode, source: string) {
  n.after = n.after.filter((id) => id !== source)
  if (n.branches) delete n.branches[source]
}
function selectPath(source: string, event: Event) {
  const value = (event.target as HTMLSelectElement).value
  if (!value) unlink(current.value, source)
  else linkNode(current.value, source, value === 'yes')
}
function add() {
  const n = newNode(adding.value, list.value.length)
  linkNode(n, current.value.id)
  list.value.push(n)
  selected.value = n.id
}
function remove() {
  const id = current.value.id
  draft.value.nodes = list.value.filter((n) => n.id !== id)
  for (const n of list.value) unlink(n, id)
  selected.value = list.value[0].id
}
function connect({ source, target }: Connection) {
  const n = list.value.find((n) => n.id === target)
  if (n && source !== target && !n.after.includes(source)) linkNode(n, source)
}
function move({ node }: { node: Node }) {
  const n = list.value.find((n) => n.id === node.id)
  if (n) Object.assign(n, node.position)
}
async function save(publish: boolean) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const url = '/apps/' + draft.value.id
    await api(url, 'PUT', draft.value)
    if (publish) await api(url + '/publish', 'POST')
    emit('saved', publish ? '已发布新版本' : '草稿已保存')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="editor panel">
    <div class="edit-head">
      <label>应用名称<input v-model="draft.name" maxlength="32" /></label>
      <label>描述<input v-model="draft.summary" maxlength="120" /></label>
      <button class="btn secondary" :disabled="busy" @click="save(false)">保存草稿</button>
      <button v-if="manager" class="btn primary" :disabled="busy" @click="save(true)">保存并发布</button>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div class="board">
      <div class="canvas" ref="canvas">
        <VueFlow
          :key="list.length"
          @init="observeCanvas"
          :fit-view-options="{ maxZoom: 1.15, padding: 0.18 }"
          :min-zoom="0.18"
          v-model:nodes="nodes"
          v-model:edges="edges"
          :delete-key-code="null"
          @node-click="selected = $event.node.id"
          @node-drag-stop="move"
          @connect="connect"
          fit-view
        >
          <Background /><Controls
        /></VueFlow>
      </div>
      <div class="config">
        <h2>节点配置</h2>
        <div class="actions">
          <select aria-label="添加节点类型" v-model="adding">
            <option v-for="(label, k) in types" :key="k" :value="k">{{ label }}</option></select
          ><button class="btn secondary" :disabled="list.length >= 12" @click="add">添加节点</button>
        </div>
        <label
          >当前节点<select aria-label="当前节点" v-model="selected">
            <option v-for="(n, i) in list" :key="n.id" :value="n.id">
              {{ i + 1 }} · {{ types[n.type] }}
            </option>
          </select></label
        >
        <label v-if="!['support', 'stats', 'merge'].includes(current.type)"
          >{{
            current.type === 'format'
              ? templateHint
              : current.type === 'generate'
                ? '模型指令（需启用模型）'
                : current.type === 'condition'
                  ? '包含任一关键词（空格或逗号分隔）'
                  : '高优先级关键词'
          }}<textarea v-model="current.config" maxlength="1500" rows="4" />
        </label>
        <p v-else>
          {{
            current.type === 'stats'
              ? '输入以空格或逗号分隔的数字。'
              : current.type === 'merge'
                ? '等待所有上游，按连线顺序分行汇合实际执行的结果。至少连接两个上游。'
                : '使用工作空间中的知识条目回答问题。'
          }}
        </p>
        <div class="branches" v-if="current.type === 'condition'">
          <strong>分支去向</strong>
          <p v-for="hit in [true, false]" :key="String(hit)">
            {{ hit ? '命中' : '未命中' }} →
            {{
              paths
                .filter((p) => p.hit === hit)
                .map((p) => p.label)
                .join('、') || '待连接'
            }}
          </p>
          <small>分别添加两个下游节点，或在下游配置中选择路径。两条路径都需连接。</small>
        </div>
        <fieldset v-if="list.length > 1">
          <legend>接收上游输出</legend>
          <template v-for="(n, i) in list" :key="n.id">
            <label v-if="n.id !== current.id && n.type === 'condition'" class="route">
              {{ i + 1 }} · 条件分支
              <select
                :value="
                  current.branches?.[n.id] === undefined ? '' : current.branches[n.id] ? 'yes' : 'no'
                "
                @change="selectPath(n.id, $event)"
              >
                <option value="">不连接</option>
                <option value="yes">命中</option>
                <option value="no">未命中</option>
              </select>
            </label>
            <label v-else-if="n.id !== current.id"
              ><input type="checkbox" :value="n.id" v-model="current.after" />{{ i + 1 }} ·
              {{ types[n.type] }}</label
            >
          </template>
          <p v-if="current.after.length > 1">
            汇合顺序 {{ current.after.map((id) => list.findIndex((n) => n.id === id) + 1).join(' → ') }}
          </p>
        </fieldset>
        <div class="actions">
          <label>横坐标<input type="number" v-model.number="current.x" /></label
          ><label>纵坐标<input type="number" v-model.number="current.y" /></label>
        </div>
        <button class="link error" :disabled="list.length === 1" @click="remove">删除所选节点</button>
      </div>
    </div>
    <p>
      拖动连线或选择上游节点。没有上游时使用原始输入，同一轮就绪的节点可以并行执行。多条路径按连线顺序合并，跳过未选中的路径。
    </p>
  </div>
</template>
<style scoped>
@media (min-width: 1001px) {
  .canvas {
    height: clamp(440px, 65vh, 700px);
    position: sticky;
    top: 76px;
  }
}
@media (max-width: 580px) {
  .edit-head label {
    flex-basis: 100%;
  }
}
.branches {
  padding: 12px;
  background: var(--tint);
  border-radius: 12px;
  line-height: 1.65;
}
.branches strong {
  color: var(--accent);
  font-size: 14px;
}
.branches p {
  margin: 4px 0;
}
.config fieldset {
  min-width: 0;
}
.config fieldset label {
  min-height: 44px;
}
.config .route select {
  width: 105px;
  margin-left: auto;
  min-height: 44px;
}
.canvas :deep(.vue-flow__edge-text) {
  font-size: 13px;
  font-weight: 600;
  fill: var(--accent);
}
</style>
