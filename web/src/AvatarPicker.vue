<script setup lang="ts">
import { ref } from 'vue'
import { Camera } from 'lucide-vue-next'

const props = defineProps<{ name: string; busy: boolean }>()
const photo = defineModel<string>({ required: true })
const picker = ref<HTMLInputElement>()
const reading = ref(false)
const error = ref('')
const emit = defineEmits<{ reading: [value: boolean] }>()

async function choose() {
  const input = picker.value
  const file = input?.files?.[0]
  if (!input || !file) return
  input.value = ''
  error.value = ''
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    error.value = '请选择 JPG、PNG 或 WebP 图片'
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    error.value = '图片过大，请选择不超过 5 MB 的图片'
    return
  }
  reading.value = true
  emit('reading', true)
  const url = URL.createObjectURL(file)
  try {
    const image = new Image()
    image.src = url
    await image.decode()
    if (!input.isConnected) return
    const w = image.naturalWidth, h = image.naturalHeight
    const side = Math.min(w, h)
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = 192
    const ctx = canvas.getContext('2d')!
    ctx.fillStyle = 'white'
    ctx.fillRect(0, 0, 192, 192)
    ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(image, (w-side)/2, (h-side)/2, side, side, 0, 0, 192, 192)
    photo.value = canvas.toDataURL('image/jpeg', 0.88)
  } catch {
    error.value = '无法读取这张图片，请换一张试试'
  } finally {
    URL.revokeObjectURL(url)
    reading.value = false
    if (input.isConnected) emit('reading', false)
  }
}
</script>

<template>
  <div class="photo-row">
    <input ref="picker" type="file" accept="image/jpeg,image/png,image/webp"
      aria-label="选择头像图片" style="display:none" @change="choose" />
    <button type="button" class="portrait" aria-label="选择头像" :disabled="props.busy || reading" @click="picker?.click()">
      <img v-if="photo" :src="photo" alt="头像预览" />
      <span v-else>{{ name.trim().slice(0,1).toUpperCase() || '我' }}</span>
      <Camera :size="26" />
    </button>
    <div>
      <button class="link" type="button" :disabled="busy || reading" @click="picker?.click()">
        {{ reading ? '处理中…' : photo ? '更换头像' : '上传头像' }}
      </button>
      <button v-if="photo" class="remove-photo" type="button" :disabled="busy || reading" @click="photo = ''; error = ''">移除头像</button>
      <small>JPG、PNG 或 WebP，最大 5 MB</small>
      <small>图片将居中裁剪</small>
    </div>
  </div>
  <p v-if="error" class="error" role="alert">{{ error }}</p>
</template>

<style scoped>
.photo-row { display:flex; align-items:center; gap:18px; background:var(--surf); padding:14px; border-radius:16px }
.portrait { width:76px; height:76px; flex:none; position:relative; border-radius:50%; color:var(--accent); background:var(--wash); font-size:28px; font-weight:600; box-shadow:0 0 0 3px white }
.portrait img { width:100%; height:100%; border-radius:50% }
.portrait svg { position:absolute; right:-2px; bottom:-1px; color:white; background:var(--action); padding:4px; border:2px solid white; border-radius:50% }
.photo-row small { display:block; font-size:12px; color:var(--muted); line-height:1.7 }
.remove-photo { color:var(--muted); margin-left:14px; font-size:13px }
.remove-photo:hover { color:var(--ink) }
</style>
