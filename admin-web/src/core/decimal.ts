
declare const idBrand: unique symbol
export type AdminId = string & {readonly [idBrand]: true}
function canonical(v: unknown, signed: boolean): string {
  if (typeof v !== 'string' || v.length > 20 ||
      !(signed ? /^(?:0|-?[1-9][0-9]{0,18})$/ : /^(?:0|[1-9][0-9]{0,18})$/).test(v)) throw new TypeError('数字格式无效')
  const n = BigInt(v)
  if (n < -9223372036854775808n || n > 9223372036854775807n) throw new RangeError('数字超出范围')
  return v
}
export function adminId(v: unknown): AdminId {
  const id = canonical(v, false)
  if (id === '0') throw new TypeError('编号不能为零')
  return id as AdminId
}
export function cursor(v: unknown): string { return canonical(v, false) }
// A10 uses 0 for the platform-wide scope; a club ID must not become a JS number.
export function platformClubScope(v: unknown): string { return canonical(v, false) }
export function cents(v: unknown): string { return canonical(v, true) }
export function centsInput(v: unknown): string { return canonical(v, false) }
export function formatCents(v: string): string {
  const n = BigInt(cents(v)), m = n < 0n ? -n : n
  return (n < 0n ? '-' : '') + (m / 100n) + '.' + String(m % 100n).padStart(2, '0')
}
/** Missing or already-rounded amounts must not look like a genuine zero. */
export function amountText(value: unknown): string {
  try {
    const raw = typeof value === 'number' && Number.isSafeInteger(value) ? String(value) : value
    return formatCents(cents(raw))
  } catch { return '' }
}
export function moneyText(value: unknown): string {
  const amount = amountText(value)
  return amount ? '¥' + amount : '—'
}
export function bps(v: unknown): number {
  if (typeof v !== 'number' || !Number.isInteger(v) || v < 0 || v > 10000) throw new TypeError('基点无效')
  return v
}
export function yuanToCents(raw: string): number {
  const s = raw.trim()
  if (!/^(?:0|[1-9][0-9]{0,7})(?:\.[0-9]{1,2})?$/.test(s)) return -1
  const [whole, frac = ''] = s.split('.')
  return Number(BigInt(whole!) * 100n + BigInt(frac.padEnd(2, '0')))
}
