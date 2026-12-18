export function isOrdinaryStatus(status: string): boolean {
  return status === 'ACTIVE' || status === 'FROZEN'
}

export function combinesStatusAndReset(editing: boolean, before: string, after: string, hasPassword: boolean): boolean {
  return editing && before !== after && hasPassword
}
