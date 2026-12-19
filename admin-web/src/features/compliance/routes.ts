import type {AdminRoute} from '../../core/routes.ts'
export const complianceRoutes:readonly AdminRoute[]=[
  {id:'a7.media',path:'/a7/media',title:'素材审核',navLabel:'素材审核',access:{allOf:['A7.read']},load:()=>import('../../modules/safety/MediaPage.vue')},
  {id:'a8.compliance',path:'/a8/compliance',title:'聊天巡检',navLabel:'聊天巡检',access:{allOf:['A8.read']},load:()=>import('../../modules/safety/SignalsPage.vue')},
  {id:'a9.safety',path:'/a9/safety',title:'违禁词与封禁',navLabel:'违禁词与封禁',access:{allOf:['A9.read']},load:()=>import('../../modules/safety/SafetyPage.vue')},
  {id:'a10.settings',path:'/a10/settings',title:'App 运行设置',navLabel:'App 运行设置',access:{allOf:['A10.read']},load:()=>import('../../modules/manage/AppSettingsPage.vue')},
  {id:'a10.banners',path:'/a10/banners',title:'轮播图管理',navLabel:'轮播图管理',access:{allOf:['A10.read']},load:()=>import('../../modules/manage/AppBannersPage.vue')},
  {id:'a10.shortcuts',path:'/a10/shortcuts',title:'首页五宫格',navLabel:'首页五宫格',access:{allOf:['A10.read']},load:()=>import('../../modules/manage/AppShortcutsPage.vue')},
  {id:'a10.notices',path:'/a10/notices',title:'公告管理',navLabel:'公告管理',access:{allOf:['A10.read']},load:()=>import('../../modules/manage/AppNoticesPage.vue')},
  {id:'a10.delivery',path:'/a10/delivery',title:'更新与热修复',navLabel:'更新与热修复',access:{allOf:['A10.read']},load:()=>import('../../modules/safety/DeliveryPage.vue')},
  {id:'a11.agreements',path:'/a11/agreements',title:'用户协议',navLabel:'用户协议',access:{allOf:['A11.read']},load:()=>import('../../modules/safety/AgreementPage.vue')},
  {id:'a11.closures',path:'/a11/closures',title:'账号注销',navLabel:'账号注销',access:{allOf:['A11.read']},load:()=>import('../../modules/safety/ClosurePage.vue')},
  {id:'a12.channels',path:'/a12/channels',title:'短信与三方接入',navLabel:'短信与三方接入',access:{allOf:['A12.read']},load:()=>import('../../modules/manage/ChannelsPage.vue')},
  {id:'a12.access',path:'/a12/access',title:'管理员与日志',navLabel:'管理员与日志',access:{allOf:['A12.read']},load:()=>import('./AccessPage.vue')},
]
