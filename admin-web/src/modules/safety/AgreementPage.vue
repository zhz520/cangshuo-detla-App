<script setup lang="ts">
import { onMounted,ref } from 'vue'
import { agreements,type Copy } from './contracts.ts'
import { useDesk } from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'
const {write,error,notice,busy,confirm,prepare,read,load,commit}=useDesk('A11')
const data=ref<ReturnType<typeof agreements>>(),terms=ref(''),privacy=ref(''),resign=ref(false)
function edit(value?:Copy){
  terms.value=value?.terms??'';privacy.value=value?.privacy??'';resign.value=value?.resign===true
}
function refresh(){
  return load(()=>read('/ops/publishing/agreements',agreements),d=>{
    data.value=d;edit(d.agreement.history[0]?.value??d.agreement.active)
  })
}
onMounted(refresh)
function save(draft:boolean){
  const b=data.value?.agreement
  if(!b||!terms.value.trim()||!privacy.value.trim()){error.value='请补全两份协议正文。';return}
  prepare('/ops/publishing/agreements',{seq:b.seq,expected:b.revision,draft,
    value:{terms:terms.value,privacy:privacy.value,resign:resign.value}},
    draft?'保存两份协议草稿，不改变客户端正文':'发布第 '+(b.revision+1)+' 版正文。'+
    (resign.value?'要求全部用户重新确认，旧推送授权不再有效。':'保留原同意版本，不要求已同意用户重签。'))
}
</script>
<template>
  <main class="ui-page">
    <header class="ui-page-head"><div><h1>协议与隐私政策</h1><p>两份正文同步发布，保留每次修改记录。</p></div>
      <button class="ui-btn" :disabled="busy" @click="refresh">刷新</button>
    </header>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p><p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <section v-if="data" class="ui-panel">
      <div class="ui-grid">
        <dl><dt>线上正文</dt><dd>{{data.agreement.revision?'第 '+data.agreement.revision+' 版':'尚未在总控发布'}}</dd></dl>
        <dl><dt>客户端同意版本</dt><dd>{{data.consentVersion}}</dd></dl>
      </div>
      <div class="ui-grid">
        <label>用户协议<textarea v-model="terms" class="ui-input" rows="14" maxlength="7500" :readonly="!write||busy"></textarea>{{terms.length}} / 7500</label>
        <label>隐私政策<textarea v-model="privacy" class="ui-input" rows="14" maxlength="7500" :readonly="!write||busy"></textarea>{{privacy.length}} / 7500</label>
      </div>
      <label v-if="write"><input v-model="resign" type="checkbox" :disabled="busy"> 发布后要求重新同意（涉及收集范围或用途变更时请勾选）</label>
      <div class="ui-toolbar">
        <button v-if="data.agreement.active" class="ui-btn" :disabled="busy" @click="edit(data.agreement.active)">载入线上正文</button>
        <button v-if="write" class="ui-btn" :disabled="busy" @click="save(true)">保存草稿</button>
        <button v-if="write" class="ui-btn ui-btn--primary" :disabled="busy" @click="save(false)">发布新版本</button>
      </div>
    </section>
    <section v-if="data?.agreement.history.length" class="ui-panel">
      <h2>最近修改</h2>
      <div class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>记录</th><th>同意版本</th><th>时间（UTC）</th><th>操作</th></tr></thead>
        <tbody><tr v-for="h in data.agreement.history" :key="h.seq"><td>{{h.revision?'已发布 · '+h.revision:'草稿'}}</td>
          <td>{{h.value.version??(h.value.resign?'计划重签':'保留原版本')}}</td>
          <td>{{h.createdAt.slice(0,16).replace('T',' ')}}</td><td><button class="ui-btn ui-btn--quiet" :disabled="busy" @click="edit(h.value)">载入正文</button></td>
        </tr></tbody>
      </table></div>
    </section>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
.ui-grid{margin-bottom:18px}
textarea{width:100%;display:block;margin:6px 0;resize:vertical;line-height:1.7}
.ui-toolbar{margin-top:18px}
</style>
