<script setup lang="ts">
import { ref } from 'vue'
import { CheckCircle2, ClipboardList } from 'lucide-vue-next'
import { api, stamp, ticketState, type ServiceAction, type Ticket } from './demo'
import { editable } from './session'
const props = defineProps<{
  runId: string
  action: ServiceAction
  ticket?: Ticket
  latest: boolean
  disabled: boolean
}>()
const emit = defineEmits<{ created: [ticket: Ticket]; refresh: [] }>()
const reason = ref(props.action.reason)
const busy = ref(false),
  error = ref('')
async function confirmTicket() {
  if (busy.value || props.disabled || !props.latest || !reason.value.trim()) return
  busy.value = true
  error.value = ''
  try {
    const result = await api<Ticket>('/tickets/' + props.runId + '/confirm', 'POST', {
      confirmed: true,
      share: true,
      reason: reason.value.trim(),
    })
    emit('created', result)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div v-if="ticket" role="status" class="receipt">
    <strong><CheckCircle2 :size="17" />{{ ticketState[ticket.state] }} · {{ ticket.number }}</strong>
    <p>{{ ticket.reason }}</p>
    <small
      >{{ ticket.orderNumber || '一般咨询' }} · {{ stamp(ticket.updated) }}
      {{ ticket.handler ? ' · ' + ticket.handler : '' }}</small
    >
    <p v-if="ticket.reply"><b>客服回复</b><br />{{ ticket.reply }}</p>
    <small v-else-if="ticket.state === 'LOCAL'"
      >旧工单仅本人可见。可在「工单中心」的「我的工单」确认转交。</small
    >
    <button v-else class="link btn" :disabled="disabled" @click="emit('refresh')">刷新处理进度</button>
  </div>
  <form v-else-if="latest && editable" class="ticket-card" @submit.prevent="confirmTicket">
    <strong><ClipboardList :size="18" />确认转交企业客服</strong>
    <p v-if="action.number">{{ action.product }} · {{ action.number }}</p>
    <p v-if="action.basis">检索记录 · {{ action.basis }}</p>
    <label
      >申请说明<textarea
        v-model="reason"
        :disabled="busy"
        required
        maxlength="500"
        rows="2"
        placeholder="请写明遇到的问题和处理诉求"
      />
    </label>
    <small
      >确认后，本企业所有者和管理员可见你的显示名、说明、关联订单号与商品、上方检索记录。不会分享完整对话或自动退款。{{
        action.number ? '每笔订单限一张工单。' : '一般咨询每个会话限一张，新问题请新建会话。'
      }}</small
    >
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button class="primary btn" :disabled="busy || disabled || !reason.trim()">
      {{ busy ? '正在提交…' : '确认提交工单' }}
    </button>
  </form>
</template>
<style scoped>
.ticket-card,
.receipt {
  max-width: 480px;
  padding: 16px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: #f6fafb;
  margin-bottom: 16px;
  overflow-wrap: anywhere;
}
strong {
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--accent);
}
p {
  margin: 6px 0 10px;
  white-space: pre-wrap;
}
label,
small {
  display: block;
  font-size: 13px;
}
textarea {
  font: inherit;
  padding: 10px;
  border-radius: 10px;
  border: 1px solid var(--line);
  line-height: 1.6;
  display: block;
  resize: vertical;
  width: 100%;
  margin: 6px 0;
}
small {
  color: var(--muted);
}
.btn {
  margin-top: 12px;
  min-height: 44px;
}
</style>
