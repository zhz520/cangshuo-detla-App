import type {AdminRoute} from '../../core/routes.ts'
export const a15Routes:readonly AdminRoute[]=[
  {id:'a15.settlements',path:'/a15/settlements',title:'推广月结与凭证',navLabel:'推广月结与凭证',
    access:{allOf:['A15.read']},load:()=>import('./SettlementsPage.vue')},
]
