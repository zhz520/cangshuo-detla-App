<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, Refresh } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'

const { api, session, can, navigate } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true && can('A10.write'))
const loading = ref(false)
const saving = ref(false)
const ready = ref(false)
const form = reactive({
  entryMode: '', inviteGateTitle: '', inviteGateSubtitle: '', officialDemoEnabled: false,
  officialDemoCardTitle: '', officialDemoCardDesc: '', maintenanceEnabled: false, maintenanceMessage: '',
})
const invalidMode = computed(() => form.entryMode === 'DIRECT_DEMO' && !form.officialDemoEnabled)
let ctrl: AbortController | undefined

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  ready.value = false; loading.value = true
  try {
    if (!session.value || !can('A10.read')) return
    const res = await api.get('/ops/manage/app/settings', {
      decode: v => v as typeof form,
      signal,
    })
    if (!signal.aborted) { Object.assign(form, res); ready.value = true }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

async function save() {
  if (!superAdmin.value || saving.value || !ready.value || invalidMode.value) return
  if (!form.inviteGateTitle.trim() || !form.officialDemoCardTitle.trim()) {
    ElMessage.warning('请填写邀请页标题和官方体验站卡片标题'); return
  }
  saving.value = true
  try {
    await api.prepareWrite('POST', '/ops/manage/app/settings/save', {
      body: { entryMode: form.entryMode, inviteGateTitle: form.inviteGateTitle,
        inviteGateSubtitle: form.inviteGateSubtitle, officialDemoEnabled: form.officialDemoEnabled,
        officialDemoCardTitle: form.officialDemoCardTitle, officialDemoCardDesc: form.officialDemoCardDesc },
      decode: v => v,
    }).run()
    ElMessage.success('App 运行配置已保存')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

watch(() => session.value?.epoch, () => { void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="art-page">
    <ArtCard as="div" class="art-table-card" :loading="loading">
      <div class="settings-head">
        <strong style="font-size:15px">首次进入</strong>
        <div>
          <ArtButton :icon="Refresh" :disabled="saving" :loading="loading" @click="load()">刷新</ArtButton>
          <ArtButton v-if="superAdmin" type="primary" :icon="Check" :disabled="!ready || invalidMode" :loading="saving" @click="save">保存配置</ArtButton>
        </div>
      </div>

      <div v-if="ready" class="settings-grid">
      <ArtForm label-position="top" :disabled="!superAdmin || saving">
        <el-form-item label="访客入口">
          <el-radio-group v-model="form.entryMode">
            <el-radio value="INVITE_FIRST">优先展示邀请码</el-radio>
            <el-radio value="DIRECT_DEMO">直接进入官方体验空间</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="邀请页主标题">
          <el-input v-model="form.inviteGateTitle" show-word-limit maxlength="80" />
        </el-form-item>
        <el-form-item label="邀请页副标题">
          <el-input v-model="form.inviteGateSubtitle" show-word-limit maxlength="200" />
        </el-form-item>
        <el-divider />
        <el-form-item label="开放官方体验站">
          <el-switch v-model="form.officialDemoEnabled" active-text="对访客可见" />
        </el-form-item>
        <el-form-item label="体验站卡片标题">
          <el-input v-model="form.officialDemoCardTitle" show-word-limit maxlength="64" />
        </el-form-item>
        <el-form-item label="体验站卡片简介">
          <el-input v-model="form.officialDemoCardDesc" type="textarea" :rows="2" show-word-limit maxlength="200" />
        </el-form-item>
        <el-divider />
        <el-form-item label="全局维护模式">
          <el-tag :type="form.maintenanceEnabled ? 'warning' : 'info'">{{ form.maintenanceEnabled ? '维护中' : '正常运行' }}</el-tag>
          <span v-if="form.maintenanceEnabled && form.maintenanceMessage" class="maintenance-note">{{ form.maintenanceMessage }}</span>
        </el-form-item>
      </ArtForm>
      <aside class="entry-preview">
        <small>访客预览</small>
        <el-alert v-if="invalidMode" type="warning" :closable="false" title="直接进入体验空间时必须开放体验站" />
        <template v-else>
          <template v-if="form.entryMode === 'INVITE_FIRST'">
            <h2>{{ form.inviteGateTitle }}</h2>
            <p>{{ form.inviteGateSubtitle }}</p>
          </template>
          <section v-if="form.officialDemoEnabled">
            <strong>{{ form.officialDemoCardTitle }}</strong>
            <p>{{ form.officialDemoCardDesc }}</p>
          </section>
        </template>
        <ArtButton v-if="can('A1.read')" link type="primary" @click="navigate('a1.dashboard')">查看维护设置</ArtButton>
      </aside>
      </div>
    </ArtCard>
  </div>
</template>

<style scoped>
.settings-head { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 20px; }
.settings-grid { display: grid; grid-template-columns: minmax(0, 640px) minmax(240px, 360px); gap: 32px; }
.entry-preview { background: var(--surface-subtle); border-radius: var(--radius); padding: 22px; align-self: start; overflow-wrap: anywhere; }
.entry-preview small { display: block; margin-bottom: 18px; color: var(--muted); }
.entry-preview section { background: var(--surface); padding: 18px; border-radius: var(--radius-sm); margin: 18px 0; }
.entry-preview p { color: var(--ink-secondary); margin: 8px 0 0; white-space: pre-wrap; }
.entry-preview button { margin-top: 16px; }
@media (max-width: 900px) { .settings-grid { grid-template-columns: minmax(0, 1fr); } }
</style>
