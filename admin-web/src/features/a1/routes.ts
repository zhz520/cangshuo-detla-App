import type {AdminRoute} from '../../core/routes'
export const a1Routes: readonly AdminRoute[]=[
    {id:'a1.dashboard',path:'/a1/dashboard',title:'平台经营大盘',navLabel:'经营大盘',access:{allOf:['A1.read']},load:()=>import('./A1Page.vue')},
]
