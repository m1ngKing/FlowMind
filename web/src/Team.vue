<script setup lang="ts">
import Tides from './Tides.vue'
import { ref, onMounted } from 'vue'
import { UserPlus, Copy } from 'lucide-vue-next'
import { api, stamp } from './demo'
import { roles, user, type Member, type Role } from './session'
type Invite = { email: string; role: Role; expires: number }
const team = ref<{ members: Member[]; pending: Invite[] }>()
const email = ref(''),
  role = ref<Role>('VIEWER'),
  link = ref(''),
  error = ref(''),
  busy = ref(false),
  notice = ref('')
const assignable: Role[] =
  user.value?.role === 'OWNER' ? ['ADMIN', 'EDITOR', 'VIEWER'] : ['EDITOR', 'VIEWER']
async function refresh() {
  team.value = await api('/team')
}
async function action(task: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    await task()
    await refresh()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
onMounted(() => action(async () => {}))
function invite() {
  link.value = ''
  action(async () => {
    const result = await api<{ code: string }>('/team/invites', 'POST', {
      email: email.value,
      role: role.value,
    })
    link.value = location.origin + '/#join/' + result.code
    email.value = ''
  })
}
async function copy() {
  try {
    await navigator.clipboard.writeText(link.value)
    notice.value = '邀请链接已复制'
  } catch {
    notice.value = '请手动选择并复制下方链接'
  }
}
function revoke(i: Invite) {
  if (!confirm('撤销发给 ' + i.email + ' 的邀请？原链接将立即失效。')) return
  action(async () => {
    await api('/team/invites', 'DELETE', { email: i.email, role: i.role })
    link.value = ''
    notice.value = '邀请已撤销'
  })
}
function change(m: Member, next: Role, enabled: boolean) {
  const desc = m.role !== next ? '调整为' + roles[next] : enabled ? '启用' : '停用'
  if (!confirm('确认将 ' + m.name + ' 的账号' + desc + '？该成员需要重新登录，发出的未使用邀请将失效。'))
    return
  action(async () => {
    await api('/team/members/' + m.id, 'PUT', { role: next, enabled })
    notice.value = '成员设置已更新'
  })
}
function select(m: Member, event: Event) {
  const el = event.target as HTMLSelectElement
  const value = el.value as Role
  el.value = m.role
  change(m, value, m.enabled)
}
</script>
<template>
  <div class="team">
    <div class="page-title">
      <Tides />
      <h1>成员管理</h1>
      <button class="link" :disabled="busy" @click="action(async () => {})">刷新列表</button>
    </div>
    <section class="panel">
      <h2>邀请成员</h2>
      <p>管理员可管理成员和发布应用。编辑者能修改应用和知识库。使用者可以查阅资料、运行应用和收藏。</p>
      <form @submit.prevent="invite">
        <label
          >成员邮箱<input
            v-model.trim="email"
            type="email"
            required
            maxlength="254"
            placeholder="name@example.com"
        /></label>
        <label
          >角色<select v-model="role">
            <option v-for="k of assignable" :key="k" :value="k">{{ roles[k] }}</option>
          </select></label
        >
        <button class="btn primary" :disabled="busy"><UserPlus />生成邀请链接</button>
      </form>
      <div class="invite-result" v-if="link">
        <b>一次性链接 · 24 小时内有效</b>
        <p>链接仅在此处显示一次。请自行交给受邀人，在这台电脑上用指定邮箱注册。不要公开分享。</p>
        <input
          :value="link"
          readonly
          aria-label="邀请链接"
          @focus="($event.target as HTMLInputElement).select()"
        />
        <button class="link" @click="copy"><Copy />复制链接</button>
      </div>
      <p v-if="error" role="alert" class="error">{{ error }}</p>
      <p v-if="notice" role="status">{{ notice }}</p>
    </section>
    <template v-if="team">
      <section class="panel">
        <h2>企业成员 · {{ team.members.length }}</h2>
        <div v-for="m in team.members" :key="m.id" class="member">
          <div>
            <b>{{ m.name }}{{ m.id === user?.id ? '（我）' : '' }}</b
            ><small>{{ m.email }}</small>
          </div>
          <span class="state" :class="{ stopped: !m.enabled }">{{ m.enabled ? '正常' : '已停用' }}</span>
          <template v-if="assignable.includes(m.role)">
            <select
              :aria-label="m.name + ' 的角色'"
              :value="m.role"
              @change="select(m, $event)"
              :disabled="busy"
            >
              <option v-for="k of assignable" :key="k" :value="k">{{ roles[k] }}</option>
            </select>
            <button class="btn secondary" @click="change(m, m.role, !m.enabled)" :disabled="busy">
              {{ m.enabled ? '停用' : '启用' }}
            </button> </template
          ><span v-else>{{ roles[m.role] }}</span>
        </div>
      </section>
      <section class="panel" v-if="team.pending.length">
        <h2>待接受邀请</h2>
        <div v-for="i of team.pending" :key="i.email" class="member">
          <div>
            {{ i.email }}<small>{{ roles[i.role] }} · {{ stamp(i.expires) }} 到期</small>
          </div>
          <button
            v-if="assignable.includes(i.role)"
            class="btn secondary"
            @click="revoke(i)"
            :disabled="busy"
          >
            撤销邀请
          </button>
        </div>
      </section>
    </template>
  </div>
</template>
