import { inviteRoute } from './contracts.ts'

// QR Model 2, version 4-L (33 modules, single 80-data/20-parity block), byte
// mode with UTF-8 ECI 26. Fixed mask 0 is sufficient for this bounded payload.
const side = 33

function product(a: number, b: number): number {
  let r = 0
  while (b) {
    if (b & 1) r ^= a
    a <<= 1
    if (a & 256) a ^= 0x11d
    b >>= 1
  }
  return r
}

function reedSolomon(data: number[]): number[] {
  let polynomial = [1], root = 1
  for (let n = 0; n < 20; n++) {
    const next = Array<number>(polynomial.length + 1).fill(0)
    for (let i = 0; i < polynomial.length; i++) {
      next[i] = next[i]! ^ polynomial[i]!
      next[i + 1] = next[i + 1]! ^ product(polynomial[i]!, root)
    }
    polynomial = next
    root = product(root, 2)
  }
  const result = [...data, ...Array<number>(20).fill(0)]
  for (let p = 0; p < data.length; p++) {
    const value = result[p]!
    for (let j = 0; j < polynomial.length; j++) result[p + j] = result[p + j]! ^ product(polynomial[j]!, value)
  }
  return result.slice(data.length)
}

export function inviteMatrix(code: string): boolean[][] {
  const payload = new TextEncoder().encode(inviteRoute(code, 'CUSTOMER'))
  if (payload.length > 77) throw new Error('二维码内容超长')
  const bits: number[] = []
  const append = (value: number, count: number) => {
    for (let b = count - 1; b >= 0; b--) bits.push((value >>> b) & 1)
  }
  append(7, 4)
  append(26, 8)
  append(4, 4)
  append(payload.length, 8)
  for (const byte of payload) append(byte, 8)
  append(0, Math.min(4, 640 - bits.length))
  while (bits.length % 8) bits.push(0)
  const data: number[] = []
  for (let p = 0; p < bits.length; p += 8) {
    let byte = 0
    for (let j = 0; j < 8; j++) byte = byte * 2 + bits[p + j]!
    data.push(byte)
  }
  for (let pad = 0; data.length < 80; pad++) data.push(pad % 2 === 0 ? 236 : 17)
  const codewords = [...data, ...reedSolomon(data)]
  const matrix = Array.from({ length: side }, () => Array<boolean | null>(side).fill(null))
  function set(x: number, y: number, value: boolean) {
    if (x >= 0 && y >= 0 && x < side && y < side) matrix[y]![x] = value
  }
  for (let p = 0; p < side; p++) {
    set(p, 6, p % 2 === 0)
    set(6, p, p % 2 === 0)
  }
  for (const [x, y] of [[3, 3], [side - 4, 3], [3, side - 4]] as const) {
    for (let dy = -4; dy <= 4; dy++) for (let dx = -4; dx <= 4; dx++) {
      const d = Math.max(Math.abs(dx), Math.abs(dy))
      set(x + dx, y + dy, d !== 4 && d !== 2)
    }
  }
  for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++)
    set(26 + dx, 26 + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1)
  // (Error correction L, mask 0) encoded and masked format sequence.
  const format = 0x77c4
  const value = (n: number) => Boolean((format >>> n) & 1)
  for (let i = 0; i <= 5; i++) set(8, i, value(i))
  set(8, 7, value(6)); set(8, 8, value(7)); set(7, 8, value(8))
  for (let i = 9; i < 15; i++) set(14 - i, 8, value(i))
  for (let i = 0; i < 8; i++) set(side - 1 - i, 8, value(i))
  for (let i = 8; i < 15; i++) set(8, side - 15 + i, value(i))
  set(8, side - 8, true)
  let bit = 0
  let up = true
  for (let right = side - 1; right > 0; right -= 2, up = !up) {
    if (right === 6) right = 5
    for (let vertical = 0; vertical < side; vertical++) {
      const y = up ? side - 1 - vertical : vertical
      for (let dx = 0; dx < 2; dx++) {
        const x = right - dx
        if (matrix[y]![x] !== null) continue
        const dark = Boolean((codewords[bit >>> 3] ?? 0) & (128 >>> (bit % 8)))
        set(x, y, dark !== ((x + y) % 2 === 0))
        bit++
      }
    }
  }
  if (bit !== 807) throw new Error('二维码布局异常')
  return matrix.map(row => row.map(Boolean))
}

export function inviteSvgPath(code: string): string {
  return inviteMatrix(code).flatMap((row, y) => row.flatMap((dark, x) =>
    dark ? ['M' + (4 + x) + ' ' + (4 + y) + 'h1v1h-1z'] : [])).join('')
}
