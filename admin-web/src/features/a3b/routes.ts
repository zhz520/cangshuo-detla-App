import type {AdminRoute} from '../../core/routes'
export const a3bRoutes: readonly AdminRoute[]=[
    {id:'a3b.storefront',path:'/a3b/storefront',title:'官方直营体验空间',navLabel:'官方直营体验',access:{allOf:['A3-B.read']},load:()=>import('./A3BPage.vue')},
]
