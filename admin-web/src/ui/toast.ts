import { shallowRef } from 'vue'

export type ToastKind = 'success' | 'error' | 'warn' | 'info'
export interface ToastItem { id: number; kind: ToastKind; text: string }

let nextId = 1
export const toastItems = shallowRef<ToastItem[]>([])

function push(kind: ToastKind, text: string, ms = 3200) {
  const id = nextId++
  toastItems.value = [...toastItems.value.slice(-3), { id, kind, text }]
  setTimeout(() => dismissToast(id), ms)
}

export function dismissToast(id: number) {
  toastItems.value = toastItems.value.filter(t => t.id !== id)
}

export const toast = {
  success: (text: string) => push('success', text),
  error: (text: string) => push('error', text, 4500),
  warn: (text: string) => push('warn', text, 4000),
  info: (text: string) => push('info', text),
}
