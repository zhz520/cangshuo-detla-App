<script setup lang="ts">
import ArtField from '../../components/art/ArtField.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtDrawer from '../../components/art/ArtDrawer.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import { platforms } from './contracts'
import { patchCanActivate, releaseCanActivate } from '../manage/drafts'
import type { patchDraft, releaseDraft } from './deliveryDraft'

defineProps<{
  busy: boolean
  relForm: ReturnType<typeof releaseDraft>
  patchForm: ReturnType<typeof patchDraft>
}>()
const showRelForm = defineModel<boolean>('showRelForm', { required: true })
const showPatchForm = defineModel<boolean>('showPatchForm', { required: true })
const emit = defineEmits<{ constrainRelease: []; constrainPatch: []; saveRelease: []; savePatch: [] }>()
</script>
<template>
    <ArtDrawer v-model="showRelForm" :title="relForm.releaseId ? '编辑版本包' : '新增版本包'" size="500px" destroy-on-close>
      <ArtForm id="rel-form" class="dv-form" @submit.prevent="emit('saveRelease')">
        <label>平台<ElSelect v-model="relForm.clientType" class="art-choice" @change="emit('constrainRelease')" :teleported="false"><ElOption v-for="(n, k) in platforms" :key="k" :value="k" :label="(n)" /></ElSelect></label>
        <label>更新类型<ElSelect v-model="relForm.updateMode" class="art-choice" @change="emit('constrainRelease')" :teleported="false"><ElOption value="OPTIONAL" label="普通更新" /><ElOption value="MANDATORY" label="强制更新（草稿）" /></ElSelect></label>
        <label>版本号<ElInput v-model.trim="relForm.versionName" class="art-field" required maxlength="31" placeholder="1.0.1" /></label>
        <label>版本码<ArtField><input v-model.number="relForm.versionCode" type="number" min="1" required /></ArtField></label>
        <label v-if="relForm.updateMode === 'MANDATORY'">最低版本码<ArtField><input v-model.number="relForm.minimumCode" type="number" min="1" :max="relForm.versionCode" required /></ArtField></label>
        <label v-else>灰度（万分比）<ArtField><input v-model.number="relForm.rolloutBps" type="number" min="0" max="10000" required /></ArtField></label>
        <label>状态<ElSelect v-model="relForm.status" class="art-choice" :teleported="false"><ElOption value="DRAFT" label="草稿" /><ElOption v-if="releaseCanActivate(relForm.clientType, relForm.updateMode)" value="ACTIVE" label="立即生效" /><ElOption value="DISABLED" label="停用" /></ElSelect></label>
        <label>APK 下载地址（HTTPS）<ElInput v-model.trim="relForm.downloadUrl" class="art-field" placeholder="https://club.idcgov.cn/releases/android/..." /></label>
        <label>APK SHA-256<ElInput v-model.trim="relForm.apkSha256" class="art-field" maxlength="64" placeholder="64 位小写十六进制" /></label>
        <label>安装包大小（字节）<ArtField><input v-model.number="relForm.apkBytes" type="number" min="0" /></ArtField></label>
        <label>更新说明<ElInput type="textarea" v-model.trim="relForm.notes" class="art-field" maxlength="600" required /></label>
      </ArtForm>
      <template #footer>
        <ArtButton native-type="button" class="ui-btn" :disabled="busy" @click="showRelForm = false">取消</ArtButton>
        <ArtButton type="primary" native-type="submit" form="rel-form" class="ui-btn ui-btn--primary" :disabled="busy">保存</ArtButton>
      </template>
    </ArtDrawer>

    <ArtDrawer v-model="showPatchForm" :title="patchForm.patchId ? '编辑热更新' : '新增热更新'" size="500px" destroy-on-close>
      <ArtForm id="patch-form" class="dv-form" @submit.prevent="emit('savePatch')">
        <label>平台<ElSelect v-model="patchForm.clientType" class="art-choice" @change="emit('constrainPatch')" :teleported="false"><ElOption v-for="(n, k) in platforms" :key="k" :value="k" :label="(n)" /></ElSelect></label>
        <label>层级<ElSelect v-model="patchForm.patchKind" class="art-choice" @change="emit('constrainPatch')" :teleported="false"><ElOption value="CONFIG" label="L1 远程配置" /><ElOption value="NATIVE_PATCH" label="L2 原生补丁（草稿）" /></ElSelect></label>
        <label v-if="patchForm.patchKind === 'NATIVE_PATCH'">目标基准版本码<ArtField><input v-model.number="patchForm.baseVersionCode" type="number" min="1" required /></ArtField></label>
        <label>补丁版本号<ArtField><input v-model.number="patchForm.patchVersion" type="number" min="1" required /></ArtField></label>
        <label>灰度（万分比）<ArtField><input v-model.number="patchForm.rolloutBps" type="number" min="0" max="10000" required /></ArtField></label>
        <label>状态<ElSelect v-model="patchForm.status" class="art-choice" :teleported="false"><ElOption value="DRAFT" label="草稿" /><ElOption v-if="patchCanActivate(patchForm.clientType, patchForm.patchKind)" value="ACTIVE" label="立即生效" /><ElOption value="DISABLED" label="停用" /></ElSelect></label>
        <template v-if="patchForm.patchKind === 'NATIVE_PATCH'">
          <label>补丁 URL（HTTPS）<ElInput v-model.trim="patchForm.downloadUrl" class="art-field" required /></label>
          <label>补丁 SHA-256<ElInput v-model.trim="patchForm.patchSha256" class="art-field" maxlength="64" required /></label>
          <label>RSA 签名（可选）<ElInput v-model.trim="patchForm.patchSignature" class="art-field" maxlength="512" /></label>
          <label>字节数<ArtField><input v-model.number="patchForm.patchBytes" type="number" min="0" /></ArtField></label>
        </template>
        <label v-else>配置 JSON<ElInput type="textarea" v-model="patchForm.configText" class="art-field" rows="5" /></label>
        <label>说明<ElInput v-model.trim="patchForm.notes" class="art-field" maxlength="600" required /></label>
      </ArtForm>
      <template #footer>
        <ArtButton native-type="button" class="ui-btn" :disabled="busy" @click="showPatchForm = false">取消</ArtButton>
        <ArtButton type="primary" native-type="submit" form="patch-form" class="ui-btn ui-btn--primary" :disabled="busy">保存</ArtButton>
      </template>
    </ArtDrawer>
</template>
<style scoped>
.dv-form{display:grid;gap:14px}
.dv-form label{display:grid;gap:6px;font-size:13px;color:var(--ui-text-secondary)}
.dv-form :is(.art-field, .art-control){width:100%}
</style>
