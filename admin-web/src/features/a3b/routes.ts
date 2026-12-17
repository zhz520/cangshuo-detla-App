import type {AdminRoute} from '../../core/routes'
export const a3bRoutes: readonly AdminRoute[]=[
  {id:'a3b.storefront',path:'/a3b/storefront',title:'官方体验店',navLabel:'官方体验店',access:{allOf:['A3-B.read']},load:()=>import('./A3BPage.vue')},
]
