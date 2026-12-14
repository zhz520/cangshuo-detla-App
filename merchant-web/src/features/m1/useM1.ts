import { onScopeDispose, ref, shallowRef, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { message } from './contracts.ts'

export function useRead<T>(load: (signal: AbortSignal) => Promise<T>, visible: () => boolean = () => true) {
  const { session } = useMerchant()
  const value = shallowRef<T>()
  const busy = ref(false), error = ref('')
  let active: AbortController | undefined
  function stop() { active?.abort(); active = undefined }
  async function refresh() {
    stop()
    if (!session.value || !visible()) {
      value.value = undefined; busy.value = false; error.value = ''; return
    }
    const action = new AbortController()
    const epoch = session.value.epoch
    active = action
    busy.value = true; error.value = ''
    try {
      const next = await load(action.signal)
      if (active === action && session.value?.epoch === epoch) value.value = next
    } catch (problem) {
      if (active === action && !action.signal.aborted && session.value?.epoch === epoch) {
        value.value = undefined
        error.value = message(problem)
      }
    } finally { if (active === action) busy.value = false }
  }
  watch(() => [session.value?.epoch, visible()], () => {
    value.value = undefined
    void refresh()
  }, { immediate: true, flush: 'sync' })
  onScopeDispose(stop)
  return { value, busy, error, refresh }
}

type Intent = { run(signal?: AbortSignal): Promise<unknown> }
export function useAction() {
  const { session } = useMerchant()
  const busy = ref(false), error = ref(''), status = ref(''), canRetry = ref(false)
  let active: AbortController | undefined
  let last: { epoch: unknown; intent: Intent; complete: () => void | Promise<void> } | undefined
  function clear() {
    active?.abort(); active = undefined
    busy.value = false; error.value = ''; status.value = ''; canRetry.value = false; last = undefined
  }
  async function retry() {
    if (!last || busy.value || session.value?.epoch !== last.epoch) return
    const task = last
    const action = new AbortController()
    active = action
    busy.value = true; status.value = ''; error.value = ''; canRetry.value = false
    try {
      await task.intent.run(action.signal)
      if (active !== action || session.value?.epoch !== task.epoch) return
      last = undefined
      status.value = '已保存'
      await task.complete()
    } catch (problem) {
      if (active === action && !action.signal.aborted) {
        error.value = message(problem)
        canRetry.value = Boolean(last)
      }
    } finally { if (active === action) busy.value = false }
  }
  function run(intent: () => Intent, complete: () => void | Promise<void> = () => {}) {
    if (!session.value || busy.value) return
    error.value = ''; status.value = ''; canRetry.value = false; last = undefined
    try {
      last = { epoch: session.value.epoch, intent: intent(), complete }
      void retry()
    } catch (problem) { error.value = message(problem) }
  }
  watch(() => session.value?.epoch, clear, { flush: 'sync' })
  onScopeDispose(clear)
  return { busy, error, status, canRetry, retry, run }
}
