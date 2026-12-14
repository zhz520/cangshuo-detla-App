export interface ChatMessage {
  messageId: string
  body: string | null
  sentAt: string | null
  mine: boolean
  mime: string | null
  url: string | null
  senderLabel: string | null
  productId: string | null
  orderId: string | null
}

export type ChatFrame = { type: 'PONG' | 'QUEUE' } |
  { type: 'MESSAGE'; conversationId: string; messageId: string }

const decimal = /^(?:0|[1-9][0-9]{0,18})$/
const upper = '9223372036854775807'
function exact(v: unknown, zero: boolean): v is string {
  return typeof v === 'string' && decimal.test(v) && (zero || v !== '0') &&
    (v.length < 19 || v <= upper)
}

export function compareCursor(a: string, b: string): number {
  if (!exact(a, true) || !exact(b, true)) throw new TypeError('无效的消息游标')
  return a.length - b.length || (a === b ? 0 : a < b ? -1 : 1)
}

export function mergeMessages<T extends { messageId: string }>(previous: readonly T[], next: readonly T[]): T[] {
  const rows = new Map<string, T>()
  for (const row of [...previous, ...next]) {
    if (!exact(row.messageId, false)) throw new TypeError('无效的消息编号')
    rows.set(row.messageId, row)
  }
  return [...rows.values()].sort((a, b) => compareCursor(a.messageId, b.messageId))
}

// Frames notify only. Any unexpected field, wrong room or numeric ID is a protocol violation;
// no frame (even from a valid room) can inject a rendered message.
export function parseChatFrame(frame: unknown, room?: string): ChatFrame | null {
  if (frame === 'PONG') return { type: 'PONG' }
  if (typeof frame !== 'string' || frame.length > 160) return null
  try {
    const x: unknown = JSON.parse(frame)
    if (!x || typeof x !== 'object' || Array.isArray(x)) return null
    const row = x as Record<string, unknown>
    const keys = Object.keys(row).length
    if (!room && row.type === 'QUEUE' && keys === 1) return { type: 'QUEUE' }
    if (room && keys === 3 && row.type === 'MESSAGE' && row.conversationId === room &&
      exact(row.conversationId, false) && exact(row.messageId, true)) {
      return { type: 'MESSAGE', conversationId: row.conversationId, messageId: row.messageId }
    }
  } catch { /* unknown wire format; never render or parse it again */ }
  return null
}

export function chatImageRoute(url: string, club: string): `/club/media/${string}` | null {
  const match = /^\/merchant-api\/v1(\/club\/media\/([1-9][0-9]{0,18})\/([1-9][0-9]{0,18}))$/.exec(url)
  return match?.[2] === club && exact(match[2], false) && exact(match[3], false) ? `/club/media/${match[2]}/${match[3]}` : null
}

// Only use authenticated HTTP response data after its scope is still current.
export function scopeLatch() {
  let epoch = 0
  return { invalidate(): void { epoch++ }, snapshot(): () => boolean {
    const started = epoch
    return () => started === epoch
  } }
}

export function transferBody(selected: string, choices: readonly { id: string }[]): { staffId: string } | null {
  if (!exact(selected, false) || !choices.some(choice => choice.id === selected)) return null
  // The server decides and retains attribution. Sending extra identity or lock fields is not supported.
  return { staffId: selected }
}
