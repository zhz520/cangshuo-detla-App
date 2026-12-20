<script setup lang="ts">
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtSearchBar from '../../ui/art/ArtSearchBar.vue'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { lockExpiry, useLockClock } from './lockTime'
import { useMerchant } from '../../core/context'
import { authorityLost, isBossId, locked, lookup, unresolved, usefulError } from './data'

const props = defineProps<{ boss?: string }>()
const emit = defineEmits<{ locked: [] }>()
const { api, session, can, refreshIdentity } = useMerchant()
const {start, stop, remaining} = useLockClock()
const shortId = ref('')
const candidate = ref<ReturnType<typeof lookup> | null>(null)
const result = ref<ReturnType<typeof locked> | null>(null)
const error = ref('')
const busy = ref(false)
const retry = ref(false)
const eligible = computed(() => !!session.value && session.value.status === 'ON_DUTY' && can('cs.lock'))
let life: AbortController | undefined
let prepared: { run(signal: AbortSignal): Promise<ReturnType<typeof locked>> } | undefined

function reset(keepId = false) {
  life?.abort()
  stop()
  life = undefined
  busy.value = false
  retry.value = false
  candidate.value = null
  result.value = null
  prepared = undefined
  error.value = ''
  if (!keepId) shortId.value = props.boss ?? ''
}
function renew() {
  life?.abort()
  const request = new AbortController()
  life = request
  return request
}
const valid = (request: AbortController) => request === life && !request.signal.aborted && eligible.value

watch(() => [session.value?.epoch, session.value?.status, can('cs.lock'), props.boss] as const,
  () => reset(), { immediate: true, flush: 'sync' })
onBeforeUnmount(() => reset())

async function find() {
  if (!eligible.value || busy.value || retry.value || !isBossId(shortId.value)) return
  stop()
  const id = shortId.value
  const request = renew()
  candidate.value = null
  result.value = null
  error.value = ''
  busy.value = true
  try {
    const reply = await api.get('/cs-locks/lookup-boss', { query: { bossShortId: id }, decode: lookup, signal: request.signal })
    if (!valid(request) || id !== shortId.value) return
    if (reply.bossShortId !== id) throw new TypeError('老板短 ID 与查询不一致')
    candidate.value = reply
    if (reply.cooldownSeconds !== '0') start()
  } catch (e) {
    if (valid(request)) {
      error.value = usefulError(e, '没有找到可锁定的本店老板。')
      if (authorityLost(e)) void Promise.resolve(refreshIdentity()).catch(() => {})
    }
  } finally { if (valid(request)) busy.value = false }
}

async function submit() {
  const id = candidate.value?.bossShortId
  if (!eligible.value || busy.value || !id || shortId.value !== id || candidate.value?.cooldownSeconds !== '0') return
  const request = renew()
  busy.value = true
  retry.value = false
  error.value = ''
  try {
    prepared ??= api.prepareWrite('POST', '/cs-locks', { body: { bossShortId: id }, decode: locked })
    const lock = await prepared.run(request.signal)
    if (!valid(request)) return
    prepared = undefined
    candidate.value = null
    result.value = lock
    emit('locked')
  } catch (e) {
    if (valid(request)) {
      retry.value = unresolved(e)
      if (!retry.value) {
        prepared = undefined
        candidate.value = null
      }
      error.value = retry.value ? '锁定结果暂未确认，可重试。' : usefulError(e, '无法锁定该老板。')
      if (authorityLost(e)) void Promise.resolve(refreshIdentity()).catch(() => {})
    }
  } finally { if (valid(request)) busy.value = false }
}
</script>

<template>
  <div class="m3-lock">
    <ArtEmpty v-if="!eligible">上班后可以锁客。</ArtEmpty>
    <template v-else>
      <ArtSearchBar class="ui-toolbar" @submit.prevent="find">
        <label v-if="!props.boss">老板短 ID
          <ElInput v-model.trim="shortId" class="art-input" type="text" inputmode="numeric" maxlength="8"
            autocomplete="off" placeholder="7–8 位数字" :disabled="busy || retry" @input="reset(true)"/>
        </label>
        <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy || retry || !isBossId(shortId)" :loading="busy">{{ candidate ? '重新核验' : props.boss ? '核对并锁客' : '查询老板' }}</ArtButton>
      </ArtSearchBar>
      <p v-if="shortId && !isBossId(shortId)" class="ui-caption">请输入 7–8 位数字短 ID</p>
      <div v-if="candidate" class="ui-status">
        <strong>{{ candidate.nickname }}</strong> · {{ candidate.bossShortId }}
        <p v-if="candidate.cooldownSeconds !== '0'">{{ remaining(candidate.cooldownSeconds) ? '冷却剩余 '+remaining(candidate.cooldownSeconds) : '预计冷却结束，请重新核验' }}</p>
        <ArtButton type="primary" v-else class="ui-btn ui-btn--primary" :disabled="busy" @click="submit" :loading="busy">{{ retry ? '重试' : '确认锁客 5 小时' }}</ArtButton>
        <ArtButton v-if="!retry" class="ui-btn" :disabled="busy" @click="reset(true)">取消</ArtButton>
      </div>
      <p v-if="result" class="ui-status" role="status">{{ shortId }} 已锁定 · 上海时间 {{ lockExpiry(result.expireAt) }} 到期</p>
      <ElAlert v-if="error" class="ui-error" type="error" :closable="false"><template #title>{{ error }}</template></ElAlert>
    </template>
  </div>
</template>

<style scoped>
.m3-lock { display:grid; gap:10px; margin-top:12px; }
.m3-lock label { display:flex; gap:8px; flex-wrap:wrap; align-items:center; }
.m3-lock .ui-status { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
</style>
