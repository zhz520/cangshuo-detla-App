<script setup lang="ts">
import { ref,onMounted,onBeforeUnmount } from 'vue'
defineProps<{label:string}>()
const emit=defineEmits<{confirm:[password:string];cancel:[]}>()
const box=ref<HTMLDialogElement>(),secret=ref<HTMLInputElement>()
function cancel(){if(secret.value)secret.value.value='';emit('cancel')}
function submit(){
  if(!secret.value?.value)return
  const value=secret.value.value;secret.value.value=''
  emit('confirm',value)
}
onMounted(()=>box.value?.showModal())
onBeforeUnmount(()=>{if(secret.value)secret.value.value='';box.value?.close()})
</script>
<template>
  <dialog ref="box" aria-labelledby="operation-title" class="ui-panel" @cancel.prevent="cancel">
    <form @submit.prevent="submit">
      <h2 id="operation-title">确认操作</h2><p>{{label}}</p>
      <label>当前管理员密码<input ref="secret" required type="password" class="ui-input" autocomplete="current-password" autofocus></label>
      <div class="ui-toolbar">
        <button type="button" class="ui-btn" @click="cancel">取消</button>
        <button type="submit" class="ui-btn ui-btn--primary">确认提交</button>
      </div>
    </form>
  </dialog>
</template>
<style scoped>
dialog{width:min(430px,94vw);margin:auto;padding:24px;color:var(--ui-text);box-shadow:var(--ui-shadow-md)}
dialog::backdrop{background:rgb(15 23 42 / 38%)}
form{display:grid;gap:16px}form h2{margin:0}.ui-input{width:100%;margin-top:6px}.ui-toolbar{justify-content:end}p{overflow-wrap:anywhere}
</style>
