import type {AdminRoute} from '../../core/routes'
export const a2Routes: readonly AdminRoute[]=[
    {id:'a2.intakes',path:'/a2/intakes',title:'俱乐部入驻依据',navLabel:'入驻审查',access:{allOf:['A2.read']},load:()=>import('./A2Page.vue')},
]
