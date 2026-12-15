import type { MerchantRoute } from '../../core/routes.ts'
import { settingsSections } from '../../core/storeSignals.ts'

export const m5Routes: readonly MerchantRoute[] = [
  {id:'m5.finance',path:'/m5/finance',title:'收款与账务',navLabel:'收款与账务',access:{allOf:['finance.read']},load:()=>import('./FinancePage.vue')},
  {id:'m5.withdrawals',path:'/m5/withdrawals',title:'达人提现',navLabel:'达人提现',access:{allOf:['withdraw.approve']},load:()=>import('./WithdrawalsPage.vue')},
  {id:'m5.staff',path:'/m5/staff',title:'员工与排班',navLabel:'员工与排班',access:{allOf:['rbac.manage']},load:()=>import('./StaffPage.vue')},
  {id:'m5.promotion',path:'/m5/promotion',title:'门店推广',navLabel:'门店推广',access:{allOf:['promo.manage']},load:()=>import('./PromotionPage.vue')},
  {id:'m5.settings',path:'/m5/settings',title:'门店设置',navLabel:'门店设置',access:{when:actor=>settingsSections(actor).available},load:()=>import('./SettingsPage.vue')},
]
