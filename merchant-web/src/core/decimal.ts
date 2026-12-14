
declare const idBrand: unique symbol
export type MerchantId = string & {readonly [idBrand]: true}
function canonical(v: unknown, signed: boolean): string {
  if (typeof v !== 'string' || v.length > 20 ||
      !(signed ? /^(?:0|-?[1-9][0-9]{0,18})$/ : /^(?:0|[1-9][0-9]{0,18})$/).test(v)) throw new TypeError('数字格式无效')
  const n = BigInt(v)
  if (n < -9223372036854775808n || n > 9223372036854775807n) throw new RangeError('数字超出范围')
  return v
}
export function merchantId(v: unknown): MerchantId {
  const id = canonical(v, false)
  if (id === '0') throw new TypeError('编号不能为零')
  return id as MerchantId
}
export function cursor(v: unknown): string { return canonical(v, false) }
export function cents(v: unknown): string { return canonical(v, true) }
export function centsInput(v: unknown): string { return canonical(v, false) }
export function formatCents(v: string): string {
  const n = BigInt(cents(v)), m = n < 0n ? -n : n
  return (n < 0n ? '-' : '') + (m / 100n) + '.' + String(m % 100n).padStart(2, '0')
}
export function bps(v: unknown): number {
  if (typeof v !== 'number' || !Number.isInteger(v) || v < 0 || v > 10000) throw new TypeError('基点无效')
  return v
}
