<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import {onBeforeUnmount,ref,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {readableError} from '../../core/api'
import {endpoint,pageFor,type Page,type Row} from './catalog'
const props=defineProps<{club:string;kind:'products'|'assets'|'categories';label:string;roots?:boolean;platformOnly?:boolean;voice?:boolean;rasterOnly?:boolean;exclude?:string;initial?:string;optional?:boolean}>()
const value=defineModel<string>({required:true})
const {api}=useAdmin()
const open=ref(false),busy=ref(false),error=ref(''),page=ref(1),data=ref<Page>(),name=ref(props.initial||'')
let ctrl:AbortController|undefined
async function load(n:number){
  ctrl?.abort()
  const c=ctrl=new AbortController()
  busy.value=true;error.value='';page.value=n;data.value=undefined
  try{
    const result=await api.get(endpoint(props.club,props.kind),{query:{page:n},signal:c.signal,decode:pageFor(props.club,n)})
    if(!c.signal.aborted)data.value=result
  }catch(e){if(!c.signal.aborted)error.value=readableError(e)}finally{if(!c.signal.aborted)busy.value=false}
}
function available(r:Row){
  return r.id!==props.exclude&&(props.kind!=='assets'||((!props.platformOnly||r.platformOwned)&&(props.voice?r.mime==='audio/wav':props.rasterOnly?['image/jpeg','image/png'].includes(r.mime):r.mime.startsWith('image/'))))&&
    (!props.roots||!r.parentId)&&(props.kind!=='categories'||r.active)&&(props.kind!=='products'||r.android)
}
function choose(row?:Row){name.value=row?.title||'';value.value=row?.id||'';open.value=false}
watch(open,show=>{if(show)void load(1);else ctrl?.abort()})
onBeforeUnmount(()=>ctrl?.abort())
</script>
<template>
  <section class="picker">
    <div class="ui-toolbar">
      <strong>{{ label }}</strong>
      <ArtButton native-type="button" class="ui-btn" :aria-expanded="open" @click="open=!open">{{ open?'收起':value?'更换':'选择' }}</ArtButton>
      <span v-if="value">{{ name }} #{{ value }}</span>
      <ArtButton link v-if="value&&optional" native-type="button" class="ui-btn ui-btn--quiet" @click="choose()">清除</ArtButton>
    </div>
    <div v-if="open" class="choices">
      <p v-if="error" class="ui-error">{{ error }}</p>
      <ArtLoading v-else-if="busy" />
      <template v-else-if="data">
        <ArtButton v-for="r in data.items.filter(available)" :key="r.id" native-type="button" class="ui-btn"
          @click="choose(r)">{{ r.parentTitle?r.parentTitle+' / ':'' }}{{ r.title }} · {{ r.id }}</ArtButton>
        <p v-if="!data.items.some(available)">本页没有可选记录。</p>
      </template>
      <div class="ui-toolbar">
        <ArtButton native-type="button" class="ui-btn" :disabled="busy||page===1" @click="load(page-1)">上一页</ArtButton>
        <span>{{ page }}</span>
        <ArtButton native-type="button" class="ui-btn" :disabled="busy||!data?.more" @click="load(page+1)">下一页</ArtButton>
      </div>
    </div>
  </section>
</template>
<style scoped>
.picker,.choices {display:grid;gap:10px;overflow-wrap:anywhere}
.choices {max-height:240px;overflow:auto;padding:8px;border:1px solid var(--ui-line);border-radius:var(--ui-radius-sm)}
.choices>.ui-btn {justify-content:flex-start;white-space:normal;text-align:left}
</style>
