<script setup lang="ts">
import { Moon, Sun, Pause, Play } from 'lucide-vue-next'
import { night, paused, reduced } from './scenery'
</script>
<template>
  <div class="scene-controls" role="group" aria-label="海岸背景">
    <button
      type="button"
      :title="night ? '切换到晴日海岸' : '切换到星夜灯塔'"
      :aria-label="night ? '切换到晴日海岸' : '切换到星夜灯塔'"
      @click="night = !night"
    >
      <Sun v-if="night" /><Moon v-else />
    </button>
    <button
      v-if="!reduced"
      type="button"
      :title="paused ? '播放背景动画' : '暂停背景动画'"
      :aria-label="paused ? '播放背景动画' : '暂停背景动画'"
      @click="paused = !paused"
    >
      <Play v-if="paused" /><Pause v-else />
    </button>
  </div>
</template>
<style scoped>
.scene-controls {
  display: inline-flex;
  align-items: center;
  background: #ffffffd9;
  padding: 3px;
  border-radius: 24px;
  box-shadow: 0 2px 8px #163b5412;
  border: 1px solid #c1d6d984;
  color: #20475a;
}
button {
  border-radius: 50%;
  width: 31px;
  height: 31px;
}
button:hover,
button:focus-visible {
  background: #d7f2ef;
  color: #006052;
}
svg {
  width: 16px;
  height: 16px;
  stroke-width: 2;
}
@media (pointer: coarse) {
  button {
    width: 44px;
    height: 44px;
  }
}
</style>
