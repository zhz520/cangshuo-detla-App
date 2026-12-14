import { parseChatFrame, type ChatFrame } from './chat-core.ts'

export type SignalState = 'connecting' | 'online' | 'recovering'
interface Listener {
  open(signal: AbortSignal): Promise<WebSocket>
  room?: string
  clock?: Pick<typeof globalThis, 'setTimeout' | 'clearTimeout' | 'setInterval' | 'clearInterval'>
  signal: AbortSignal
  onStatus(state: SignalState): void
  onFrame(frame: ChatFrame): void
  onPolling(): void
  onDenied(error: unknown): boolean
}

export function startSignals(options: Listener): void {
  const { signal, clock = globalThis } = options
  let round = 0
  let wake: ReturnType<typeof setTimeout> | undefined
  let abortSocket = () => {}
  signal.addEventListener('abort', () => {
    clock.clearTimeout(wake)
    abortSocket()
  }, { once: true })

  const retry = () => {
    if (signal.aborted) return
    options.onStatus('recovering')
    options.onPolling()
    const backoff = Math.min(10000, 1500 * 2 ** Math.min(++round - 1, 4))
    wake = clock.setTimeout(() => { void connect() }, backoff)
  }
  async function connect() {
    if (signal.aborted) return
    options.onStatus(round === 0 ? 'connecting' : 'recovering')
    let socket: WebSocket
    try {
      socket = await options.open(signal)
    } catch (error) {
      if (!signal.aborted && !options.onDenied(error)) retry()
      return
    }
    if (signal.aborted) { socket.close(); return }
    let settled = false
    let gotPong = false
    let pulse: ReturnType<typeof setInterval> | undefined
    let deadline: ReturnType<typeof setTimeout> | undefined
    const stop = (schedule: boolean) => {
      if (settled) return
      settled = true
      clock.clearInterval(pulse)
      clock.clearTimeout(deadline)
      socket.removeEventListener('close', bounced)
      socket.removeEventListener('error', bounced)
      socket.removeEventListener('message', receive)
      try { socket.close() } catch { /* already closed */ }
      if (schedule) retry()
    }
    const bounced = () => stop(true)
    function ping() {
      if (settled || signal.aborted) return
      if (socket.readyState !== 1) { stop(true); return }
      try { socket.send('PING') } catch { stop(true); return }
      clock.clearTimeout(deadline)
      deadline = clock.setTimeout(bounced, 6000)
    }
    function receive(event: MessageEvent) {
      if (settled || signal.aborted) return
      const frame = parseChatFrame(event.data, options.room)
      if (!frame) { stop(true); return }
      if (frame.type === 'PONG') {
        clock.clearTimeout(deadline)
        if (!gotPong) {
          gotPong = true
          round = 0
          options.onStatus('online')
          options.onPolling() // fill anything missed during connection establishment
        }
        return
      }
      if (gotPong) options.onFrame(frame)
      // Early event before first PONG is covered by the HTTP replay above.
    }
    abortSocket = () => stop(false)
    socket.addEventListener('message', receive)
    socket.addEventListener('close', bounced)
    socket.addEventListener('error', bounced)
    ping()
    if (!settled) pulse = clock.setInterval(ping, 12000)
  }
  void connect()
}
