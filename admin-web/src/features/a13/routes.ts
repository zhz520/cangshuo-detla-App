import type {AdminRoute} from '../../core/routes.ts'
export const a13Routes:readonly AdminRoute[]=[
  {id:'a13.levels',path:'/a13/levels',title:'推广等级',navLabel:'推广等级',
    access:{allOf:['A13.read']},load:()=>import('./LevelsPage.vue')},
]
