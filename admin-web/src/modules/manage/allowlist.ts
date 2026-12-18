const manageGets: Readonly<Record<string, readonly string[]>> = {
  '/ops/manage/users': ['q', 'status', 'ageStatus', 'page', 'size'],
  '/ops/manage/orders': ['q', 'status', 'clubId', 'page', 'size'],
  '/ops/manage/channels': [],
  '/ops/manage/releases': ['clientType'],
  '/ops/manage/patches': ['patchKind'],
}
const exactCrudPosts: ReadonlySet<string> = new Set([
  '/ops/manage/users/save',
  '/ops/manage/users/delete',
  '/ops/manage/orders/batch',
  '/ops/manage/clubs/save',
])
export function isExactCrudPost(path: string): boolean { return exactCrudPosts.has(path) }
const managePosts = new Set([
  ...exactCrudPosts,
  '/ops/manage/users/batch',
  '/ops/manage/clubs/batch',
  '/ops/manage/channels/save',
  '/ops/manage/channels/batch',
  '/ops/manage/releases/save',
  '/ops/manage/releases/batch',
  '/ops/manage/patches/save',
  '/ops/manage/patches/batch',
])
export function allowed(method: 'GET' | 'POST', path: string): readonly string[] | undefined {
  if (method === 'GET' && Object.hasOwn(manageGets, path)) return manageGets[path]
  if (method === 'POST' && managePosts.has(path)) return []
  return undefined
}
