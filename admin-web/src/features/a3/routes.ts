import type {AdminRoute} from '../../core/routes'
const page=()=>import('./A3Page.vue')
export const a3Routes: readonly AdminRoute[]=[
  {id:'a3.clubs',path:'/a3/clubs',title:'俱乐部列表',navLabel:'俱乐部列表',access:{allOf:['A3.read']},load:page},
  {id:'a3.payments',path:'/a3/clubs/:clubId/payments',title:'收款配置',access:{allOf:['A3.read']},load:page},
  {id:'a3.closures',path:'/a3/closures',title:'关店清偿',navLabel:'关店清偿',access:{allOf:['A3.read']},load:page},
  {id:'a3.referrals',path:'/a3/payment-referrals',title:'收款变更',navLabel:'收款变更',access:{allOf:['A3.read']},load:page},
]
