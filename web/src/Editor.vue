<script setup lang="ts">
import { ref, computed } from 'vue'
import { manager } from './session'
import {
  VueFlow,
  Background,
  Controls,
  Position,
  type Node,
  type Edge,
  type Connection,
} from '@xyflow/vue'
import '@xyflow/vue/dist/style.css'
import { api, newNode, types, type Entry, type Task } from './demo'
const templateHint = '模板（用 {{input}} 插入上游内容）'
const props = defineProps<{ entry: Entry }>()
const emit = defineEmits<{ saved: [message: string] }>()
const draft = ref<Entry>(JSON.parse(JSON.stringify(props.entry)))
const list = computed(() => draft.value.nodes)
const selected = ref(list.value[0].id),
  adding = ref<Task>('format'),
  error = ref(''),
  busy = ref(false)
const current = computed(() => list.value.find((n) => n.id === selected.value)!)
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
        selected: selectedEdge.value === source + '_' + n.id,
      })),
    ),
  set(changed) {
    selectedEdge.value = changed.find((edge) => edge.selected)?.id || ''
  },
})
function add() {
  const n = newNode(adding.value, list.value.length)
  n.after = [current.value.id]
  list.value.push(n)
  selected.value = n.id
}
function remove() {
  const id = current.value.id
  draft.value.nodes = list.value.filter((n) => n.id !== id)
  for (const n of list.value) n.after = n.after.filter((parent) => parent !== id)
  selected.value = list.value[0].id
}
function connect({ source, target }: Connection) {
  const n = list.value.find((n) => n.id === target)
  if (n && source !== target && !n.after.includes(source)) n.after.push(source)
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
      <div class="canvas">
        <VueFlow
          :key="list.length"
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
        <label v-if="!['support', 'stats'].includes(current.type)"
          >{{
            current.type === 'format'
              ? templateHint
              : current.type === 'generate'
                ? '模型指令（需启用模型）'
                : '高优先级关键词'
          }}<textarea v-model="current.config" maxlength="1500" rows="4" />
        </label>
        <p v-else>
          {{
            current.type === 'stats'
              ? '输入以空格或逗号分隔的数字。'
              : '使用工作空间中的知识条目回答问题。'
          }}
        </p>
        <fieldset v-if="list.length > 1">
          <legend>接收上游输出</legend>
          <template v-for="(n, i) in list" :key="n.id"
            ><label v-if="n.id !== current.id"
              ><input type="checkbox" :value="n.id" v-model="current.after" />{{ i + 1 }} ·
              {{ types[n.type] }}</label
            ></template
          >
        </fieldset>
        <div class="actions">
          <label>横坐标<input type="number" v-model.number="current.x" /></label
          ><label>纵坐标<input type="number" v-model.number="current.y" /></label>
        </div>
        <button class="link error" :disabled="list.length === 1" @click="remove">删除所选节点</button>
      </div>
    </div>
    <p>
      拖动节点右侧圆点到下一节点的左侧，或勾选上游节点。没有上游时使用原始输入，多个上游按连线顺序合并，末端节点输出为最终结果。
    </p>
  </div>
</template>
