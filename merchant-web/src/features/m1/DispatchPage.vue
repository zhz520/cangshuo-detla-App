<script setup lang="ts">
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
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
    <header class="art-card-header ui-page-head"><div><h1>语音与派单</h1><p>设置新单提醒及未接单后的升级策略。</p></div></header>
    <ArtLoading v-if="state.busy.value && !state.value.value"/>
    <ElAlert v-else-if="state.error.value" class="ui-error" type="error" :closable="false"><template #title>
      {{ state.error.value }}，未取得现有策略，不能覆盖保存。
      <ArtButton class="ui-btn" @click="state.refresh">重试</ArtButton>
    </template></ElAlert>
    <ArtForm v-else-if="state.value.value" class="art-card ui-panel m1-policy" @submit.prevent="save">
      <div class="ui-grid">
        <label>派单模式 <ElSelect v-model="mode" class="art-select" :empty-values="[null,undefined]">
          <ElOption value="ALL_INSTANT" label="同时通知全部符合条件的达人"/>
          <ElOption value="TIERED_PRIORITY" label="按等级顺序升级"/>
        </ElSelect></label>
        <label>未接单升级秒数 <ElInput v-model="seconds" class="art-input" inputmode="numeric" required/></label>
        <label>高价阈值（元） <ElInput v-model="threshold" class="art-input" inputmode="decimal" required/></label>
        <label>等级编号顺序（逗号分隔） <ElInput v-model="tiers" class="art-input" :required="mode === 'TIERED_PRIORITY'"/></label>
      </div>
      <label>语音模板 <ElInput type="textarea" v-model="speech" :rows="3" maxlength="255" class="art-input" required/></label>
      <div class="ui-toolbar">
        <ElCheckbox v-model="urgent">加急提醒</ElCheckbox>
        <ElCheckbox v-model="highValue">高价提醒</ElCheckbox>
      </div>
      <ElAlert v-if="formError || action.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ formError || action.error.value }}
        <ArtButton v-if="!formError && action.canRetry.value" class="ui-btn" @click="action.retry">重试保存</ArtButton></template></ElAlert>
      <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
      <div class="ui-toolbar">
        <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="state.busy.value || action.busy.value" :loading="action.busy.value">保存策略</ArtButton>
        <ArtButton class="ui-btn" :disabled="state.busy.value || action.busy.value" @click="state.refresh">重试</ArtButton>
      </div>
    </ArtForm>
  </section>
</template>
<style scoped>
.m1-policy { display: grid; gap: 1rem; }
.m1-policy .ui-grid label,.m1-policy>label { display:grid; gap:.38rem; }
</style>
