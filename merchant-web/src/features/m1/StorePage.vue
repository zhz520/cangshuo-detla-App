<script setup lang="ts">
import { onScopeDispose, ref, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { bannerDraft, catalog, childPath, endpoints, library, license, message, newsDraft, publishFile,
  receipt, storeDraft, storefront, uploaded } from './contracts.ts'
import { useAction, useRead } from './useM1.ts'

const { api, session, can, leaseBlob, releaseBlob } = useMerchant()
const shop = useRead(signal => api.get(endpoints.store, { decode: storefront, signal }), () => can('catalog.read'))
const contents = useRead(signal => api.get(endpoints.catalog, { decode: catalog, signal }), () => can('catalog.read'))
const licenseStatus = useRead(signal => api.get(endpoints.license, { decode: license, signal }), () => can('catalog.read'))
const mediaOffset = ref(0)
const assets = useRead(signal => api.get(endpoints.library, { decode: library, query: { offset: mediaOffset.value, limit: 30 }, signal }), () => can('catalog.read'))
const action = useAction()
const section=ref<'shop'|'banners'|'news'|'license'>('shop')
const off = ref(''), shopName = ref(''), hours = ref(''), notice = ref(''), priceMedia = ref('')
const uploadTarget = ref<'price' | 'banner'>('price')
const uploadFile = ref<File>()
const licenseFile = ref<File>()
const redacted = ref(false)
const fileEpoch = ref(0)
const preview = ref(''), previewError = ref(''), previewBusy = ref(false)
let previewController: AbortController | undefined
function clearPreview() {
  previewController?.abort(); previewController = undefined
  if (preview.value) releaseBlob(preview.value)
  preview.value = ''; previewError.value = ''; previewBusy.value = false
}
onScopeDispose(clearPreview)
watch(shop.value, value => {
  shopName.value = value?.name ?? ''; hours.value = value?.hours ?? ''; notice.value = value?.notice ?? ''
  priceMedia.value = value?.priceListId ?? ''
})
watch(priceMedia, clearPreview)
async function getPrice() {
  clearPreview()
  if (!session.value || !shop.value.value?.priceListId || priceMedia.value !== shop.value.value.priceListId) return
  const controller = new AbortController()
  const epoch = session.value.epoch
  previewController = controller; previewBusy.value = true
  try {
    const blob = await api.download('/storefront/price-list', { signal: controller.signal,
      maxBytes: 5 * 1024 * 1024, contentTypes: ['image/jpeg', 'image/png'] })
    if (!controller.signal.aborted && session.value?.epoch === epoch) preview.value = leaseBlob(blob)
  } catch (problem) {
    if (!controller.signal.aborted) previewError.value = session.value?.official
      ? '当前图片使用公开媒体路径，后台不会带授权跟随重定向。' : message(problem)
  } finally { if (previewController === controller) previewBusy.value = false }
}
function changeMediaPage(step: number) {
  mediaOffset.value = Math.max(0, mediaOffset.value + step * 30)
  void assets.refresh()
}
function selectedFile(event: Event) {
  return (event.currentTarget as HTMLInputElement).files?.item(0) ?? undefined
}
function submitUpload() {
  if (!uploadFile.value || !can('catalog.write')) return
  const slot = uploadTarget.value
  off.value = ''
  try {
    const form = publishFile(uploadFile.value)
    let id = ''
    action.run(() => {
      const prep = api.prepareWrite('POST', endpoints.media, { decode: uploaded, body: form })
      return { run: async (signal?: AbortSignal) => { id = await prep.run(signal) } }
    }, async () => {
      if (slot === 'price') priceMedia.value = id
      else bannerMedia.value = id
      uploadFile.value = undefined; mediaOffset.value = 0; fileEpoch.value++
      await assets.refresh()
    })
  } catch (problem) { off.value = message(problem) }
}
function saveStore() {
  if (!can('catalog.write') || !shop.value.value) return
  off.value = ''
  try {
    const body = storeDraft(shopName.value, hours.value, notice.value, priceMedia.value || null)
    action.run(() => api.prepareWrite('PUT', endpoints.store, { decode: receipt, body }), shop.refresh)
  } catch (problem) { off.value = message(problem) }
}
const bannerId = ref(''), bannerTitle = ref(''), bannerProduct = ref(''), bannerMedia = ref(''), bannerOrder = ref('0'), bannerActive = ref(true)
function editBanner(row?: ReturnType<typeof catalog>['banners'][number]) {
  bannerId.value = row?.id ?? ''; bannerTitle.value = row?.title ?? ''; bannerProduct.value = row?.productId ?? ''
  bannerMedia.value = row?.mediaId ?? ''; bannerOrder.value = row?.sortOrder ?? '0'; bannerActive.value = row?.active ?? true
}
function saveBanner() {
  if (!can('catalog.write') || !contents.value.value) return
  off.value = ''
  try {
    const body = bannerDraft(bannerId.value || null, bannerProduct.value, bannerMedia.value, bannerTitle.value, bannerOrder.value, bannerActive.value)
    action.run(() => api.prepareWrite('PUT', endpoints.banners, { decode: receipt, body }),
      async () => { editBanner(); await contents.refresh() })
  } catch (problem) { off.value = message(problem) }
}
const newsId = ref(''), newsTitle = ref(''), newsSummary = ref(''), newsBody = ref(''), pinned = ref(false), published = ref(false)
function editNews(row?: ReturnType<typeof catalog>['announcements'][number]) {
  newsId.value = row?.id ?? ''; newsTitle.value = row?.title ?? ''; newsSummary.value = row?.summary ?? ''
  newsBody.value = row?.body ?? ''; pinned.value = row?.pinned ?? false; published.value = row?.published ?? false
}
function saveNews() {
  if (!can('catalog.write') || !contents.value.value) return
  off.value = ''
  try {
    const body = newsDraft(newsId.value || null, newsTitle.value, newsSummary.value, newsBody.value, pinned.value, published.value)
    action.run(() => api.prepareWrite('PUT', endpoints.news, { decode: receipt, body }),
      async () => { editNews(); await contents.refresh() })
  } catch (problem) { off.value = message(problem) }
}
function disclose() {
  const info = licenseStatus.value.value
  if (!can('catalog.write') || !session.value?.owner || !info?.canPublish || !licenseFile.value || !redacted.value) return
  off.value = ''
  try {
    const body = publishFile(licenseFile.value, 2 * 1024 * 1024)
    const path = childPath(endpoints.license, info.revision, 'publish')
    action.run(() => api.prepareWrite('POST', path, { decode: receipt, query: { redacted: true }, body }),
      async () => { licenseFile.value = undefined; redacted.value = false; fileEpoch.value++; await licenseStatus.refresh() })
  } catch (problem) { off.value = message(problem) }
}
function revoke() {
  const info = licenseStatus.value.value
  if (!can('catalog.write') || !session.value?.owner || !info?.canManage || !info.hasImage ||
    !window.confirm('撤下当前公示图？')) return
  off.value = ''
  action.run(() => api.prepareWrite('POST', childPath(endpoints.license, info.revision, 'revoke'),
    { decode: receipt }), licenseStatus.refresh)
}
watch(() => session.value?.epoch, () => {
  clearPreview(); off.value = ''; uploadFile.value = undefined; licenseFile.value = undefined; fileEpoch.value++
  redacted.value = false; mediaOffset.value = 0; editBanner(); editNews()
}, { flush: 'sync' })
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head"><div><h1>门店装修</h1><p>{{ session?.clubName }}</p></div></header>
    <nav class="ui-toolbar" aria-label="装修内容">
      <button class="ui-btn" :aria-pressed="section==='shop'" @click="section='shop';uploadTarget='price'">门头与价目图</button>
      <button class="ui-btn" :aria-pressed="section==='banners'" @click="section='banners';uploadTarget='banner'">轮播图</button>
      <button class="ui-btn" :aria-pressed="section==='news'" @click="section='news'">公告</button>
      <button class="ui-btn" :aria-pressed="section==='license'" @click="section='license'">营业执照</button>
    </nav>
    <p v-if="off || action.error.value" class="ui-error" role="alert">{{ off || action.error.value }}
      <button v-if="!off && action.canRetry.value" type="button" class="ui-btn" @click="action.retry">重试刚才操作</button></p>
    <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
    <article v-show="section==='shop'" class="ui-panel m1-compose">
      <h2>门头与价目图</h2>
      <p v-if="shop.busy.value" class="ui-status">正在读取门店设置…</p>
      <p v-else-if="shop.error.value" class="ui-error">{{ shop.error.value }} <button class="ui-btn" type="button" @click="shop.refresh">重试</button></p>
      <form v-else-if="shop.value.value" class="m1-compose" @submit.prevent="saveStore">
        <div class="ui-grid">
          <label>门店名称 <input v-model="shopName" class="ui-input" required maxlength="64" :readonly="!can('catalog.write')"></label>
          <label>营业时间 <input v-model="hours" class="ui-input" required maxlength="100" :readonly="!can('catalog.write')"></label>
        </div>
        <label>门头公告 <textarea v-model="notice" class="ui-input" rows="3" maxlength="500" :readonly="!can('catalog.write')"></textarea></label>
        <label>价目图
          <select v-model="priceMedia" class="ui-input" :disabled="!can('catalog.write')">
            <option value="">不展示价目图</option>
            <option v-if="priceMedia && !assets.value.value?.items.some(i => i.id === priceMedia)" :value="priceMedia">图片 #{{ priceMedia }}</option>
            <option v-for="image in assets.value.value?.items" :key="image.id" :value="image.id">{{ image.label || '图片 #' + image.id }}</option>
          </select>
        </label>
        <div class="ui-toolbar">
          <button v-if="can('catalog.write')" class="ui-btn ui-btn--primary" :disabled="action.busy.value">保存门店设置</button>
          <button v-if="shop.value.value.priceListId && priceMedia === shop.value.value.priceListId"
            type="button" class="ui-btn" :disabled="previewBusy" @click="getPrice">预览已保存价目图</button>
        </div>
        <p v-if="previewError" class="ui-error">{{ previewError }}</p>
        <img v-if="preview" :src="preview" class="m1-preview" alt="门店价目图">
      </form>
    </article>
    <article v-if="can('catalog.write')" v-show="section==='shop'||section==='banners'" class="ui-panel m1-compose">
      <h2>选择或上传门店图片</h2>
      <div class="ui-toolbar">
        <button type="button" class="ui-btn" :disabled="mediaOffset === 0 || assets.busy.value" @click="changeMediaPage(-1)">上一页</button>
        <button type="button" class="ui-btn" :disabled="!assets.value.value?.hasMore || assets.busy.value" @click="changeMediaPage(1)">下一页</button>
        <span v-if="assets.busy.value" class="ui-status">正在读取媒体…</span>
      </div>
      <p v-if="assets.error.value" class="ui-error">{{ assets.error.value }} <button class="ui-btn" type="button" @click="assets.refresh">重试</button></p>
      <form class="ui-toolbar" @submit.prevent="submitUpload">
        <label>上传后用于
          <select v-model="uploadTarget" class="ui-input"><option value="price">价目图</option><option value="banner">轮播图</option></select>
        </label>
        <label>JPG 或 PNG <input :key="fileEpoch" type="file" accept="image/png,image/jpeg" @change="uploadFile = selectedFile($event)"></label>
        <button class="ui-btn" :disabled="!uploadFile || action.busy.value">上传并选中</button>
      </form>
      <p>上传后还需保存相应设置才会展示。</p>
      <button v-if="uploadTarget==='banner' && section!=='banners'" class="ui-btn ui-btn--link" @click="section='banners'">前往轮播图</button>
      <button v-if="uploadTarget==='price' && section!=='shop'" class="ui-btn ui-btn--link" @click="section='shop'">前往门头与价目图</button>
    </article>
    <p v-if="(section==='banners'||section==='news') && contents.busy.value" class="ui-skeleton" role="status">正在读取门店内容…</p>
    <div v-if="contents.error.value && (section==='banners'||section==='news')" class="ui-error">{{ contents.error.value }} <button class="ui-btn" type="button" @click="contents.refresh">重新读取</button></div>
    <article v-if="contents.value.value" v-show="section==='banners'" class="ui-panel m1-compose">
      <h2>轮播图</h2>
      <div v-if="contents.value.value.banners.length" class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>标题</th><th>跳转商品</th><th>顺序</th><th>状态</th><th v-if="can('catalog.write')">操作</th></tr></thead>
        <tbody><tr v-for="banner in contents.value.value.banners" :key="banner.id">
          <td>{{ banner.title }}</td><td>{{ banner.productId ?? '未关联' }}</td><td>{{ banner.sortOrder }}</td><td>{{ banner.active ? '已启用' : '已停用' }}</td>
          <td v-if="can('catalog.write')"><button type="button" class="ui-btn" :disabled="action.busy.value" @click="editBanner(banner)">编辑</button></td>
        </tr></tbody></table></div>
      <p v-else class="ui-empty">暂无轮播图。</p>
      <form v-if="can('catalog.write')" class="m1-compose" @submit.prevent="saveBanner">
        <strong>{{ bannerId ? '编辑轮播' : '新增轮播' }}</strong>
        <div class="ui-grid">
          <label>标题 <input v-model="bannerTitle" class="ui-input" required maxlength="80"></label>
          <label>跳转商品 <select v-model="bannerProduct" class="ui-input" required><option value="">选择商品</option>
            <option v-for="product in contents.value.value.products" :key="product.id" :value="product.id">{{ product.title }}{{ product.active ? '' : '（未上架）' }}</option>
          </select></label>
          <label>图片 <select v-model="bannerMedia" class="ui-input" required><option value="">选择图片</option>
            <option v-if="bannerMedia && !assets.value.value?.items.some(i => i.id === bannerMedia)" :value="bannerMedia">图片 #{{ bannerMedia }}</option>
            <option v-for="image in assets.value.value?.items" :key="image.id" :value="image.id">{{ image.label || '图片 #' + image.id }}</option>
          </select></label>
          <label>顺序 <input v-model="bannerOrder" class="ui-input" required></label>
        </div>
        <div class="ui-toolbar"><label><input v-model="bannerActive" type="checkbox">启用</label>
          <button class="ui-btn ui-btn--primary" :disabled="action.busy.value">保存轮播</button>
          <button v-if="bannerId" type="button" class="ui-btn" :disabled="action.busy.value" @click="editBanner()">取消编辑</button></div>
      </form>
    </article>
    <article v-if="contents.value.value" v-show="section==='news'" class="ui-panel m1-compose">
      <h2>门店公告</h2>
      <div v-if="contents.value.value.announcements.length" class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>标题</th><th>摘要</th><th>状态</th><th v-if="can('catalog.write')">操作</th></tr></thead>
        <tbody><tr v-for="news in contents.value.value.announcements" :key="news.id">
          <td>{{ news.title }}</td><td>{{ news.summary }}</td><td>{{ news.published ? '已发布' : '未发布' }}{{ news.pinned ? ' · 置顶' : '' }}</td>
          <td v-if="can('catalog.write')"><button type="button" class="ui-btn" :disabled="action.busy.value" @click="editNews(news)">编辑</button></td>
        </tr></tbody></table></div>
      <p v-else class="ui-empty">暂无公告。</p>
      <form v-if="can('catalog.write')" class="m1-compose" @submit.prevent="saveNews">
        <strong>{{ newsId ? '编辑公告' : '新增公告' }}</strong>
        <label>标题 <input v-model="newsTitle" class="ui-input" required maxlength="100"></label>
        <label>摘要 <input v-model="newsSummary" class="ui-input" maxlength="256"></label>
        <label>正文 <textarea v-model="newsBody" rows="5" maxlength="5000" required class="ui-input"></textarea></label>
        <div class="ui-toolbar"><label><input v-model="pinned" type="checkbox">置顶</label>
          <label><input v-model="published" type="checkbox">发布到门店</label>
          <button class="ui-btn ui-btn--primary" :disabled="action.busy.value">保存公告</button>
          <button v-if="newsId" type="button" class="ui-btn" :disabled="action.busy.value" @click="editNews()">取消编辑</button></div>
        <p>发布到门店公告栏，不会另发短信或消息推送。</p>
      </form>
    </article>
    <article v-show="section==='license'" class="ui-panel m1-compose">
      <h2>营业执照公示</h2>
      <p v-if="licenseStatus.busy.value" class="ui-status">正在读取公示状态…</p>
      <p v-else-if="licenseStatus.error.value" class="ui-error">{{ licenseStatus.error.value }}
        <button type="button" class="ui-btn" @click="licenseStatus.refresh">重试</button></p>
      <template v-else-if="licenseStatus.value.value">
        <p class="ui-status">{{ licenseStatus.value.value.published ? '已公示' : '未公示' }}</p>
        <p v-if="!licenseStatus.value.value.canManage">只有拥有装修权限的当前店主可变更公示。</p>
        <p v-else-if="!licenseStatus.value.value.canPublish">验证服务未就绪，暂不能发布新公示图。</p>
        <form v-if="licenseStatus.value.value.canPublish && session?.owner && can('catalog.write')" class="m1-compose" @submit.prevent="disclose">
          <label>已打码执照 JPG 或 PNG（2 MiB 内） <input :key="'license-'+fileEpoch" type="file" accept="image/png,image/jpeg" @change="licenseFile = selectedFile($event)"></label>
          <label><input v-model="redacted" type="checkbox" required>我已遮盖不宜公开的信息，仅上传用于公示的版本。</label>
          <div><button class="ui-btn ui-btn--primary" :disabled="!redacted || !licenseFile || action.busy.value">发布公示图</button></div>
        </form>
        <div v-if="licenseStatus.value.value.canManage && licenseStatus.value.value.hasImage && session?.owner && can('catalog.write')">
          <button type="button" class="ui-btn ui-btn--danger" :disabled="action.busy.value" @click="revoke">撤下公示</button>
        </div>
      </template>
    </article>
  </section>
</template>

<style scoped>
.m1-compose { display:grid; grid-template-columns:minmax(0,1fr); gap: 1rem; }
.m1-compose label:not(.ui-toolbar label) { display: grid; gap: .38rem; }
.m1-preview { max-width: min(100%, 540px); max-height: 420px; object-fit: contain; object-position: left; }
</style>
