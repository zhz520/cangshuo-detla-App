
<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import { ElSlider } from 'element-plus/es/components/slider/index'
import 'element-plus/es/components/slider/style/css.mjs'
import ArtButton from './ArtButton.vue'
defineProps<{ src:string; label:string }>()
const player=ref<HTMLAudioElement>()
const playing=ref(false), waiting=ref(false), failed=ref(false)
const position=ref(0), duration=ref(0), volume=ref(100)
function time(seconds:number){
  return Math.floor(seconds/60)+':'+String(Math.floor(seconds%60)).padStart(2,'0')
}
async function toggle(){
  const el=player.value
  if(!el)return
  if(!el.paused){el.pause();return}
  failed.value=false
  waiting.value=true
  try{await el.play()}catch{failed.value=true}finally{waiting.value=false}
}
function seek(next:number | number[]){
  if(player.value && typeof next==='number') player.value.currentTime=next
}
function adjust(next:number | number[]){
  if(player.value && typeof next==='number')player.value.volume=next/100
}
onBeforeUnmount(()=>player.value?.pause())
</script>
<template>
  <div class="art-audio" role="group" :aria-label="label">
    <audio hidden ref="player" :src="src" preload="none"
      @durationchange="duration=Number.isFinite(player?.duration)?player!.duration:0"
      @timeupdate="position=player?.currentTime ?? 0" @playing="playing=true" @pause="playing=false"/>
    <ArtButton :loading="waiting" @click="toggle">{{ playing?'暂停':'播放' }}</ArtButton>
    <ElSlider :model-value="position" :max="duration || 1" :step="0.1" :disabled="!duration"
      aria-label="播放进度" :format-tooltip="time" @change="seek"/>
    <span>{{ time(position) }} / {{ time(duration) }}</span>
    <ElSlider v-model="volume" aria-label="音量" @input="adjust"/>
    <span v-if="failed" role="alert">播放失败，请重试</span>
  </div>
</template>
<style scoped>
.art-audio { display:grid; grid-template-columns:auto minmax(0,1fr) auto 76px; align-items:center; gap:18px; }
.art-audio span { font-size:12px; color:var(--ui-muted); }
.art-audio [role=alert] { grid-column:1/-1; color:var(--ui-danger); }
.art-audio :deep(.el-slider__button) { transform:none; }
@media(max-width:500px) { .art-audio { grid-template-columns:76px 1fr; } }
</style>
