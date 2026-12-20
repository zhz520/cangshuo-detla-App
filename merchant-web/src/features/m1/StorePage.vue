<script setup lang="ts">
import ArtConfirmButton from '../../ui/art/ArtConfirmButton.vue'
import ArtRequiredCheck from '../../ui/art/ArtRequiredCheck.vue'
import ArtRequiredSelect from '../../ui/art/ArtRequiredSelect.vue'
import ArtFilePicker from '../../ui/art/ArtFilePicker.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
import { ElTabs, ElTabPane } from 'element-plus/es/components/tabs/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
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
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
function selectSection(name: string | number) {
  section.value = name as 'shop' | 'banners' | 'news' | 'license'
  if (name === 'shop') uploadTarget.value = 'price'
  else if (name === 'banners') uploadTarget.value = 'banner'
}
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
  if (!can('catalog.write') || !session.value?.owner || !info?.canManage || !info.hasImage) return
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
    <header class="art-card-header ui-page-head"><div><h1>门店装修</h1><p>{{ session?.clubName }}</p></div></header>
    <ElTabs :model-value="section" @tab-change="selectSection">
      <ElTabPane name="shop" label="门头与价目图" />
      <ElTabPane name="banners" label="轮播图" />
      <ElTabPane name="news" label="公告" />
      <ElTabPane name="license" label="营业执照" />
    </ElTabs>
    <ElAlert v-if="off || action.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ off || action.error.value }}
      <ArtButton v-if="!off && action.canRetry.value" class="ui-btn" @click="action.retry">重试</ArtButton></template></ElAlert>
    <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
    <article v-show="section==='shop'" class="art-card ui-panel m1-compose">
      <h2>门头与价目图</h2>
      <ArtLoading v-if="shop.busy.value"/>
      <ElAlert v-else-if="shop.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ shop.error.value }} <ArtButton class="ui-btn" @click="shop.refresh">重试</ArtButton></template></ElAlert>
      <ArtForm v-else-if="shop.value.value" class="m1-compose" @submit.prevent="saveStore">
        <div class="ui-grid">
          <label>门店名称 <ElInput v-model="shopName" class="art-input" required maxlength="64" :readonly="!can('catalog.write')"/></label>
          <label>营业时间 <ElInput v-model="hours" class="art-input" required maxlength="100" :readonly="!can('catalog.write')"/></label>
        </div>
        <label>门头公告 <ElInput type="textarea" v-model="notice" class="art-input" :rows="3" maxlength="500" :readonly="!can('catalog.write')"/></label>
        <label>价目图
          <ElSelect v-model="priceMedia" class="art-select" :disabled="!can('catalog.write')" :empty-values="[null,undefined]">
            <ElOption value="" label="不展示价目图"/>
            <ElOption v-if="priceMedia && !assets.value.value?.items.some(i => i.id === priceMedia)" :value="priceMedia" :label="'图片 #' + (priceMedia)"/>
            <ElOption v-for="image in assets.value.value?.items" :key="image.id" :value="image.id" :label="image.label || '图片 #' + image.id"/>
          </ElSelect>
        </label>
        <div class="ui-toolbar">
          <ArtButton native-type="submit" type="primary" v-if="can('catalog.write')" class="ui-btn ui-btn--primary" :disabled="action.busy.value" :loading="action.busy.value">保存门店设置</ArtButton>
          <ArtButton v-if="shop.value.value.priceListId && priceMedia === shop.value.value.priceListId"
            class="ui-btn" :disabled="previewBusy" @click="getPrice">预览已保存价目图</ArtButton>
        </div>
        <ElAlert v-if="previewError" class="ui-error" type="error" :closable="false"><template #title>{{ previewError }}</template></ElAlert>
        <img v-if="preview" :src="preview" class="m1-preview" alt="门店价目图">
      </ArtForm>
    </article>
    <article v-if="can('catalog.write')" v-show="section==='shop'||section==='banners'" class="art-card ui-panel m1-compose">
      <h2>选择或上传门店图片</h2>
      <div class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="mediaOffset === 0 || assets.busy.value" @click="changeMediaPage(-1)">上一页</ArtButton>
        <ArtButton class="ui-btn" :disabled="!assets.value.value?.hasMore || assets.busy.value" @click="changeMediaPage(1)">下一页</ArtButton>
        <ArtLoading v-if="assets.busy.value" inline/>
      </div>
      <ElAlert v-if="assets.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ assets.error.value }} <ArtButton class="ui-btn" @click="assets.refresh">重试</ArtButton></template></ElAlert>
      <ArtForm class="ui-toolbar" @submit.prevent="submitUpload">
        <label>上传后用于
          <ElSelect v-model="uploadTarget" class="art-select" :empty-values="[null,undefined]"><ElOption value="price" label="价目图"/><ElOption value="banner" label="轮播图"/></ElSelect>
        </label>
        <ArtFilePicker label="选择图片（JPG / PNG）" :file="uploadFile" :key="fileEpoch" @change="uploadFile = selectedFile($event)"/>
        <ArtButton native-type="submit" class="ui-btn" :disabled="!uploadFile || action.busy.value" :loading="action.busy.value">上传并选中</ArtButton>
      </ArtForm>
      <p>上传后还需保存相应设置才会展示。</p>
      <ArtButton type="primary" link v-if="uploadTarget==='banner' && section!=='banners'" class="ui-btn ui-btn--link" @click="section='banners'">前往轮播图</ArtButton>
      <ArtButton type="primary" link v-if="uploadTarget==='price' && section!=='shop'" class="ui-btn ui-btn--link" @click="section='shop'">前往门头与价目图</ArtButton>
    </article>
    <ArtLoading v-if="(section==='banners'||section==='news') && contents.busy.value"/>
    <ElAlert v-if="contents.error.value && (section==='banners'||section==='news')" class="ui-error" type="error" :closable="false"><template #title>{{ contents.error.value }} <ArtButton class="ui-btn" @click="contents.refresh">重试</ArtButton></template></ElAlert>
    <article v-if="contents.value.value" v-show="section==='banners'" class="art-card ui-panel m1-compose" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="轮播图"
        :loading="contents.busy.value"
        @refresh="contents.refresh"
      />
      <div v-if="contents.value.value.banners.length" class="ui-table-wrap"><ArtTable :data="contents.value.value.banners" row-key="id" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
          { prop:'title', label:'标题', minWidth:164 },
          { prop:'productId', label:'跳转商品', minWidth:96 },
          { prop:'sortOrder', label:'顺序', minWidth:96 },
          { prop:'active', label:'状态', minWidth:96 },
          ...(can('catalog.write') ? [{ prop:'actions', label:'操作', minWidth:144 }] : []),
        ]">
          <template #title="{ row:banner }">{{ banner.title }}</template>
          <template #productId="{ row:banner }">{{ banner.productId ?? '未关联' }}</template>
          <template #sortOrder="{ row:banner }">{{ banner.sortOrder }}</template>
          <template #active="{ row:banner }">{{ banner.active ? '已启用' : '已停用' }}</template>
          <template #actions="{ row:banner }"><ArtButton class="ui-btn" :disabled="action.busy.value" @click="editBanner(banner)">编辑</ArtButton></template>
        </ArtTable></div>
      <ArtEmpty v-else>暂无轮播图。</ArtEmpty>
      <ArtForm v-if="can('catalog.write')" class="m1-compose" @submit.prevent="saveBanner">
        <strong>{{ bannerId ? '编辑轮播' : '新增轮播' }}</strong>
        <div class="ui-grid">
          <label>标题 <ElInput v-model="bannerTitle" class="art-input" required maxlength="80"/></label>
          <ArtRequiredSelect v-model="bannerProduct" label="跳转商品" placeholder="选择商品"
            :options="contents.value.value.products.map(p=>({value:p.id,label:p.title+(p.active?'':'（未上架）')}))"/>
          <ArtRequiredSelect v-model="bannerMedia" label="图片" placeholder="选择图片"
            :options="[
              ...(bannerMedia && !assets.value.value?.items.some(i=>i.id===bannerMedia) ? [{value:bannerMedia,label:'图片 #'+bannerMedia}] : []),
              ...(assets.value.value?.items ?? []).map(i=>({value:i.id,label:i.label || '图片 #'+i.id}))
            ]"/>
          <label>顺序 <ElInput v-model="bannerOrder" class="art-input" required/></label>
        </div>
        <div class="ui-toolbar"><ElCheckbox v-model="bannerActive">启用</ElCheckbox>
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="action.busy.value" :loading="action.busy.value">保存轮播</ArtButton>
          <ArtButton v-if="bannerId" class="ui-btn" :disabled="action.busy.value" @click="editBanner()">取消编辑</ArtButton></div>
      </ArtForm>
    </article>
    <article v-if="contents.value.value" v-show="section==='news'" class="art-card ui-panel m1-compose" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="门店公告"
        :loading="contents.busy.value"
        @refresh="contents.refresh"
      />
      <div v-if="contents.value.value.announcements.length" class="ui-table-wrap"><ArtTable :data="contents.value.value.announcements" row-key="id" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
          { prop:'title', label:'标题', minWidth:164 },
          { prop:'summary', label:'摘要', minWidth:164 },
          { prop:'published', label:'状态', minWidth:96 },
          ...(can('catalog.write') ? [{ prop:'actions', label:'操作', minWidth:144 }] : []),
        ]">
          <template #title="{ row:news }">{{ news.title }}</template>
          <template #summary="{ row:news }">{{ news.summary }}</template>
          <template #published="{ row:news }">{{ news.published ? '已发布' : '未发布' }}{{ news.pinned ? ' · 置顶' : '' }}</template>
          <template #actions="{ row:news }"><ArtButton class="ui-btn" :disabled="action.busy.value" @click="editNews(news)">编辑</ArtButton></template>
        </ArtTable></div>
      <ArtEmpty v-else>暂无公告。</ArtEmpty>
      <ArtForm v-if="can('catalog.write')" class="m1-compose" @submit.prevent="saveNews">
        <strong>{{ newsId ? '编辑公告' : '新增公告' }}</strong>
        <label>标题 <ElInput v-model="newsTitle" class="art-input" required maxlength="100"/></label>
        <label>摘要 <ElInput v-model="newsSummary" class="art-input" maxlength="256"/></label>
        <label>正文 <ElInput type="textarea" v-model="newsBody" :rows="5" maxlength="5000" required class="art-input"/></label>
        <div class="ui-toolbar"><ElCheckbox v-model="pinned">置顶</ElCheckbox>
          <ElCheckbox v-model="published">发布到门店</ElCheckbox>
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="action.busy.value" :loading="action.busy.value">保存公告</ArtButton>
          <ArtButton v-if="newsId" class="ui-btn" :disabled="action.busy.value" @click="editNews()">取消编辑</ArtButton></div>
        <p>发布到门店公告栏，不会另发短信或消息推送。</p>
      </ArtForm>
    </article>
    <article v-show="section==='license'" class="art-card ui-panel m1-compose">
      <h2>营业执照公示</h2>
      <ArtLoading v-if="licenseStatus.busy.value"/>
      <ElAlert v-else-if="licenseStatus.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ licenseStatus.error.value }}
        <ArtButton class="ui-btn" @click="licenseStatus.refresh">重试</ArtButton></template></ElAlert>
      <template v-else-if="licenseStatus.value.value">
        <p class="ui-status">{{ licenseStatus.value.value.published ? '已公示' : '未公示' }}</p>
        <p v-if="!licenseStatus.value.value.canManage">只有拥有装修权限的当前店主可变更公示。</p>
        <p v-else-if="!licenseStatus.value.value.canPublish">验证服务未就绪，暂不能发布新公示图。</p>
        <ArtForm v-if="licenseStatus.value.value.canPublish && session?.owner && can('catalog.write')" class="m1-compose" @submit.prevent="disclose">
          <ArtFilePicker label="选择已打码执照（JPG / PNG，2 MiB 内）" :file="licenseFile" :key="'license-'+fileEpoch" @change="licenseFile = selectedFile($event)"/>
          <ArtRequiredCheck v-model="redacted">我已遮盖不宜公开的信息，仅上传用于公示的版本。</ArtRequiredCheck>
          <div><ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="!redacted || !licenseFile || action.busy.value" :loading="action.busy.value">发布公示图</ArtButton></div>
        </ArtForm>
        <div v-if="licenseStatus.value.value.canManage && licenseStatus.value.value.hasImage && session?.owner && can('catalog.write')">
          <ArtConfirmButton :key="licenseStatus.value.value.revision" label="撤下公示" question="撤下当前公示图？"
            :disabled="action.busy.value" @confirm="revoke"/>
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
