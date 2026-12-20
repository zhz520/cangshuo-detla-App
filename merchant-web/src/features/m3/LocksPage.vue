<script setup lang="ts">
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElTag } from 'element-plus/es/components/tag/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { formatCents } from '../../core/decimal'
import { activeLocks, usefulError } from './data'
import { lockExpiry, useLockClock } from './lockTime'
import LockForm from './LockForm.vue'

const { remaining, start, stop } = useLockClock()
const { api, can, session, navigate } = useMerchant()
const rows = ref<ReturnType<typeof activeLocks>>([])
const tableSize = ref<'small' | 'default' | 'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const query=ref(''), mode=ref('')
const visible=computed(()=>rows.value.filter(row=>row.bossShortId.includes(query.value.trim())
  && (!mode.value || (mode.value==='converted' ? row.orders!=='0' : row.orders==='0'))))
const error = ref('')
const busy = ref(false)
const available = computed(() => !!session.value && can('cs.lock'))
let scope: AbortController | undefined

function cancel() { scope?.abort(); scope = undefined }
async function load() {
  cancel()
  stop()
  rows.value = []
  error.value = ''
  busy.value = false
  if (!available.value) return
  const request = new AbortController()
  scope = request
  busy.value = true
  try {
    const result = await api.get('/cs-locks/my-active', { decode: activeLocks, signal: request.signal })
    if (scope === request && !request.signal.aborted) {
      rows.value = result
      if(result.length) start()
    }
  } catch (e) {
    if (scope === request && !request.signal.aborted) error.value = usefulError(e, '无法读取当前锁客。')
  } finally { if (scope === request) busy.value = false }
}
watch(() => [session.value?.epoch, session.value?.status, can('cs.lock')] as const, load, { immediate: true, flush: 'sync' })
onBeforeUnmount(cancel)
</script>

<template>
  <section v-if="available" class="ui-page">
    <header class="art-card-header ui-page-head">
      <div><h1>锁客归因</h1></div>
      <div class="ui-toolbar">
        <ArtButton v-if="can('cs.rank')" class="ui-btn" @click="navigate('m3.performance')">查看客服业绩</ArtButton>
        <ArtButton v-if="session?.status==='OFF_DUTY' && can('staff.duty')" class="ui-btn" @click="navigate('m1.home')">去上班</ArtButton>
        <ArtButton class="ui-btn" :disabled="busy" @click="load">刷新</ArtButton>
      </div>
    </header>
    <section class="art-card ui-panel"><h2>锁定老板 · 5 小时归因</h2><LockForm @locked="query='';mode='';load()" /></section>
    <section class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="我当前锁定的老板"
        :loading="busy"
        @refresh="load"
      />
      <ArtLoading v-if="busy"/>
      <ElAlert v-else-if="error" class="ui-error" type="error" :closable="false"><template #title>{{ error }}</template></ElAlert>
      <ArtEmpty v-else-if="!rows.length">没有生效中的锁客</ArtEmpty>
      <template v-else>
      <div class="ui-toolbar">
        <ElInput type="search" clearable v-model="query" class="art-input" inputmode="numeric" maxlength="8" placeholder="搜索老板短 ID" aria-label="搜索老板短 ID" autocomplete="off"/>
        <ElSelect v-model="mode" class="art-select" aria-label="成交情况" :empty-values="[null,undefined]">
          <ElOption value="" label="全部成交状态"/><ElOption value="converted" label="已有成交"/><ElOption value="pending" label="尚未成交"/>
        </ElSelect>
        <span class="ui-caption">匹配 {{ visible.length }} / {{ rows.length }}</span>
      </div>
      <ArtEmpty v-if="!visible.length">没有符合筛选条件的锁客</ArtEmpty>
      <div v-else class="ui-table-wrap">
        <ArtTable :data="visible" row-key="id" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
          { prop:'bossShortId', label:'老板短 ID', minWidth:112 },
          { prop:'remainingSeconds', label:'剩余时间', minWidth:96 },
          { prop:'expireAt', label:'到期时间（上海）', minWidth:164 },
          { prop:'orders', label:'成交单数', minWidth:96 },
          { prop:'netCents', label:'归因业绩', minWidth:96, align:'right' },
        ]">
          <template #bossShortId="{ row:row }">{{ row.bossShortId }}</template>
          <template #remainingSeconds="{ row:row }"><ElTag disable-transitions class="ui-badge" :class="remaining(row.remainingSeconds)?'ui-badge--accent':'ui-badge--orange'">{{ remaining(row.remainingSeconds)??'临近到期，请刷新' }}</ElTag></template>
          <template #expireAt="{ row:row }">{{ lockExpiry(row.expireAt) }}</template>
          <template #orders="{ row:row }">{{ row.orders }}</template>
          <template #netCents="{ row:row }">¥{{ formatCents(row.netCents) }}</template>
        </ArtTable>
      </div>
      </template>
    </section>
  </section>
</template>
