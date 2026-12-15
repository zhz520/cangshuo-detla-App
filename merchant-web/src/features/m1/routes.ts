import type { MerchantRoute } from '../../core/routes.ts'

export const m1Routes: readonly MerchantRoute[] = [
  {
    id: 'm1.home', path: '/m1', title: '工作台', navLabel: '工作台',
    access: {}, load: () => import('./DashboardPage.vue'),
  },
  {
    id: 'm1.reports', path: '/m1/reports', title: '经营分析',
    access: { allOf: ['finance.read'], when: actor => actor.official === false }, load: () => import('./ReportsPage.vue'),
  },
  {
    id: 'm1.invites', path: '/m1/invites', title: '邀请码',
    access: { allOf: ['catalog.read'], when: actor => actor.official === false }, load: () => import('./InvitesPage.vue'),
  },
  {
    id: 'm1.dispatch', path: '/m1/dispatch', title: '语音与派单',
    access: { allOf: ['dispatch.write'] }, load: () => import('./DispatchPage.vue'),
  },
  {
    id: 'm1.store', path: '/m1/store', title: '门店装修',
    access: { allOf: ['catalog.read'] }, load: () => import('./StorePage.vue'),
  },
]
