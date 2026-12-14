import type { MerchantRoute } from '../../core/routes'
const page=()=>import('./M4Page.vue')
export const m4Routes: readonly MerchantRoute[] = [
    {id:'m4.catalog',path:'/m4/catalog',title:'商品与达人',navLabel:'商品与达人',access:{anyOf:['catalog.read','players.manage','withdraw.approve']},load:page},
    {id:'m4.media',path:'/m4/media',title:'素材库',access:{allOf:['catalog.read']},load:page},
    {id:'m4.players',path:'/m4/players',title:'达人入驻复审',access:{allOf:['players.manage']},load:page},
    {id:'m4.profiles',path:'/m4/profile-reviews',title:'名片内容复审',access:{allOf:['players.manage'],ownerOnly:true},load:page},
    {id:'m4.terms',path:'/m4/player-terms',title:'等级、押金与抢单',access:{allOf:['players.manage','finance.read']},load:page},
    {id:'m4.deposits',path:'/m4/deposits',title:'退押审核',access:{allOf:['withdraw.approve']},load:page},
]
