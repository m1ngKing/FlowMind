<script setup lang="ts">
import { ref } from 'vue'
import { PackageOpen, Truck, X, ReceiptText, Headset } from 'lucide-vue-next'
import { api, type Ticket, stamp } from './demo'
import { editable } from './session'
type Order = { number: string; product: string; total: number; state: string }
defineProps<{ tickets: Ticket[]; disabled: boolean; waiting: boolean }>()
const emit = defineEmits<{ draft: [text: string]; refresh: [] }>()
const dialog = ref<HTMLDialogElement>()
const orders = ref<Order[]>([])
const busy = ref(false),
  error = ref('')
async function load(generate = false) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    orders.value = generate
      ? await api<Order[]>('/orders/examples', 'POST')
      : await api<Order[]>('/orders')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
function open() {
  dialog.value?.showModal()
  emit('refresh')
  void load()
}
function draft(text: string) {
  dialog.value?.close()
  emit('draft', text)
}
</script>
<template>
  <button class="picker" :disabled="disabled" @click="open"><PackageOpen :size="17" />示例订单</button>
  <dialog class="orders" ref="dialog" aria-labelledby="order-title">
    <div class="dialog-title">
      <h2 id="order-title">我的示例订单</h2>
      <button type="button" class="icon" aria-label="关闭订单" @click="dialog?.close()"><X /></button>
    </div>
    <p>选择操作后会填入对话框，由你发送。订单和物流为本机示例，确认提交的工单会进入企业客服队列。</p>
    <p v-if="busy" role="status">正在读取订单…</p>
    <div v-else-if="error" role="alert" class="error">
      {{ error }} <button class="link" @click="load()">重试</button>
    </div>
    <div v-else-if="!orders.length" class="seed">
      <PackageOpen :size="34" />
      <p>生成两笔订单，体验运输中和已签收两种状态。</p>
      <button class="primary btn" @click="load(true)">生成示例订单</button>
    </div>
    <article v-for="o in orders" :key="o.number" v-else>
      <div class="dialog-title">
        <strong>{{ o.product }}</strong
        ><span>{{ o.state }}</span>
      </div>
      <p>{{ o.number }} · ¥{{ o.total.toFixed(2) }}</p>
      <div class="actions">
        <button
          class="btn"
          :class="waiting ? 'primary' : 'secondary'"
          @click="draft(waiting ? o.number : '查询订单 ' + o.number)"
        >
          <ReceiptText />{{ waiting ? '填入订单号' : '查订单' }}
        </button>
        <button class="secondary btn" @click="draft('查询 ' + o.number + ' 的物流')">
          <Truck />查物流
        </button>
        <button v-if="editable" class="secondary btn" @click="draft('为 ' + o.number + ' 申请售后')">
          <Headset />申请售后
        </button>
      </div>
      <template v-for="t in tickets" :key="t.number"
        ><p v-if="t.orderNumber === o.number" class="ticket-info">
          工单 {{ t.number }} · 已记录于 {{ stamp(t.created) }}<br />{{ t.reason }}
        </p></template
      >
    </article>
  </dialog>
</template>
<style scoped>
.picker {
  border-radius: 10px;
  background: var(--tint);
  color: var(--accent);
  font-weight: 600;
  min-height: 38px;
  padding: 0 12px;
}
.orders {
  margin: auto;
  width: min(510px, 94vw);
  max-height: 88dvh;
  padding: 22px;
  color: var(--ink);
  border-radius: 20px;
  background: white;
  font-size: 14px;
  overflow-wrap: anywhere;
}
.orders p {
  font-size: 13px;
  color: var(--muted);
  line-height: 1.7;
  margin: 8px 0 14px;
}
.orders article {
  border-top: 1px solid var(--line);
  padding: 16px 0 6px;
}
.orders article span,
.seed,
.orders .ticket-info {
  color: var(--accent);
}
.orders article span {
  font-size: 13px;
}
.orders .actions {
  flex-wrap: wrap;
  gap: 8px;
}
.orders .btn {
  font-size: 13px;
  min-height: 44px;
  padding: 0 12px;
}
.seed {
  text-align: center;
  padding: 24px 0;
}
@media (max-width: 600px) {
  .picker {
    min-height: 44px;
  }
  .orders {
    padding: 16px;
  }
  .orders .btn {
    padding: 0 9px;
    gap: 5px;
  }
}
</style>
