import type {AdminRoute} from '../../core/routes.ts'
export const a5Routes:readonly AdminRoute[]=[
  {id:'a5.checks',path:'/a5/checks',title:'三方对账与财务巡检',navLabel:'三方对账',access:{allOf:['A5.read']},load:()=>import('./ChecksPage.vue')},
  {id:'a5.ledger',path:'/a5/ledger',title:'不可变账本',navLabel:'财务账本',access:{allOf:['A5.read']},load:()=>import('./LedgerPage.vue')},
  {id:'a5.exceptions',path:'/a5/exceptions',title:'差错与红蓝冲正',navLabel:'差错与冲正',access:{allOf:['A5.read']},load:()=>import('./ExceptionsPage.vue')},
]
