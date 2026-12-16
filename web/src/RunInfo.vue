<script setup lang="ts">
import References from './References.vue'
import { type Run, mode, stamp } from './demo'
defineProps<{ run: Run }>()
</script>
<template>
  <div class="runinfo">
    <p>
      {{ stamp(run.started) }} · {{ run.version ? '版本 v' + run.version : '草稿' }} ·
      {{ run.elapsedMs }} ms · {{ run.answer.tokens ?? '未返回' }} Token
    </p>
    <div v-if="run.answer.source" class="citation">引用资料 · {{ run.answer.source }}</div>
    <References v-if="run.answer.evidence?.length" :items="run.answer.evidence" />
    <details :open="!!run.error && run.error !== '已停止'">
      <summary>
        执行步骤 · {{ run.answer.steps.length }}　{{
          run.error ? (run.error === '已停止' ? '已停止' : '未完成') : mode[run.answer.mode]
        }}
      </summary>
      <ol class="steps">
        <li
          v-for="(step, i) of run.answer.steps"
          :key="i"
          :class="{ error: run.error && i === run.answer.steps.length - 1 }"
        >
          <span>{{ step.elapsedMs }} ms</span><b>{{ step.name }}</b>
          <div class="prose">{{ step.detail }}</div>
        </li>
      </ol>
      <small>运行编号 {{ run.id }}</small>
    </details>
  </div>
</template>
