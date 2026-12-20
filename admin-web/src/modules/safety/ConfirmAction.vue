<script setup lang="ts">
import ArtField from '../../components/art/ArtField.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtSecureDialog from '../../components/art/ArtSecureDialog.vue'
import { ref,onMounted,onBeforeUnmount } from 'vue'
defineProps<{label:string}>()
const emit=defineEmits<{confirm:[password:string];cancel:[]}>()
const box=ref<InstanceType<typeof ArtSecureDialog>>(),secret=ref<HTMLInputElement>()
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
  <ArtSecureDialog ref="box" aria-labelledby="operation-title" class="ui-panel" @cancel.prevent="cancel">
    <ArtForm @submit.prevent="submit">
      <h2 id="operation-title">确认操作</h2><p>{{label}}</p>
      <label>当前管理员密码<ArtField secret><input ref="secret" required type="password" autocomplete="current-password" autofocus /></ArtField></label>
      <div class="ui-toolbar">
        <ArtButton native-type="button" class="ui-btn" @click="cancel">取消</ArtButton>
        <ArtButton type="primary" native-type="submit" class="ui-btn ui-btn--primary">确认提交</ArtButton>
      </div>
    </ArtForm>
  </ArtSecureDialog>
</template>
<style scoped>
dialog{width:min(430px,94vw);margin:auto;padding:24px;color:var(--ui-text);box-shadow:var(--ui-shadow-md)}
dialog::backdrop{background:rgb(15 23 42 / 38%)}
form{display:grid;gap:16px}form h2{margin:0}.art-control{width:100%;margin-top:6px}.ui-toolbar{justify-content:end}p{overflow-wrap:anywhere}
</style>
