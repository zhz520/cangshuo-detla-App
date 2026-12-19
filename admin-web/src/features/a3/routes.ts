import type {AdminRoute} from '../../core/routes'
const page=()=>import('./A3Page.vue')
export const a3Routes: readonly AdminRoute[]=[
  {id:'a3.clubs',path:'/a3/clubs',title:'俱乐部列表',navLabel:'俱乐部列表',access:{allOf:['A3.read']},load:page},
  {id:'a3.products',path:'/a3/products',title:'商家商品',navLabel:'商家商品',access:{allOf:['A1.read']},load:()=>import('../../modules/manage/ProductsManagePage.vue')},
  {id:'a3.talents',path:'/a3/talents',title:'达人管理',navLabel:'达人管理',access:{allOf:['A1.read']},load:()=>import('../../modules/manage/TalentsManagePage.vue')},
  {id:'a3.payments',path:'/a3/clubs/:clubId/payments',title:'收款配置',access:{allOf:['A3.read']},load:page},
  {id:'a3.closures',path:'/a3/closures',title:'关店清偿',navLabel:'关店清偿',access:{allOf:['A3.read']},load:page},
  {id:'a3.referrals',path:'/a3/payment-referrals',title:'收款变更',navLabel:'收款变更',access:{allOf:['A3.read']},load:page},
]
