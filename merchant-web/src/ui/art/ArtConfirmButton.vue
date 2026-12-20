
<script setup lang="ts">
import { ref, watch } from 'vue'
import WorkDialog from '../WorkDialog.vue'
import ArtButton from './ArtButton.vue'
const props=defineProps<{label:string; question:string; disabled?:boolean}>()
const emit=defineEmits<{confirm:[]}>()
const open=ref(false)
watch(()=>[props.question,props.disabled],()=>{ open.value=false })
function confirm(){
  if(!open.value || props.disabled)return
  open.value=false
  emit('confirm')
}
</script>
<template>
  <ArtButton type="danger" plain class="ui-btn ui-btn--danger" :disabled="disabled" @click="open=true">{{ label }}</ArtButton>
  <Teleport v-if="open" to="body">
    <WorkDialog :label="question" @cancel="open=false">
      <div class="ui-toolbar">
        <ArtButton @click="open=false">取消</ArtButton>
        <ArtButton type="danger" :disabled="disabled" @click="confirm">确认{{ label }}</ArtButton>
      </div>
    </WorkDialog>
  </Teleport>
</template>
