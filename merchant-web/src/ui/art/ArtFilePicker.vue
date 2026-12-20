
<script setup lang="ts">
import { ref, watch } from 'vue'
import ArtButton from './ArtButton.vue'
import ArtIconButton from './ArtIconButton.vue'
import UiIcon from '../UiIcon.vue'

const props=defineProps<{ label:string; file?:File | null; disabled?:boolean }>()
defineEmits<{change:[event:Event]}>()
const picker=ref<HTMLInputElement>()
watch(()=>props.file,file=>{ if(!file && picker.value) picker.value.value='' })
function clear(){
  if(props.disabled || !picker.value)return
  picker.value.value=''
  picker.value.dispatchEvent(new Event('change',{bubbles:true}))
}
</script>

<template>
  <div class="art-file-picker">
    <input ref="picker" hidden type="file" accept="image/png,image/jpeg" :disabled="disabled" @change="$emit('change',$event)"/>
    <ArtButton plain class="ui-btn" :disabled="disabled" @click="picker?.click()"><UiIcon name="upload"/>{{ label }}</ArtButton>
    <template v-if="file">
      <span role="status" :title="file.name">{{ file.name }}</span>
      <ArtIconButton icon="close" :disabled="disabled" aria-label="移除文件" @click="clear"/>
    </template>
  </div>
</template>

<style scoped>
.art-file-picker { display:flex; align-items:center; gap:8px; flex-wrap:wrap; }
.art-file-picker span { max-width:min(220px,100%); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
</style>
