import type { RouteActor } from './routes.ts'

// This controls visibility only. The server checks the current tenant, active
// owner, grants and verified owner identity before returning or changing a ticket.
export function canDecideOwnerConsent(actor:RouteActor|null):boolean {
  return actor?.owner===true && actor.official===false && actor.permissions.includes('rbac.manage')
}

// MerchantLocalSignals only runs on the isolated, loopback-only Java profile.
// The server still checks tenant, ownership and grants on every request.
export function canInspectStore(actor:RouteActor|null, origin=globalThis.location?.origin):boolean {
  return canDecideOwnerConsent(actor) &&
    /^http:\/\/(?:localhost|127\.0\.0\.1):[1-9][0-9]{0,4}$/.test(origin??'') &&
    Number(origin?.split(':')[2])<=65535
}

export function settingsSections(actor:RouteActor|null, origin=globalThis.location?.origin) {
  const push=actor?.permissions.includes('staff.duty')===true
  const preview=canInspectStore(actor,origin), consent=canDecideOwnerConsent(actor)
  return {push,preview,consent,available:push||consent}
}
