import type { MerchantRoute } from '../../core/routes'

export const m3Routes: readonly MerchantRoute[] = [
  { id: 'm3.conversations', path: '/m3/conversations', title: '客服会话', navLabel: '客服会话',
    access: { allOf: ['cs.lock'] }, load: () => import('./ConversationsPage.vue') },
  { id: 'm3.locks', path: '/m3/locks', title: '锁客归因', navLabel: '锁客归因',
    access: { allOf: ['cs.lock'] }, load: () => import('./LocksPage.vue') },
  { id: 'm3.performance', path: '/m3/performance', title: '客服业绩', navLabel: '客服业绩',
    access: { allOf: ['cs.rank'] }, load: () => import('./PerformancePage.vue') },
]
