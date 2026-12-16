<script setup lang="ts">
import type { Evidence } from './demo'
defineProps<{ items: Evidence[] }>()
</script>
<template>
  <div class="references">
    <details v-for="(item, i) in items" :key="i">
      <summary>核对原文 · {{ item.filename }} · 第 {{ item.page }} 页 · 片段 {{ item.part }}</summary>
      <small>页内第 {{ item.start }}–{{ item.end }} 字 · 余弦相似度 {{ item.score.toFixed(3) }}</small>
      <div class="prose">{{ item.body }}</div>
    </details>
  </div>
</template>
<style scoped>
.references {
  display: grid;
  gap: 8px;
  margin: 10px 0;
  overflow-wrap: anywhere;
}
.references details {
  margin: 0;
  background: #f5faf9;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 0 14px;
}
.references summary {
  cursor: pointer;
  padding: 12px 0;
  color: #146053;
  font-weight: 600;
}
.references small {
  color: #475965;
}
.references .prose {
  padding: 8px 0 14px;
  max-height: 16em;
  overflow: auto;
}
</style>
