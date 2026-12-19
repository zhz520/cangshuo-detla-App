import { csvLine } from '../compliance/accessCsv.ts'

export type WindowDays = 7 | 30
export type Metric = 'gmvCents' | 'paidOrders' | 'buyers' | 'newUsers' | 'csLocks' | 'csConverted' | 'splitCents'
interface Sales { gmvCents: string; paidOrders: number }
export interface Day extends Sales { date: string; buyers: number; newUsers: number; csLocks: number; csConverted: number; splitCents?: string }
export interface Analytics {
  days: WindowDays
  asOf: string
  trend: Day[]
  ranking: (Sales & { name: string })[]
}

// Aggregates may exceed the signed BIGINT range of a single transaction.
function checkAmount(value: unknown) {
  if (typeof value !== 'string' || !/^(0|[1-9]\d{0,64})$/.test(value)) throw new TypeError()
}
function checkSales(row: Sales) {
  if (!Number.isSafeInteger(row.paidOrders) || row.paidOrders < 0) throw new TypeError()
  checkAmount(row.gmvCents)
}

export function analytics(value: unknown, days: WindowDays, finance: boolean): Analytics {
  const data = value as Analytics
  if ((days !== 7 && days !== 30) || data.days !== days || typeof data.asOf !== 'string' ||
      !/^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d{1,9})?)?(?:Z|[+-]\d\d:\d\d)$/.test(data.asOf) ||
      !Number.isFinite(Date.parse(data.asOf)) ||
      !Array.isArray(data.trend) || data.trend.length !== days ||
      !Array.isArray(data.ranking) || data.ranking.length > 10) throw new TypeError()
  const today = new Date(Date.parse(data.asOf) + 8 * 3600000).toISOString().slice(0, 10)
  if (data.trend.at(-1)?.date !== today) throw new TypeError()
  let previous: number | undefined
  for (const row of data.trend) {
    checkSales(row)
    const stamp = Date.parse(row.date + 'T00:00:00Z')
    if (!/^\d{4}-\d{2}-\d{2}$/.test(row.date) || new Date(stamp).toISOString().slice(0, 10) !== row.date ||
        (previous !== undefined && stamp !== previous + 86400000) ||
        !Number.isSafeInteger(row.buyers) || row.buyers < 0 ||
        !Number.isSafeInteger(row.newUsers) || row.newUsers < 0) throw new TypeError()
    if (!Number.isSafeInteger(row.csLocks) || row.csLocks < 0 ||
        !Number.isSafeInteger(row.csConverted) || row.csConverted < 0 || row.csConverted > row.csLocks) throw new TypeError()
    if (finance) checkAmount(row.splitCents)
    previous = stamp
  }
  for (const club of data.ranking) {
    checkSales(club)
    if (typeof club.name !== 'string' || !club.name.trim()) throw new TypeError()
  }
  // Explicit projection: no incidental financial fields reach a non-finance view or export.
  return {
    days, asOf: data.asOf,
    trend: data.trend.map(({ date, gmvCents, paidOrders, buyers, newUsers, csLocks, csConverted, splitCents }) =>
      ({ date, gmvCents, paidOrders, buyers, newUsers, csLocks, csConverted, ...(finance ? { splitCents } : {}) })),
    ranking: data.ranking.map(({ name, gmvCents, paidOrders }) => ({ name, gmvCents, paidOrders })),
  }
}

export function metricText(metric: Metric, value: bigint) {
  return metric === 'gmvCents' || metric === 'splitCents'
    ? '¥' + (value / 100n).toLocaleString('zh-CN') + '.' + String(value % 100n).padStart(2, '0')
    : value.toLocaleString('zh-CN')
}

export function conversion(locks: bigint, converted: bigint) {
  if (!locks) return '—'
  const bps = (converted * 10000n + locks / 2n) / locks
  return String(bps / 100n) + '.' + String(bps % 100n).padStart(2, '0') + '%'
}

export function reportCsv(report: Analytics, finance: boolean) {
  return [
    ['上海日期', '实付 GMV（分，退款前）', '付款订单', '当日付款人数', '新注册用户', '锁客数', '转化锁数', ...(finance ? ['现金分账（分，非净额）'] : [])],
    ...report.trend.map(d => [d.date, d.gmvCents, String(d.paidOrders), String(d.buyers), String(d.newUsers), String(d.csLocks), String(d.csConverted), ...(finance ? [d.splitCents!] : [])]),
    [],
    ['俱乐部', '实付 GMV（分，退款前）', '付款订单'],
    ...report.ranking.map(c => [c.name.replace(/[\r\n]/g, ' '), c.gmvCents, String(c.paidOrders)]),
  ].map(csvLine).join('\n')
}
