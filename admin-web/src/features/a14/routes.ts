import type {AdminRoute} from '../../core/routes.ts'
export const a14Routes:readonly AdminRoute[]=[
  {id:'a14.promoters',path:'/a14/promoters',title:'推广员认证与特批',navLabel:'推广员认证与特批',
    access:{allOf:['A14.read']},load:()=>import('./PromotersPage.vue')},
]
