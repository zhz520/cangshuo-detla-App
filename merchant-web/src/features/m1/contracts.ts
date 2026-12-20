import type { MerchantPath } from '../../core/api.ts'
import { bps, formatCents, cents, centsInput, merchantId } from '../../core/decimal.ts'

type RecordValue = Record<string, unknown>
type Id = ReturnType<typeof merchantId>
type Cents = ReturnType<typeof cents>

export function object(value: unknown): RecordValue {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) throw new Error('接口数据格式异常')
  return value as RecordValue
}
function list(value: unknown): unknown[] {
  if (!Array.isArray(value)) throw new Error('接口列表格式异常')
  return value
}
export function string(value: unknown): string {
  if (typeof value !== 'string') throw new Error('接口文本格式异常')
  return value
}
function nullableText(value: unknown): string | null { return value === null ? null : string(value) }
const exactMoney = cents
export function childPath(base: MerchantPath, ...parts: string[]): MerchantPath {
  return (base + '/' + parts.map(encodeURIComponent).join('/')) as MerchantPath
}
function nullableId(value: unknown): Id | null { return value === null ? null : merchantId(value) }
export function flag(value: unknown): boolean {
  if (value === true || value === 1 || value === '1') return true
  if (value === false || value === 0 || value === '0') return false
  throw new Error('接口状态格式异常')
}
export function count(value: unknown): string {
  if (typeof value === 'number' && Number.isSafeInteger(value) && value >= 0) return String(value)
  if (typeof value === 'string' && /^(0|[1-9]\d*)$/.test(value)) return value
  throw new Error('接口计数格式异常')
}
export function whole(value: string, minimum: number, maximum: number, label: string): number {
  if (!/^(0|[1-9]\d*)$/.test(value.trim())) throw new Error(label)
  const result = Number(value)
  if (!Number.isSafeInteger(result) || result < minimum || result > maximum) throw new Error(label)
  return result
}
export function receipt(value: unknown): RecordValue { return object(value) }
export function message(error: unknown): string {
  return error instanceof Error ? (error.message || '操作失败') : '操作失败'
}

export function dashboard(value: unknown) {
  const row = object(value)
  return {
    onDuty: count(row.onDuty), pending: count(row.pending), chats: count(row.chats),
    days: list(row.days).map(item => {
      const day = object(item)
      return { dayLabel: string(day.dayLabel), paid: count(day.paid), netCents: exactMoney(day.netCents) }
    }),
  }
}
export const endpoints = {
  dashboard: '/dashboard', duty: '/staff/me/duty-status', reports: '/reports/operations',
  csv: '/reports/operations.csv', finance: '/finance', payment: '/web/payment-health', invites: '/invite-codes', voice: '/dispatch-push-policy',
  store: '/storefront', catalog: '/catalog', media: '/media', library: '/media/library',
  license: '/license', banners: '/banners', news: '/announcements', levels: '/membership-levels',
} as const

const shanghai = new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit' })
export function finishedDays(now = new Date()) {
  const parts = shanghai.formatToParts(now)
  const part = (type: string) => Number(parts.find(p => p.type === type)?.value)
  const day = Date.UTC(part('year'), part('month') - 1, part('day'))
  const date = (offset: number) => new Date(day + offset * 86400000).toISOString().slice(0, 10)
  return { from: date(-7), to: date(-1) }
}
function asDate(input: string): number {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(input)) throw new Error('请填写有效日期')
  const ms = Date.parse(input + 'T00:00:00Z')
  if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 10) !== input) throw new Error('请填写有效日期')
  return ms
}
export type WindowDays = 7 | 30
export function analytics(data: unknown, expected: WindowDays) {
  const row = object(data)
  const asOf = string(row.asOf)
  const last = Date.parse(asOf)
  const trend = list(row.trend), ranking = list(row.ranking)
  if (![7,30].includes(expected) || row.days !== expected || !/T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(asOf) || !Number.isFinite(last) || trend.length !== expected || ranking.length > 10)
    throw new Error('经营统计不完整')
  const end = new Date(last + 8 * 3600000).toISOString().slice(0,10)
  const integer = (n: unknown) => {
    if (typeof n !== 'number' || !Number.isSafeInteger(n) || n < 0) throw new Error('统计计数异常')
    return n
  }
  function paid(r: RecordValue) {
    return { gmvCents:centsInput(r.gmvCents), paidOrders:integer(r.paidOrders) }
  }
  return {
    asOf:new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',dateStyle:'short',timeStyle:'short'}).format(last),
    trend:trend.map((v,i) => {
      const r = object(v), date = string(r.date)
      if (asDate(date) !== asDate(end) - (expected-i-1) * 86400000) throw new Error('经营日期不连续')
      return { ...paid(r), date, buyers:integer(r.buyers), newUsers:integer(r.newUsers) }
    }),
    ranking:ranking.map(v => { const r=object(v); return { ...paid(r), name:string(r.name) } }),
  }
}
export type TrendDay = ReturnType<typeof analytics>['trend'][number]

export function validateRange(from: string, to: string, now = new Date()) {
  const start = asDate(from), end = asDate(to)
  if (from < '2000-01-01' || to > finishedDays(now).to || end < start || (end - start) / 86400000 >= 31)
    throw new Error('仅可查询已结束的上海自然日，每次最多 31 天')
  return { from, to }
}
function rate(value: unknown): number | null {
  if (value === null) return null
  return whole(count(value), 0, 10000, '接口费率格式异常')
}
export function formatBps(value: number | null): string {
  return value === null ? '—' : formatCents(String(value)) + '%'
}
function cohort(value: unknown) {
  const row = object(value)
  return {
    from: string(row.from), to: string(row.to), paidOrders: count(row.paidOrders),
    paidCustomers: count(row.paidCustomers), newPayingCustomers: count(row.newPayingCustomers),
    returningCustomers: count(row.returningCustomers), returningBps: rate(row.returningBps),
    couponOrders: count(row.couponOrders), couponCents: exactMoney(row.couponCents),
    refundedOrders: count(row.refundedOrders), refundBps: rate(row.refundBps),
    paidCents: exactMoney(row.paidCents), cohortRefundedCents: exactMoney(row.cohortRefundedCents),
  }
}
export function reports(value: unknown) {
  const row = object(value)
  if (row.timeZone !== 'Asia/Shanghai') throw new Error('接口报表时区不一致')
  return {
    current: cohort(row.current), previous: cohort(row.previous), hasMore: flag(row.hasMore),
    daily: list(row.daily).map(item => {
      const day = object(item)
      return {
        date: string(day.date), paidOrders: count(day.paidOrders), paidCents: exactMoney(day.paidCents),
        refundedCents: exactMoney(day.refundedCents), netCashFeeCents: exactMoney(day.netCashFeeCents),
        playerEarnedCents: exactMoney(day.playerEarnedCents), cashMarginCents: exactMoney(day.cashMarginCents),
      }
    }),
    products: list(row.products).map(item => {
      const p = object(item)
      return { productId: merchantId(p.productId), paidOrders: count(p.paidOrders), paidCents: exactMoney(p.paidCents),
        refundedOrders: count(p.refundedOrders), cohortRefundedCents: exactMoney(p.cohortRefundedCents), refundBps: rate(p.refundBps) }
    }),
    refundReasons: list(row.refundReasons).map(item => {
      const r = object(item)
      return { kind: string(r.kind), refunds: count(r.refunds), amountCents: exactMoney(r.amountCents) }
    }),
  }
}
export function inviteCode(raw: string): string {
  const result = raw.normalize('NFKC').replace(/\p{White_Space}/gu, '').replace(/[a-z]/g, s => s.toUpperCase())
  if (!/^[\p{Script=Han}A-Z0-9]{2,16}$/u.test(result)) throw new Error('邀请码须为 2–16 个汉字、英文字母或数字')
  return result
}
export function inviteRoute(code: string, target: 'CUSTOMER' | 'BOOSTER') {
  const part = inviteCode(code)
  return '/s/' + part + (target === 'BOOSTER' ? '/recruit' : '')
}
function conversionRate(paid: bigint, current: bigint) {
  return current ? Number((paid * 10000n + current / 2n) / current) : null
}
function conversion(row: RecordValue) {
  if (row.target !== 'CUSTOMER' || row.currentMembers == null || row.paidMembers == null ||
      !Object.hasOwn(row, 'conversionBps')) return undefined
  const current = BigInt(count(row.currentMembers)), paid = BigInt(count(row.paidMembers))
  const ratio = row.conversionBps === null ? null : bps(row.conversionBps)
  if (paid > current || ratio !== conversionRate(paid, current)) throw new Error('渠道转化数据异常')
  return { current, paid, ratio }
}

export function invites(value: unknown) {
  return list(value).map(item => {
    const row = object(item)
    if (row.target !== 'CUSTOMER' && row.target !== 'BOOSTER') throw new Error('接口邀请码类型异常')
    return { codeId: merchantId(row.codeId), code: string(row.code), target: row.target as 'CUSTOMER' | 'BOOSTER',
      channel: string(row.channel), conversion: conversion(row), joined: count(row.joined), maxUses: count(row.maxUses),
      expiresAt: nullableText(row.expiresAt), active: flag(row.active), usable: flag(row.usable) }
  })
}
export function channelTotals(codes: ReturnType<typeof invites>) {
  const channels = new Map<string, { current: bigint; paid: bigint; codes: number; complete: boolean }>()
  for (const code of codes) {
    if (code.target !== 'CUSTOMER') continue
    const group = channels.get(code.channel) ?? { current: 0n, paid: 0n, codes: 0, complete: true }
    group.codes++
    if (code.conversion) {
      group.current += code.conversion.current
      group.paid += code.conversion.paid
    } else group.complete = false
    channels.set(code.channel, group)
  }
  // Sum the denominators, never average percentages or treat withheld counts as zero.
  return Array.from(channels).flatMap(([channel, group]) => {
    const { paid, current, codes, complete } = group
    if (!complete) return []
    const ratio = conversionRate(paid, current)
    return [{ channel, codes, current, paid, ratio }]
  }).sort((a,b) => a.paid === b.paid ? a.channel.localeCompare(b.channel, 'zh-CN') : a.paid > b.paid ? -1 : 1)
}

export function inviteDraft(code: string, target: 'CUSTOMER' | 'BOOSTER', channel: string,
  maximum: string, days: string, active: boolean) {
  if (!channel.trim() || channel.trim().length > 64) throw new Error('请填写不超过 64 字的渠道名称')
  return { code: inviteCode(code), target, channel: channel.trim(),
    maxUses: whole(maximum, 0, 1000000, '人数上限须在 0–1,000,000 之间'),
    validDays: whole(days, 0, 3650, '有效天数须在 0–3650 之间'), active }
}
export function dispatch(value: unknown) {
  const row = object(value)
  if (row.mode !== 'ALL_INSTANT' && row.mode !== 'TIERED_PRIORITY') throw new Error('接口策略状态异常')
  let parsed: unknown = row.tiers
  if (typeof parsed === 'string') {
    if (!/^\[\s*(?:"?[1-9]\d{0,18}"?(?:\s*,\s*"?[1-9]\d{0,18}"?)*)?\s*\]$/u.test(parsed)) throw new Error('等级清单格式异常')
    const contents = parsed.slice(1, -1).trim()
    parsed = contents ? contents.split(',').map(v => v.trim().replace(/^"(\d+)"$/, '$1')) : []
  }
  return {
    mode: row.mode as 'ALL_INSTANT' | 'TIERED_PRIORITY', escalateSeconds: count(row.escalateSeconds), highValueCents: exactMoney(row.highValueCents),
    urgent: flag(row.urgent), highValue: flag(row.highValue), voiceTemplate: string(row.voiceTemplate),
    tiers: list(parsed ?? []).map(value => merchantId(count(value))),
  }
}
export function dispatchDraft(mode: 'ALL_INSTANT' | 'TIERED_PRIORITY', seconds: string, threshold: string,
  urgent: boolean, highValue: boolean, speech: string, tierText: string) {
  const parts = tierText.trim() ? tierText.trim().split(/[,，\s]+/u) : []
  const tiers = parts.map(part => merchantId(part))
  if (tiers.length > 20 || new Set(tiers).size !== tiers.length || (mode === 'TIERED_PRIORITY' && !tiers.length))
    throw new Error('阶梯优先须填写 1–20 个不重复的等级编号')
  if (!speech.trim() || speech.trim().length > 255) throw new Error('语音模板须为 1–255 个字符')
  const match = /^(0|[1-9]\d{0,16})(?:\.(\d{1,2}))?$/u.exec(threshold.trim())
  if (!match) throw new Error('请填写非负金额（元，最多两位小数）')
  const highValueCents = centsInput((BigInt(match[1]!) * 100n + BigInt((match[2] ?? '').padEnd(2, '0'))).toString())
  return { mode, escalateSeconds: whole(seconds, 5, 3600, '升级秒数须在 5–3600 之间'),
    highValueCents, urgent, highValue, voiceTemplate: speech.trim(), tiers }
}
export function storefront(value: unknown) {
  const row = object(value)
  return { name: string(row.name), hours: string(row.hours), notice: string(row.notice), priceListId: nullableId(row.priceListId) }
}
export function storeDraft(name: string, hours: string, notice: string, priceListId: string | null) {
  if (!name.trim() || name.trim().length > 64 || !hours.trim() || hours.trim().length > 100 || notice.length > 500)
    throw new Error('请核对门店名称、营业时间和门头公告的长度')
  return { name: name.trim(), hours: hours.trim(), notice: notice.trim(), priceListId: priceListId ? merchantId(priceListId) : null }
}
export function catalog(value: unknown) {
  const row = object(value)
  return {
    products: list(row.products).map(item => { const p = object(item); return { id: merchantId(p.productId), title: string(p.title), active: flag(p.onSale) } }),
    banners: list(row.banners).map(item => {
      const b = object(item)
      return { id: merchantId(b.bannerId), title: string(b.title), mediaId: merchantId(b.mediaId),
        productId: nullableId(b.productId), sortOrder: signedSort(b.sortOrder), active: flag(b.active) }
    }),
    announcements: list(row.announcements).map(item => {
      const a = object(item)
      return { id: merchantId(a.announcementId), title: string(a.title), summary: string(a.summary),
        body: string(a.body), pinned: flag(a.pinned), published: flag(a.active ?? a.published) }
    }),
  }
}
export function library(value: unknown) {
  const row = object(value)
  return { hasMore: flag(row.hasMore), items: list(row.items).map(item => {
    const media = object(item)
    return { id: merchantId(media.mediaId), label: string(media.label), mime: string(media.mime) }
  }) }
}
export function uploaded(value: unknown): Id { return merchantId(object(value).mediaId) }
export function license(value: unknown) {
  const row = object(value)
  return { revision: count(row.revision), published: row.published === null ? false : flag(row.published),
    hasImage: flag(row.hasImage), canManage: flag(row.canManage), canPublish: flag(row.canPublish),
    verificationReady: flag(row.verificationReady) }
}
export function publishFile(file: File, max = 5 * 1024 * 1024) {
  if (!['image/png', 'image/jpeg'].includes(file.type) || file.size < 1 || file.size > max)
    throw new Error('请选择大小合规的 JPG 或 PNG 图片')
  const form = new FormData()
  form.append('file', file)
  return form
}

export function signedSort(value: unknown): string {
  const raw = typeof value === 'number' && Number.isSafeInteger(value) ? String(value) : value
  if (typeof raw !== 'string' || !/^(0|-?[1-9]\d{0,9})$/.test(raw)
    || Number(raw) < -2147483648 || Number(raw) > 2147483647) throw new Error('轮播顺序须为 32 位整数')
  return raw
}
export function bannerDraft(id: string | null, product: string, media: string, title: string, order: string, active: boolean) {
  if (!title.trim() || title.trim().length > 80) throw new Error('请填写不超过 80 字的轮播标题')
  return { bannerId: id ? merchantId(id) : null, productId: merchantId(product), mediaId: merchantId(media),
    title: title.trim(), sortOrder: Number(signedSort(order)), active }
}
export function newsDraft(id: string | null, title: string, summary: string, body: string, pinned: boolean, published: boolean) {
  if (!title.trim() || title.trim().length > 100 || summary.length > 256 || !body.trim() || body.length > 5000)
    throw new Error('请核对公告标题（1–100 字）、摘要（最多 256 字）及正文（1–5000 字）')
  return { announcementId: id ? merchantId(id) : null, title: title.trim(), summary: summary.trim(), body: body.trim(), pinned, published }
}

export function membershipLevels(value: unknown) {
  return list(value).map(item => {
    const row = object(item)
    return {
      levelNo: whole(count(row.levelNo), 1, 7, '等级编号须在 1–7 之间'),
      levelName: string(row.levelName),
      minPoints: count(row.minPoints),
      englishTag: string(row.englishTag ?? ''),
      emblemName: string(row.emblemName ?? ''),
      discountLabel: string(row.discountLabel ?? ''),
      monthlyCoupon: string(row.monthlyCoupon ?? ''),
      iconMediaId: nullableId(row.iconMediaId),
      iconUrl: nullableText(row.iconUrl),
    }
  })
}
export function membershipLevelDraft(
  levelName: string,
  minPoints: string,
  englishTag: string,
  emblemName: string,
  discountLabel: string,
  monthlyCoupon: string,
  iconMediaId: string | null,
) {
  if (!levelName.trim() || levelName.trim().length > 32) throw new Error('等级名称须为 1–32 个字符')
  if (englishTag.trim().length > 48 || emblemName.trim().length > 48) throw new Error('英文标识与徽章名不超过 48 字')
  if (discountLabel.trim().length > 24 || monthlyCoupon.trim().length > 24) throw new Error('折扣与月度券文案不超过 24 字')
  return {
    levelName: levelName.trim(),
    minPoints: whole(minPoints, 1, 1000000000, '所需成长值须为 1–1,000,000,000 的整数'),
    englishTag: englishTag.trim(),
    emblemName: emblemName.trim(),
    discountLabel: discountLabel.trim(),
    monthlyCoupon: monthlyCoupon.trim(),
    iconMediaId: iconMediaId ? merchantId(iconMediaId) : null,
  }
}

export function rebateBalance(value: unknown) {
  const account = object(object(value).account)
  return { availableCents: cents(account.availableCents), reservedCents: cents(account.reservedCents) }
}
export function paymentHealth(value: unknown) {
  const row = object(value)
  if (row.status === 'UNKNOWN') return { observedLocally: false, maximumBps: null }
  if (row.status !== 'LOCAL_OBSERVED') throw new Error('分账状态无法核实')
  return { observedLocally: true, maximumBps: whole(count(row.maxSharingBps), 0, 10000, '分账比例格式异常') }
}
