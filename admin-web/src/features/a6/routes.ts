import type {AdminRoute} from '../../core/routes.ts'
export const a6Routes:readonly AdminRoute[]=[
  {id:'a6.invoices',path:'/a6/invoices',title:'平台发票审核',navLabel:'发票审核',access:{allOf:['A6.read']},load:()=>import('./InvoicesPage.vue')},
]
