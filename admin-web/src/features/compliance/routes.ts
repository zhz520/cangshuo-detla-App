import type {AdminRoute} from '../../core/routes.ts'
const page=()=>import('./CompliancePage.vue')
export const complianceRoutes:readonly AdminRoute[]=[
  {id:'a7.media',path:'/a7/media',title:'音视图复核',access:{allOf:['A7.read']},load:page},
  {id:'a8.compliance',path:'/a8/compliance',title:'聊天合规巡检',access:{allOf:['A8.read']},load:page},
  {id:'a9.safety',path:'/a9/safety',title:'违禁词与限制',access:{allOf:['A9.read']},load:page},
  {id:'a10.delivery',path:'/a10/delivery',title:'版本与域名',access:{allOf:['A10.read']},load:page},
  {id:'a11.agreements',path:'/a11/agreements',title:'平台协议',access:{allOf:['A11.read']},load:page},
  {id:'a11.closures',path:'/a11/closures',title:'账号注销审批',access:{allOf:['A11.read']},load:page},
  {id:'a12.access',path:'/a12/access',title:'管理员与审计',access:{allOf:['A12.read']},load:()=>import('./AccessPage.vue')},
]
