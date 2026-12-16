<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, computed } from 'vue'
import { ArrowRight, Eye, EyeOff, LockKeyhole } from 'lucide-vue-next'
import App from './App.vue'
import Landscape from './Landscape.vue'
import SceneControls from './SceneControls.vue'
import { api } from './demo'
import { user, checkSession, accountEvents, type Actor } from './session'
import './auth.css'
const ready = ref(false),
  busy = ref(false),
  error = ref(''),
  notice = ref('')
const email = ref(''),
  password = ref(''),
  name = ref(''),
  organization = ref(''),
  visible = ref(false)
const link = location.hash.match(/^#(claim|join)\/([\w-]+)$/)
const invite = ref(link?.[2] || ''),
  claim = ref(link?.[1] === 'claim')
if (link) history.replaceState(null, '', location.pathname)
const register = ref(!!invite.value)
const title = computed(() =>
  !register.value
    ? '登录工作台'
    : claim.value
      ? '认领原工作空间'
      : invite.value
        ? '加入企业'
        : '创建企业空间',
)
const subtitle = computed(() =>
  !register.value
    ? '使用账号继续你的应用和对话。'
    : claim.value
      ? '为原工作空间设置登录信息，原有应用与对话会保留。'
      : invite.value
        ? '请使用管理员邀请的邮箱注册。'
        : '注册后你将成为新空间的所有者。',
)
function switchMode() {
  invite.value = ''
  claim.value = false
  register.value = !register.value
  password.value = ''
  visible.value = false
  error.value = ''
  notice.value = ''
}
async function init() {
  error.value = ''
  try {
    await checkSession()
    ready.value = true
  } catch {
    error.value = '连接失败，请检查工作台服务后重试。'
  }
}
function openInvite(event: HashChangeEvent) {
  if (!/^#(claim|join)\/[\w-]+$/.test(location.hash)) return
  event.stopImmediatePropagation()
  location.reload()
}
onBeforeUnmount(() => window.removeEventListener('hashchange', openInvite))
onMounted(() => {
  window.addEventListener('hashchange', openInvite)
  accountEvents.onmessage = () => location.reload()
  window.addEventListener('session-expired', () => {
    notice.value = '登录已失效，请重新登录。'
    password.value = ''
    register.value = false
    document.title = 'FlowMind · 登录'
  })
  void init()
})
async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (user.value && invite.value) {
      await api('/auth/logout', 'POST')
      user.value = undefined
    }
    user.value = await api<Actor>(register.value ? '/auth/register' : '/auth/login', 'POST', {
      email: email.value,
      password: password.value,
      ...(register.value
        ? { name: name.value, organization: organization.value, invite: invite.value }
        : {}),
    })
    password.value = ''
    visible.value = false
    notice.value = ''
    invite.value = ''
    accountEvents.postMessage('changed')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <App v-if="ready && user && !invite" :key="user.id" />
  <div class="gateway" v-else>
    <Landscape full />
    <SceneControls />
    <section class="auth-box">
      <div class="auth-art">
        <div class="brand">
          <svg width="36" height="36" viewBox="0 0 38 38" aria-hidden="true">
            <path fill="#08a68a" d="M3 13Q3 3 13 3H36L27 12H12V24L3 33Z" />
            <path fill="#05786e" d="M3 25Q3 15 13 15H28L19 24H12V30L3 37Z" /></svg
          ><strong>FlowMind</strong>
        </div>
      </div>
      <form v-if="ready" class="access" @submit.prevent="submit">
        <h1>{{ title }}</h1>
        <p>{{ notice || subtitle }}</p>
        <p v-if="user && invite">提交注册将退出当前账号。</p>
        <label v-if="register && !invite"
          >企业名称<input
            v-model.trim="organization"
            autocomplete="organization"
            required
            maxlength="48"
            placeholder="输入企业或团队名称"
        /></label>
        <label v-if="register"
          >显示名称<input
            v-model.trim="name"
            autocomplete="nickname"
            required
            maxlength="16"
            placeholder="团队成员看到的名字"
        /></label>
        <label
          >邮箱<input
            v-model.trim="email"
            type="email"
            required
            autocomplete="username"
            maxlength="254"
            placeholder="name@example.com"
        /></label>
        <label
          >密码
          <div class="passbox">
            <input
              v-model="password"
              :autocomplete="register ? 'new-password' : 'current-password'"
              required
              :minlength="register ? 10 : 1"
              maxlength="72"
              :type="visible ? 'text' : 'password'"
              :placeholder="register ? '至少 10 个字符' : '输入密码'"
            />
            <button
              class="icon"
              type="button"
              :aria-label="visible ? '隐藏密码' : '显示密码'"
              :title="visible ? '隐藏密码' : '显示密码'"
              @click="visible = !visible"
            >
              <EyeOff v-if="visible" /><Eye v-else />
            </button></div
        ></label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <button class="btn primary" :disabled="busy">
          {{ busy ? '正在处理…' : register ? title : '登录' }}<ArrowRight />
        </button>
        <button class="link" type="button" @click="switchMode" :disabled="busy">
          {{ register ? '返回登录' : '没有账号？创建企业空间' }}
        </button>
        <details v-if="!register">
          <summary>如何找回升级前的数据？</summary>
          <p>
            在运行服务的电脑上打开项目目录里的
            <code>.flowmind/private/claim.html</code>，设置原空间所有者账号。普通注册会创建新空间。
          </p>
        </details>
      </form>
      <div v-else class="access" role="status">
        <p>{{ error || '正在连接工作台…' }}</p>
        <button class="btn secondary" v-if="error" @click="init">重试连接</button>
      </div>
    </section>
    <small><LockKeyhole :size="14" />企业资料按空间隔离，会话仅本人可见</small>
  </div>
</template>
