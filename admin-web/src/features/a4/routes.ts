import type {AdminRoute} from '../../core/routes.ts'
export const a4Routes:readonly AdminRoute[]=[
  {id:'a4.fees',path:'/a4/fees',title:'费率与授权巡检',navLabel:'费率与授权巡检',access:{allOf:['A4.read']},load:()=>import('./FeesPage.vue')},
]
