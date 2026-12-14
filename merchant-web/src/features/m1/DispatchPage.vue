<script setup lang="ts">
import { ref, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { formatCents } from '../../core/decimal.ts'
import { dispatch, dispatchDraft, endpoints, message, receipt } from './contracts.ts'
import { useAction, useRead } from './useM1.ts'

const { api, session, can } = useMerchant()
const state = useRead(signal => api.get(endpoints.voice, { decode: dispatch, signal }), () => can('dispatch.write'))
const action = useAction()
const mode = ref<'ALL_INSTANT' | 'TIERED_PRIORITY'>('ALL_INSTANT')
const seconds = ref(''), threshold = ref(''), urgent = ref(false), highValue = ref(false), speech = ref(''), tiers = ref('')
const formError = ref('')
watch(state.value, value => {
  if (!value) { seconds.value = ''; threshold.value = ''; speech.value = ''; tiers.value = ''; return }
  mode.value = value.mode; seconds.value = value.escalateSeconds; threshold.value = formatCents(value.highValueCents)
  urgent.value = value.urgent; highValue.value = value.highValue; speech.value = value.voiceTemplate
  tiers.value = value.tiers.join(', ')
})
watch(() => session.value?.epoch, () => { formError.value = '' }, { flush: 'sync' })
function save() {
  if (!state.value.value || !can('dispatch.write')) return
  try {
    const body = dispatchDraft(mode.value, seconds.value, threshold.value, urgent.value, highValue.value, speech.value, tiers.value)
    formError.value = ''
    action.run(() => api.prepareWrite('PUT', endpoints.voice, { decode: receipt, body }), state.refresh)
  } catch (problem) { formError.value = message(problem) }
}
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><div><h1>语音与派单</h1><p>设置新单提醒及未接单后的升级策略。</p></div></header>
    <p v-if="state.busy.value && !state.value.value" class="ui-status" role="status">正在读取策略…</p>
    <div v-else-if="state.error.value" class="ui-error" role="alert">
      {{ state.error.value }}，未取得现有策略，不能覆盖保存。
      <button type="button" class="ui-btn" @click="state.refresh">重新读取</button>
    </div>
    <form v-else-if="state.value.value" class="ui-panel m1-policy" @submit.prevent="save">
      <div class="ui-grid">
        <label>派单模式 <select v-model="mode" class="ui-input">
          <option value="ALL_INSTANT">同时通知全部符合条件的达人</option>
          <option value="TIERED_PRIORITY">按等级顺序升级</option>
        </select></label>
        <label>未接单升级秒数 <input v-model="seconds" class="ui-input" inputmode="numeric" required></label>
        <label>高价阈值（元） <input v-model="threshold" class="ui-input" inputmode="decimal" required></label>
        <label>等级编号顺序（逗号分隔） <input v-model="tiers" class="ui-input" :required="mode === 'TIERED_PRIORITY'"></label>
      </div>
      <label>语音模板 <textarea v-model="speech" rows="3" maxlength="255" class="ui-input" required></textarea></label>
      <div class="ui-toolbar">
        <label><input v-model="urgent" type="checkbox"> 加急提醒</label>
        <label><input v-model="highValue" type="checkbox"> 高价提醒</label>
      </div>
      <p v-if="formError || action.error.value" class="ui-error" role="alert">{{ formError || action.error.value }}
        <button v-if="!formError && action.canRetry.value" type="button" class="ui-btn" @click="action.retry">重试刚才保存</button></p>
      <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
      <div class="ui-toolbar">
        <button class="ui-btn ui-btn--primary" :disabled="state.busy.value || action.busy.value">保存策略</button>
        <button type="button" class="ui-btn" :disabled="state.busy.value || action.busy.value" @click="state.refresh">重新读取</button>
      </div>
    </form>
  </section>
</template>
<style scoped>
.m1-policy { display: grid; gap: 1rem; }
.m1-policy .ui-grid label,.m1-policy>label { display:grid; gap:.38rem; }
</style>
