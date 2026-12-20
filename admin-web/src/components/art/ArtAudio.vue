<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import { VideoPlay, VideoPause, Mute, Headset } from '@element-plus/icons-vue'
import ArtIconButton from './ArtIconButton.vue'

defineProps<{ src: string }>()
const media = ref<HTMLAudioElement>()
const playing = ref(false)
const failed = ref(false)
const duration = ref(0)
const elapsed = ref(0)
const muted = ref(false)
async function toggle() {
  const audio = media.value
  if (!audio) return
  if (!audio.paused) { audio.pause(); return }
  failed.value = false
  try { await audio.play() }
  catch { if (audio.getAttribute('src')) failed.value = true }
}
function seek(pos: number | number[]) {
  if (media.value && typeof pos === 'number') media.value.currentTime = pos
}
function clock(seconds: number) {
  return Math.floor(seconds / 60) + ':' + String(Math.floor(seconds % 60)).padStart(2, '0')
}
function release() {
  const audio = media.value
  if (!audio?.hasAttribute('src')) return
  audio.pause()
  audio.removeAttribute('src')
  audio.load()
}
onBeforeUnmount(release)
defineExpose({ release })
</script>
<template>
  <div class="art-audio" role="group" aria-label="语音预览">
    <audio ref="media" :src="src" :muted="muted" preload="metadata" controlslist="nodownload"
      @loadedmetadata="duration = media?.duration || 0" @timeupdate="elapsed = media?.currentTime || 0"
      @playing="playing = true" @pause="playing = false" @ended="playing = false"
      @error="failed = true" />
    <ArtIconButton :icon="playing ? VideoPause : VideoPlay" :aria-label="playing ? '暂停' : '播放'" @click="toggle" />
    <ElSlider :model-value="elapsed" :step="0.01" :max="duration || 1" :disabled="!duration"
      aria-label="播放进度" :show-tooltip="false" @input="seek" />
    <span class="time">{{ clock(elapsed) }} / {{ clock(duration) }}</span>
    <ArtIconButton :icon="muted ? Mute : Headset" :aria-label="muted ? '取消静音' : '静音'" @click="muted = !muted" />
    <span v-if="failed" role="alert">无法播放</span>
  </div>
</template>
<style scoped>
.art-audio {
  display: flex; gap: 12px; align-items: center; flex-wrap: wrap; max-width: min(100%, 430px);
  padding: 6px 10px; margin: 12px 0; border: 1px solid var(--line); border-radius: var(--radius);
}
.art-audio .el-slider { flex: 1; min-width: 58px; --el-slider-button-size: 12px; --el-slider-height: 4px; }
.art-audio :deep(.el-slider__button) { transform: none !important; }
.time { font-size: 12px; color: var(--muted); font-variant-numeric: tabular-nums; }
[role=alert] { color: var(--danger); }
</style>
