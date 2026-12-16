import { computed, shallowRef } from 'vue'
export const roles = { OWNER: '所有者', ADMIN: '管理员', EDITOR: '编辑者', VIEWER: '使用者' }
export type Role = keyof typeof roles
export type Member = { id: string; name: string; email: string; role: Role; enabled: boolean }
export type Actor = Omit<Member, 'enabled'> & { organization: string; org: string }
export const user = shallowRef<Actor>()
export const manager = computed(() => user.value?.role === 'ADMIN' || user.value?.role === 'OWNER')
export const editable = computed(() => !!user.value && user.value.role !== 'VIEWER')
export const accountEvents = new BroadcastChannel('flowmind.session')
let token = ''
export async function checkSession() {
  const response = await fetch('/api/auth/session', { cache: 'no-store' })
  if (!response.ok) throw Error('登录服务不可用')
  const session = await response.json()
  token = session.csrf
  user.value = session.user ?? undefined
}
export function headers() {
  return { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token }
}
export function checkStatus(status: number) {
  if (status === 401 && user.value) {
    user.value = undefined
    window.dispatchEvent(new Event('session-expired'))
  }
}
export function resetSession() {
  accountEvents.postMessage('changed')
  history.replaceState(null, '', location.pathname)
  location.reload()
}
