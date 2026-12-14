<script setup lang="ts">
import { ref } from 'vue'
const props=defineProps<{label?:string;permission:string;intent:string;requestKey:string;busy?:boolean;submit:(proof:string)=>void|Promise<void>}>()
const emit=defineEmits<{cancel:[]}>()
const input=ref<HTMLInputElement|null>(null)
const error=ref('')
async function confirm(){
  if(props.busy||!input.value)return
  const value=input.value.value.trim()
  input.value.value=''
  if(value.length>4096||!/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/.test(value)){
    error.value='请输入独立签署器出具的有效证明。'
    return
  }
  error.value=''
  try{await props.submit(value)}
  catch{error.value='提交未获确认。若需重试，请为同一请求出具有效证明。'}
}
function cancel(){
  if(input.value)input.value.value=''
  error.value=''
  emit('cancel')
}
</script>
<template>
  <form class="ui-panel admin-proof" @submit.prevent="confirm">
    <strong>{{ label||'提交独立证明' }}</strong>
    <dl>
      <dt>权限</dt><dd><code>{{permission}}</code></dd>
      <dt>签署意图</dt><dd><code>{{intent}}</code></dd>
      <dt>请求标识</dt><dd><code>{{requestKey}}</code></dd>
    </dl>
    <label>独立签署证明 <input ref="input" type="password" class="ui-input" autocomplete="off"
      autocapitalize="off" spellcheck="false" maxlength="4096" :disabled="busy"></label>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
    <div class="ui-toolbar">
      <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">验证并提交</button>
      <button class="ui-btn" type="button" :disabled="busy" @click="cancel">取消</button>
    </div>
  </form>
</template>
<style scoped>
.admin-proof{display:grid;gap:12px}
.admin-proof dl{display:grid;grid-template-columns:max-content minmax(0,1fr);gap:6px;margin:0}
.admin-proof dd{margin:0;overflow-wrap:anywhere}
</style>
