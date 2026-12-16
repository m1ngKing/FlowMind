<script setup lang="ts">
import { computed } from 'vue'
const props = defineProps<{ data: number[]; id: string }>()
const path = computed(() => {
  const dx = 120 / (props.data.length - 1)
  const lo = Math.min(...props.data)
  const range = Math.max(...props.data) - lo || 1
  const ys = props.data.map((t) => 34 - ((t - lo) / range) * 29)
  return ys.reduce(
    (d, y, i) =>
      i === 0
        ? 'M0 ' + y
        : d +
          ' C' +
          (i - 0.5) * dx +
          ' ' +
          ys[i - 1] +
          ' ' +
          (i - 0.5) * dx +
          ' ' +
          y +
          ' ' +
          i * dx +
          ' ' +
          y,
    '',
  )
})
</script>
<template>
  <svg viewBox="0 0 120 46" preserveAspectRatio="none" aria-hidden="true">
    <defs>
      <linearGradient :id="id" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0" stop-color="currentColor" stop-opacity=".23" />
        <stop offset="1" stop-color="currentColor" stop-opacity="0" />
      </linearGradient>
    </defs>
    <path :d="path + ' V46 H0Z'" :fill="'url(#' + id + ')'" />
    <path
      :d="path"
      pathLength="1"
      stroke="currentColor"
      stroke-width="2.2"
      vector-effect="non-scaling-stroke"
      fill="none"
    />
  </svg>
</template>
