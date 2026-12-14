<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { authorityLost, isBossId, locked, lookup, unresolved, usefulError } from './data'

const props = defineProps<{ boss?: string }>()
const emit = defineEmits<{ locked: [] }>()
const { api, session, can, refreshIdentity } = useMerchant()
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
  } catch (e) {
    if (valid(request)) {
      error.value = usefulError(e, '没有找到可锁定的本店老板。')
      if (authorityLost(e)) void Promise.resolve(refreshIdentity()).catch(() => {})
    }
  } finally { if (valid(request)) busy.value = false }
}

async function submit() {
  const id = candidate.value?.bossShortId
  if (!eligible.value || busy.value || !id || candidate.value?.cooldownSeconds !== '0') return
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
      error.value = retry.value ? '锁定结果暂未确认，可用原请求重试。' : usefulError(e, '无法锁定该老板。')
      if (authorityLost(e)) void Promise.resolve(refreshIdentity()).catch(() => {})
    }
  } finally { if (valid(request)) busy.value = false }
}
</script>

<template>
  <div class="m3-lock">
    <p v-if="!eligible" class="ui-empty">上班后可以锁客。</p>
    <template v-else>
      <form class="ui-toolbar" @submit.prevent="find">
        <label v-if="!props.boss">老板短 ID
          <input v-model.trim="shortId" class="ui-input" type="text" inputmode="numeric" maxlength="8"
            autocomplete="off" :disabled="busy || retry" @input="reset(true)">
        </label>
        <button type="submit" class="ui-btn" :disabled="busy || retry || !isBossId(shortId)">
          {{ props.boss ? '核对并锁客' : '查询' }}
        </button>
      </form>
      <div v-if="candidate" class="ui-status">
        <strong>{{ candidate.nickname }}</strong> · {{ candidate.bossShortId }}
        <p v-if="candidate.cooldownSeconds !== '0'">冷却中，剩余 {{ candidate.cooldownSeconds }} 秒</p>
        <button v-else type="button" class="ui-btn" :disabled="busy" @click="submit">{{ retry ? '用原请求重试' : '确认锁客 5 小时' }}</button>
        <button v-if="!retry" type="button" class="ui-btn" :disabled="busy" @click="reset(true)">取消</button>
      </div>
      <p v-if="result" class="ui-status" role="status">已锁定，到期 {{ result.expireAt }}</p>
      <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    </template>
  </div>
</template>
