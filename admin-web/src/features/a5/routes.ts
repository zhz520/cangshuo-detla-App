import type {AdminRoute} from '../../core/routes.ts'
export const a5Routes:readonly AdminRoute[]=[
  {id:'a5.checks',path:'/a5/checks',title:'对账巡检',navLabel:'对账巡检',access:{allOf:['A5.read']},load:()=>import('./ChecksPage.vue')},
  {id:'a5.ledger',path:'/a5/ledger',title:'财务账本',navLabel:'财务账本',access:{allOf:['A5.read']},load:()=>import('./LedgerPage.vue')},
  {id:'a5.exceptions',path:'/a5/exceptions',title:'差错处理',navLabel:'差错处理',access:{allOf:['A5.read']},load:()=>import('./ExceptionsPage.vue')},
]
