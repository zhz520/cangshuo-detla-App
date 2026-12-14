import type {AdminRoute} from '../../core/routes'
const page=()=>import('./A3Page.vue')
export const a3Routes: readonly AdminRoute[]=[
    {id:'a3.clubs',path:'/a3/clubs',title:'俱乐部与支付配置',navLabel:'俱乐部与支付',access:{allOf:['A3.read']},load:page},
    {id:'a3.payments',path:'/a3/clubs/:clubId/payments',title:'支付版本（去敏）',access:{allOf:['A3.read']},load:page},
    {id:'a3.closures',path:'/a3/closures',title:'关店清偿记录',access:{allOf:['A3.read']},load:page},
    {id:'a3.referrals',path:'/a3/payment-referrals',title:'收款变更转介',access:{allOf:['A3.read']},load:page}
]
