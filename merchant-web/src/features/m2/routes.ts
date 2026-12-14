import type { MerchantRoute } from '../../core/routes'

const page=()=>import('./M2Page.vue')

export const m2Routes: readonly MerchantRoute[] = [
    {id:'m2.orders',path:'/m2/orders',title:'订单与售后',navLabel:'订单与售后',access:{anyOf:['orders.read','orders.manage']},load:page},
    {id:'m2.queue',path:'/m2/dispatch',title:'待派订单',access:{allOf:['orders.read']},load:page},
    {id:'m2.active',path:'/m2/active',title:'进行中订单',access:{allOf:['orders.read']},load:page},
    {id:'m2.detail',path:'/m2/orders/:orderId',title:'订单详情',access:{allOf:['orders.read']},load:page},
    {id:'m2.refunds',path:'/m2/refunds',title:'原路退款审批',access:{allOf:['orders.read']},load:page},
    {id:'m2.complaints',path:'/m2/complaints',title:'投诉处理',access:{allOf:['orders.read']},load:page},
    {id:'m2.replacements',path:'/m2/replacements',title:'换人接力',access:{allOf:['orders.manage']},load:page},
    {id:'m2.reviews',path:'/m2/reviews',title:'评价治理',access:{allOf:['orders.read','orders.manage']},load:page},
    {id:'m2.proxy',path:'/m2/proxy-order',title:'人工代客建单',access:{allOf:['orders.manage','catalog.read']},load:page},
]
