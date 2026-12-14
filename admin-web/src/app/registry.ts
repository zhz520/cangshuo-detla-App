import {validateRoutes,type AdminRoute} from '../core/routes.ts'
type RouteExports=Record<string,readonly AdminRoute[]>
const modules=import.meta.glob<RouteExports>('../features/*/routes.ts',{eager:true})
export const registry:readonly AdminRoute[]=Object.values(modules).flatMap(exports=>
  Object.entries(exports).filter(([name,value])=>name.endsWith('Routes')&&Array.isArray(value)).flatMap(([,value])=>value))
validateRoutes(registry)
