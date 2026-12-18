<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { Upload, Search, FileText, ChevronRight, Layers } from 'lucide-vue-next'
import { api, stamp, type Evidence, type Part } from './demo'
import { editable } from './session'
import References from './References.vue'
import handbook from './售后服务手册（演示）.md?raw'
const example = '售后服务手册（演示）.md'
defineEmits<{ ask: [] }>()
type FileInfo = { id: string; filename: string; created: number; chunks: number }
const files = ref<FileInfo[]>([]),
  selected = ref(''),
  parts = ref<Part[]>([])
const picker = ref<HTMLInputElement>(),
  query = ref(''),
  hits = ref<Evidence[]>(),
  busy = ref(''),
  error = ref(''),
  notice = ref('')
const base = '/knowledge/files'
async function action(label: string, task: () => Promise<void>) {
  if (busy.value) return
  busy.value = label
  error.value = notice.value = ''
  try {
    await task()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = ''
  }
}
function refresh() {
  action('正在读取文档…', async () => {
    files.value = await api(base)
    selected.value = ''
    hits.value = undefined
  })
}
onMounted(refresh)
function upload() {
  const file = picker.value?.files?.[0]
  if (!file) return
  picker.value!.value = ''
  indexFile(file)
}
function importExample() {
  if (!confirm('将演示手册加入当前企业知识库？智能客服会引用其中的示例政策。请勿用于真实客户服务。')) return
  indexFile(new File([handbook], example, { type: 'text/markdown' }))
}
function indexFile(file: File) {
  action('正在上传、解析正文并建立向量索引…', async () => {
    if (!/\.(txt|md|pdf)$/i.test(file.name) || !file.size || file.size > 2097152)
      throw Error('请选择非空且不超过 2 MB 的 TXT、MD 或文字版 PDF。')
    const data = new FormData()
    data.append('file', file)
    const info = await api<FileInfo>(base, 'POST', data)
    files.value.unshift(info)
    if (file.name === example && !query.value) query.value = '退货运费谁承担？'
    hits.value = undefined
    notice.value = info.filename + ' 已就绪，共 ' + info.chunks + ' 个片段。可以输入问题测试检索。'
  })
}
function preview(f: FileInfo) {
  if (selected.value === f.id) {
    selected.value = ''
    return
  }
  action('正在读取片段…', async () => {
    parts.value = await api(base + '/' + f.id)
    selected.value = f.id
    if (!parts.value.length) throw Error('文档已移除，请刷新列表。')
  })
}
function remove(f: FileInfo) {
  if (
    !confirm('删除「' + f.filename + '」和全部索引？后续问答不会再检索此文档，历史回答中的引用会保留。')
  )
    return
  action('正在移除…', async () => {
    await api(base + '/' + f.id, 'DELETE')
    files.value = files.value.filter((v) => v.id !== f.id)
    selected.value = ''
    parts.value = []
    hits.value = undefined
    notice.value = '已删除文档和索引'
  })
}
function search() {
  const text = query.value
  action('正在检索…', async () => {
    hits.value = undefined
    const results = await api<Evidence[]>('/knowledge/search', 'POST', { text })
    if (query.value === text) hits.value = results
  })
}
</script>
<template>
  <section class="library panel" :aria-busy="!!busy">
    <div class="library-title">
      <h2>
        <Layers :size="20" />企业文档 <small>{{ files.length }}</small>
      </h2>
      <button class="link" :disabled="!!busy" @click="refresh">刷新列表</button>
      <template v-if="editable">
        <button
          v-if="!files.some(f => f.filename === example)"
          class="btn secondary"
          :disabled="!!busy"
          @click="importExample"
        ><FileText />导入售后示例</button>
        <input
          ref="picker"
          type="file"
          hidden
          accept=".txt,.md,.pdf"
          aria-label="选择文档"
          @change="upload"
        />
        <button class="btn primary" :disabled="!!busy" @click="picker?.click()">
          <Upload />上传文档
        </button>
      </template>
    </div>
    <p v-if="editable" class="hint">
      支持 UTF-8 TXT、Markdown 和文字版 PDF。每份最多 2 MB、6 万字、60 页。企业内所有成员可查看。
    </p>
    <p v-if="busy || notice" role="status">{{ busy || notice }}</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div class="file-list" v-if="files.length">
      <article v-for="f in files" :key="f.id">
        <div class="file-row">
          <FileText :size="20" />
          <div>
            <strong>{{ f.filename }}</strong
            ><small>已就绪 · {{ f.chunks }} 个片段 · {{ stamp(f.created) }}</small>
          </div>
          <button class="link" :disabled="!!busy" :aria-expanded="selected === f.id" @click="preview(f)">
            {{ selected === f.id ? '收起' : '查看片段' }}
          </button>
          <button v-if="editable" class="link error" :disabled="!!busy" @click="remove(f)">删除</button>
        </div>
        <div v-if="selected === f.id" class="parts" tabindex="0">
          <div v-for="p in parts" :key="p.part">
            <small>片段 {{ p.part }} · 第 {{ p.page }} 页 · 第 {{ p.start }}–{{ p.end }} 字</small>
            <div class="prose">{{ p.body }}</div>
          </div>
        </div>
      </article>
    </div>
    <div v-else-if="!busy && !error" class="blank">
      <FileText /><strong>还没有企业文档</strong>
      <p>
        {{ editable ? '上传一份售后政策，客服即可根据文档回答并引用原文。' : '请联系编辑者上传资料。' }}
      </p>
    </div>
    <div v-if="files.length" class="retrieval">
      <form @submit.prevent="search">
        <label class="docquery"
          >测试文档检索<input
            v-model.trim="query"
            maxlength="500"
            required
            @input="hits = undefined"
            placeholder="例如，会员积分多久会过期？"
        /></label>
        <button class="btn secondary" :disabled="!query || !!busy"><Search />检索</button>
      </form>
      <p v-if="hits" role="status">
        {{
          hits.length
            ? '找到 ' + hits.length + ' 个相关片段，可展开核对原文。'
            : '没有达到相似度门槛的片段。请补充具体名称或换个问法。'
        }}
      </p>
      <References v-if="hits?.length" :items="hits" />
      <button class="link" @click="$emit('ask')">打开智能客服助手<ChevronRight /></button>
    </div>
  </section>
</template>
<style scoped>
.library {
  margin-bottom: 26px;
  overflow-wrap: anywhere;
  padding: 22px;
}
.library-title,
.library h2,
.file-row,
.retrieval form {
  display: flex;
  align-items: center;
  gap: 12px;
}
.library-title {
  flex-wrap: wrap;
}
.library h2 {
  margin-right: auto;
  gap: 8px;
}
.library h2 small {
  font-size: 13px;
  padding: 1px 8px;
  border-radius: 14px;
  background: var(--tint);
  color: #136254;
}
.library svg {
  flex-shrink: 0;
}
.library h2 svg,
.file-row > svg,
.blank svg {
  color: var(--accent);
}
.library button {
  min-height: 44px;
  flex-shrink: 0;
}
.hint,
.file-row small,
.parts small,
.blank p {
  display: block;
  color: #536470;
  font-size: 13px;
  margin-top: 5px;
}
.library [role] {
  margin: 12px 0;
}
.library [role='status'] {
  color: #166253;
}
.blank {
  margin-top: 16px;
  border: 1px dashed #c2d5d1;
  background: #f8fbfa;
  text-align: center;
  border-radius: 12px;
  padding: 24px 10px;
}
.blank svg {
  display: block;
  margin: 0 auto 8px;
}
.file-list {
  margin: 16px 0;
  max-height: 440px;
  overflow: auto;
}
.file-row {
  padding: 12px 0;
  border-top: 1px solid var(--line);
}
.file-row > div {
  flex: 1;
  min-width: 0;
}
.parts {
  max-height: 260px;
  overflow: auto;
  background: #f7f9fb;
  border-radius: 10px;
  padding: 12px 16px;
}
.parts .prose {
  margin: 6px 0 12px;
}
.retrieval {
  padding-top: 16px;
  border-top: 1px solid var(--line);
}
.retrieval form {
  align-items: flex-end;
}
.retrieval label {
  margin: 0;
  flex: 1;
  min-width: 0;
  max-width: none;
}
.retrieval input {
  height: 44px;
}
@media (max-width: 640px) {
  .library {
    padding: 14px;
  }
  .library-title {
    gap: 8px;
  }
  .library h2 {
    width: 100%;
  }
  .library-title .link {
    margin-right: auto;
  }
  .file-row {
    display: grid;
    grid-template-columns: 1fr auto;
    gap: 4px;
  }
  .file-row > div {
    grid-column: 1/-1;
  }
  .file-row > svg {
    display: none;
  }
}
</style>
