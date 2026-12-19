import { bps, cents, merchantId } from '../../core/decimal'
import type { ChatMessage } from './chat-core'

type Row = Record<string, unknown>
function row(v: unknown): Row {
  if (!v || typeof v !== 'object' || Array.isArray(v)) throw new TypeError('接口数据不完整')
  return v as Row
}
function list<T>(v: unknown, decode: (v: unknown) => T): T[] {
  if (!Array.isArray(v)) throw new TypeError('接口列表格式错误')
  return v.map(decode)
}
function text(v: unknown): string {
  if (typeof v !== 'string') throw new TypeError('接口文字格式错误')
  return v
}
function maybeText(v: unknown): string | null { return v == null ? null : text(v) }
function flag(v: unknown): boolean {
  if (v !== true && v !== false && v !== 1 && v !== 0) throw new TypeError('接口状态格式错误')
  return v === true || v === 1
}
function integer(v: unknown, signed = false): string {
  if (typeof v === 'number' && Number.isSafeInteger(v)) v = String(v)
  if (typeof v !== 'string' || !/^(0|-?[1-9][0-9]{0,39})$/.test(v) ||
    (!signed && v.startsWith('-'))) throw new TypeError('接口计数格式错误')
  return v
}
function bossId(value: unknown): string {
  const v = text(value)
  if (!/^\d{7,8}$/.test(v)) throw new TypeError('老板短 ID 格式错误')
  return v
}
export const isBossId = (v: string) => /^\d{7,8}$/.test(v)

export function conversations(input: unknown) {
  return list(input, (value) => {
    const x = row(value)
    if (x.channel !== 'PRESALE' && x.channel !== 'AFTERSALE') throw new TypeError('未识别的会话类型')
    return { id: merchantId(x.conversationId), channel: x.channel, name: text(x.name),
      preview: text(x.preview), lastAt: maybeText(x.lastAt), unread: integer(x.unread), closed: flag(x.closed) }
  })
}
export function messages(input: unknown): ChatMessage[] {
  return list(input, (value) => {
    const x = row(value)
    return { messageId: merchantId(x.messageId), sentAt: maybeText(x.sentAt), mine: flag(x.mine),
      body: maybeText(x.body), mime: maybeText(x.mime), url: maybeText(x.url), senderLabel: maybeText(x.senderLabel),
      productId: x.productId == null ? null : merchantId(x.productId),
      orderId: x.orderId == null ? null : merchantId(x.orderId) }
  })
}
export function context(input: unknown) {
  const x = row(input)
  return { bossShortId: bossId(x.bossShortId), nickname: maybeText(x.nickname), membership: maybeText(x.membership),
    orders: x.orders == null ? null : list(x.orders, (v) => {
      const item = row(v)
      return { id: merchantId(item.orderId), number: text(item.orderNo), status: text(item.status), at: text(item.createdAt) }
    }) }
}

export function sent(input: unknown) { return merchantId(row(input).messageId) }
export function uploaded(input: unknown) { return merchantId(row(input).mediaId) }
export function read(input: unknown) {
  if (!flag(row(input).read)) throw new TypeError('未收到已读确认')
  return true
}
export function closed(input: unknown) {
  if (!flag(row(input).closed)) throw new TypeError('未收到会话关闭确认')
  return true
}
export function lookup(input: unknown) {
  const x = row(input)
  return { bossShortId: bossId(x.bossShortId), nickname: text(x.nickname), cooldownSeconds: integer(x.cooldownSeconds) }
}
export function locked(input: unknown) {
  const x = row(input)
  return { lockId: merchantId(x.lockId), lockedAt: text(x.lockedAt), expireAt: text(x.expireAt), durationMinutes: integer(x.durationMinutes) }
}
export function activeLocks(input: unknown) {
  return list(input, (value) => {
    const x = row(value)
    return { id: merchantId(x.lockId), bossShortId: bossId(x.bossShortId), expireAt: text(x.expireAt), orders: integer(x.orders),
      netCents: cents(x.netCents), remainingSeconds: integer(x.remainingSeconds) }
  })
}
export function performance(input: unknown) {
  const x = row(input)
  return { page: Number(integer(x.page)), size: Number(integer(x.size)), hasMore: flag(x.hasMore),
    canExport: flag(x.canExport), commissionBps: bps(x.commissionBps),
    items: list(x.items, (v) => {
      const staff = row(v)
      return { id: merchantId(staff.staffId), name: text(staff.name), netCents: integer(staff.netCents, true),
        estimatedCommissionCents: integer(staff.estimatedCommissionCents, true), lockCount: integer(staff.lockCount),
        orders: integer(staff.orders), adjustments: integer(staff.adjustments, true),
        converted: integer(staff.converted), conversionBps: staff.conversionBps == null ? null : bps(staff.conversionBps) }
    })
  }
}

export function usefulError(error: unknown, fallback: string): string {
  const e = error && typeof error === 'object' ? error as Record<string, unknown> : null
  const messages: Record<number, string> = {
    40100: '会话已失效，请重新登录。', 40301: '没有当前门店的访问权限。',
    40302: '操作未获允许，请核对上班状态、角色或门店权限。',
    40400: '记录不可用，可能已关闭、转接或不属于当前门店。',
    40900: '相同操作的请求已变化，请刷新确认后再提交。',
    40902: '这位老板已有生效中的锁客归属，请先核对当前记录。',
    40903: '该老板仍在锁客冷却期。',
    40907: '状态已变化或超出门店限制，请刷新后重试。',
    42900: '操作太频繁，请稍后重试。',
    50300: '当前服务不可用，请稍后重试。',
  }
  if (e?.kind === 'scope') return '门店会话已变化，请重新进入。'
  if (e?.kind === 'business' && typeof e.code === 'number') return messages[e.code] ?? fallback
  if (e?.kind === 'transport') return '网络连接中断，请稍后重试。'
  return fallback
}
export function authorityLost(error: unknown) {
  if (!error || typeof error !== 'object') return false
  const e = error as Record<string, unknown>
  return e.kind === 'scope' || (e.kind === 'business' && [40100, 40301, 40302, 40400].includes(Number(e.code)))
}
export function unresolved(error: unknown) {
  if (!error || typeof error !== 'object') return false
  const e = error as Record<string, unknown>
  return e.kind === 'transport' || e.kind === 'protocol' || (e.kind === 'business' && (Number(e.code) >= 50000 || e.code === 42900))
}

export function transferTargets(input: unknown) {
  return list(input, (value) => {
    const x = row(value)
    return { id: merchantId(x.staffId), name: text(x.name) }
  })
}
export function transferred(input: unknown) {
  if (!flag(row(input).transferred)) throw new TypeError('未收到转接确认')
  return true
}
