<script setup lang="ts">
import { ref } from 'vue'
import { CheckCircle2, ClipboardList } from 'lucide-vue-next'
import { api, stamp, type ServiceAction, type Ticket } from './demo'
import { editable } from './session'
const props = defineProps<{
  runId: string
  action: ServiceAction
  ticket?: Ticket
  latest: boolean
  disabled: boolean
}>()
const emit = defineEmits<{ created: [ticket: Ticket] }>()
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
    <strong><CheckCircle2 :size="17" />已记录本地工单 · {{ ticket.number }}</strong>
    <p>{{ ticket.reason }}</p>
    <small>{{ ticket.orderNumber }} · {{ stamp(ticket.created) }} · 不会自动退款或联系商家</small>
  </div>
  <form v-else-if="latest && editable" class="ticket-card" @submit.prevent="confirmTicket">
    <strong><ClipboardList :size="18" />确认售后申请</strong>
    <p>{{ action.product }} · {{ action.number }}</p>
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
    <small>仅在本机创建工单。每笔示例订单保留一张，重复确认会返回已有工单。</small>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button class="primary btn" :disabled="busy || disabled || !reason.trim()">
      {{ busy ? '正在提交…' : '确认创建工单' }}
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
