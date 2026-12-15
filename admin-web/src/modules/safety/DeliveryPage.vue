<script setup lang="ts">
import { computed,ref,onMounted } from 'vue'
import { platforms,versions,domains,health,type Platform,type Release } from './contracts.ts'
import { useDesk } from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'

const {write,error,notice,busy,confirm,prepare,read,load,commit}=useDesk('A10')
const releases=ref<ReturnType<typeof versions>>(),display=ref<ReturnType<typeof domains>>()
const client=ref<Platform>('APP_ANDROID'),form=ref<Release>(),force=ref(false),addHost=ref('')
const board=computed(()=>releases.value?.clients.find(x=>x.key===client.value))
const pool=computed(()=>display.value?.pool.active?.origins??[])
const available=computed(()=>display.value?.owned.filter(x=>!pool.value.includes(x.host))??[])
function status(host:string){return display.value?.owned.find(x=>x.host===host)?.state}
function edit(row?:Release){
  force.value=(row?.minimumCode??0)>0
  form.value=row?{...row}:{client:client.value,latestCode:Math.max(1,board.value?.active?.latestCode??0,client.value==='APP_ANDROID'?releases.value?.androidFloor??0:0),
    latestName:'',minimumCode:0,rolloutBps:10000,notes:''}
}
function choose(key:Platform){
  client.value=key
  edit(board.value?.history[0]?.value??board.value?.active)
}
function refresh(){
  return load(()=>Promise.all([read('/ops/publishing/versions',versions),read('/ops/publishing/domains',domains)]),
    ([apps,hosts])=>{releases.value=apps;display.value=hosts;addHost.value='';choose(client.value)})
}
onMounted(refresh)
function save(draft:boolean){
  const x=form.value,b=board.value
  if(!x||!b||x.client!==client.value)return
  const value={...x,minimumCode:force.value?x.minimumCode:0}
  if(!x.notes.trim()||!x.latestName||!Number.isInteger(x.latestCode)||x.latestCode<1||
    !Number.isInteger(x.rolloutBps)||x.rolloutBps<0||x.rolloutBps>10000||
    (force.value&&(!Number.isInteger(x.minimumCode)||x.minimumCode<1||x.minimumCode>x.latestCode||x.rolloutBps!==10000))){
    error.value='请核对版本和更新说明。强更需全量发布，最低版本码应在 1 与最新版本码之间。';return
  }
  const title=platforms[client.value]+' '+x.latestName+'（'+x.latestCode+'）'
  prepare('/ops/publishing/versions',{expected:b.revision,seq:b.seq,draft,value},draft?'保存 '+title+' 草稿，不改变线上策略':
    '发布 '+title+'，灰度 '+x.rolloutBps/100+'%，'+(force.value?'开启强制更新，最低版本码 '+x.minimumCode:'关闭强制更新'))
}
function changePool(origins:string[],action:string){
  const b=display.value?.pool
  if(!b)return
  prepare('/ops/publishing/domains',{expected:b.revision,seq:b.seq,draft:false,value:{origins}},
    action+'。'+(origins.length?'主域名：'+origins[0]:'移除末个域名后将停止提供 H5 分享地址。'))
}
</script>
<template>
  <main class="ui-page">
    <header class="ui-page-head">
      <div><h1>版本与域名</h1><p>独立发布各端更新策略，管理 H5 分享地址。</p></div>
      <button class="ui-btn" :disabled="busy" @click="refresh">刷新</button>
    </header>
    <p v-if="error" role="alert" class="ui-error">{{error}}</p>
    <p v-if="notice" role="status" class="ui-status">{{notice}}</p>
    <div class="ui-grid">
      <section v-for="(name,key) in platforms" :key="key" class="ui-panel">
        <dl><dt>{{name}}</dt><dd>{{releases?.clients.find(c=>c.key===key)?.active?.latestName||'尚未发布'}}</dd></dl>
        <div class="ui-toolbar"><span>{{releases?.clients.find(c=>c.key===key)?.active?.minimumCode?'强更开启':'强更关闭'}}</span>
          <button class="ui-btn" :class="{'ui-btn--primary':key===client}" :disabled="busy" @click="choose(key)">{{key===client?'当前平台':'查看版本'}}</button>
        </div>
      </section>
    </div>
    <section v-if="board&&form" class="ui-panel">
      <h2>{{platforms[client]}} 版本策略</h2>
      <form @submit.prevent="save(false)">
        <fieldset :disabled="busy||!write">
          <div class="ui-grid">
            <label>版本名称<input v-model.trim="form.latestName" class="ui-input" required maxlength="31" placeholder="如 1.2.0"></label>
            <label>最新版本码<input v-model.number="form.latestCode" class="ui-input" type="number" min="1" max="2147483647" required></label>
            <label>发布范围（万分比）<input v-model.number="form.rolloutBps" class="ui-input" type="number" min="0" max="10000" required></label>
            <label v-if="force">最低版本码<input v-model.number="form.minimumCode" class="ui-input" type="number" min="1" :max="form.latestCode" required></label>
          </div>
          <label>更新说明<textarea v-model.trim="form.notes" class="ui-input" required rows="4" maxlength="600"></textarea></label>
          <label><input v-model="force" type="checkbox"> 开启强制更新（要求全量发布）</label>
          <div v-if="write" class="ui-toolbar">
            <button type="button" class="ui-btn" @click="edit()">新增版本</button>
            <button type="button" class="ui-btn" @click="save(true)">保存草稿</button>
            <button class="ui-btn ui-btn--primary" type="submit">发布策略</button>
          </div>
        </fieldset>
      </form>
      <div v-if="board.history.length" class="ui-table-wrap">
        <table class="ui-table"><thead><tr><th>记录</th><th>版本</th><th>灰度</th><th>强更</th><th>时间（UTC）</th><th>操作</th></tr></thead>
          <tbody><tr v-for="h in board.history" :key="h.seq">
            <td>{{h.revision?'已发布 · '+h.revision:'草稿'}}</td><td>{{h.value.latestName}} · {{h.value.latestCode}}</td>
            <td>{{h.value.rolloutBps/100}}%</td><td>{{h.value.minimumCode?'最低 '+h.value.minimumCode:'关闭'}}</td>
            <td>{{h.createdAt.slice(0,16).replace('T',' ')}}</td><td><button class="ui-btn ui-btn--quiet" :disabled="busy" @click="edit(h.value)">{{write?'载入编辑':'查看'}}</button></td>
          </tr></tbody></table>
      </div>
    </section>
    <section v-if="display" class="ui-panel">
      <h2>H5 分享域名</h2>
      <p>只可从已核验归属的 HTTPS 域名中选择。主域名需有最近 120 秒内的健康记录，异常时按顺序回退。</p>
      <div v-if="write" class="ui-toolbar">
        <select v-model="addHost" aria-label="可用域名" class="ui-input"><option value="">选择已核验域名</option>
          <option v-for="h in available" :key="h.host" :value="h.host">{{h.host}} · {{health[h.state]}}</option></select>
        <button class="ui-btn" :disabled="busy||!addHost||pool.length>=8||status(pool[0]??addHost)!=='HEALTHY'"
          @click="changePool([...pool,addHost],'添加 '+addHost)">添加域名</button>
      </div>
      <p v-if="!display.owned.length" class="ui-empty">未配置自有分享域名，不能添加外部地址。</p>
      <div v-if="pool.length" class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>用途</th><th>域名</th><th>监测</th><th v-if="write">操作</th></tr></thead>
        <tbody><tr v-for="(host,i) in pool" :key="host">
          <td>{{i?'备用 '+i:'主域名'}}</td><td>{{host}}</td><td>{{health[status(host)??'NOT_VERIFIABLE']}}</td>
          <td v-if="write" class="ui-toolbar">
            <button v-if="i" class="ui-btn" :disabled="busy||status(host)!=='HEALTHY'" @click="changePool([host,...pool.filter(h=>h!==host)],'切换主域名')">设为主域名</button>
            <button class="ui-btn ui-btn--danger" :disabled="busy" @click="changePool(pool.filter(h=>h!==host),'移除 '+host)">移除</button>
          </td>
        </tr></tbody>
      </table></div>
      <button v-if="write&&pool.length" class="ui-btn ui-btn--danger" :disabled="busy" @click="changePool([],'清空域名池')">停用全部分享域名</button>
    </section>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
fieldset{border:0;min-width:0;margin:0;padding:0;display:grid;gap:16px}
fieldset .ui-input{width:100%;margin-top:6px;display:block}
.ui-panel p,.ui-grid .ui-toolbar span{color:var(--ui-muted);font-size:13px}
.ui-toolbar,.ui-table-wrap,.ui-panel>.ui-btn{margin-top:14px}
.ui-grid .ui-toolbar{justify-content:space-between}
.ui-table td.ui-toolbar{margin:0}
textarea{resize:vertical}
</style>
