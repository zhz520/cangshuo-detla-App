import type {AdminRoute} from '../../core/routes'
export const a1Routes: readonly AdminRoute[]=[
  {id:'a1.dashboard',path:'/a1/dashboard',title:'经营大盘',navLabel:'经营大盘',access:{allOf:['A1.read']},load:()=>import('./A1Page.vue')},
  {id:'a1.users',path:'/a1/users',title:'用户管理',navLabel:'用户管理',access:{allOf:['A1.read']},load:()=>import('../../modules/manage/UsersPage.vue')},
  {id:'a1.orders',path:'/a1/orders',title:'订单总览',navLabel:'订单总览',access:{allOf:['A1.read']},load:()=>import('../../modules/manage/OrdersPage.vue')},
]
