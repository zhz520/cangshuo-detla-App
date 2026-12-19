import { onBeforeUnmount, ref } from 'vue'

const shanghai = new Intl.DateTimeFormat('zh-CN', {
  timeZone:'Asia/Shanghai', month:'2-digit', day:'2-digit', hour:'2-digit', minute:'2-digit', second:'2-digit', hourCycle:'h23',
})
export function lockExpiry(raw:string) {
  const time = Date.parse(/[zZ]|[+-]\d\d:\d\d$/.test(raw) ? raw : raw.replace(' ','T')+'Z')
  return Number.isFinite(time) ? shanghai.format(time) : '时间待核验'
}

// Count down only from the server's snapshot. A completed timer never grants permission.
export function useLockClock() {
  const elapsed = ref(0n)
  let timer: ReturnType<typeof setInterval> | undefined
  function stop() { clearInterval(timer); elapsed.value=0n }
  function start() {
    stop()
    const origin = Date.now()
    timer = setInterval(() => { elapsed.value=BigInt(Math.max(0, Math.floor((Date.now()-origin)/1000))) },1000)
  }
  function remaining(raw:string) {
    const n = BigInt(raw)-elapsed.value
    if(n<=0n) return null
    return [n/3600n,n/60n%60n,n%60n].map(v=>String(v).padStart(2,'0')).join(':')
  }
  onBeforeUnmount(stop)
  return { remaining, start, stop }
}
