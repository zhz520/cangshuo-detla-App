// A not-yet-sent confirmation belongs to one rendered data revision. An unknown
// result can be retried with the already prepared request, but never out of scope.
export type Confirmation={scope:string;version:number;retryUnknown:boolean}
type Actor={epoch:number;clubId:string;staffId:string;permissions:readonly string[]}
type Route={id:string;params?:unknown;query?:unknown}
export function confirmationScope(actor:Actor|null|undefined,route:Route|null|undefined):string{
    if(!actor||!route)return ''
    return JSON.stringify([actor.epoch,actor.clubId,actor.staffId,actor.permissions,route.id,route.params,route.query])
}
export function mayDispatch(intent:Confirmation,scope:string,version:number,firstCheck:()=>boolean):boolean{
    return scope!==''&&intent.scope===scope&&(intent.retryUnknown || intent.version===version&&firstCheck())
}
