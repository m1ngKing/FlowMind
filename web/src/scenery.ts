import { computed, ref, watch } from 'vue'

const systemMotion = matchMedia('(prefers-reduced-motion: reduce)')
export const reduced = ref(systemMotion.matches)
systemMotion.addEventListener('change', (event) => {
  reduced.value = event.matches
})
function preference(key: string) {
  const value = ref(false)
  try {
    value.value = localStorage.getItem(key) === '1'
  } catch {
    /* Private browsing can disable storage. */
  }
  watch(value, (enabled) => {
    try {
      localStorage.setItem(key, enabled ? '1' : '0')
    } catch {
      /* In-memory only. */
    }
  })
  return value
}
export const night = preference('flowmind.coast.night')
export const paused = preference('flowmind.coast.paused')
export const still = computed(() => paused.value || reduced.value)
watch(
  [night, still],
  ([dark, quiet]) => {
    document.documentElement.classList.toggle('night', dark)
    document.documentElement.classList.toggle('still', quiet)
  },
  { immediate: true },
)
