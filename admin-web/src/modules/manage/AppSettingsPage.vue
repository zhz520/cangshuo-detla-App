<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, Refresh } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'

const { api, session, can, navigate } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const loading = ref(false)
const saving = ref(false)
const form = reactive({
  entryMode: 'INVITE_FIRST',
  inviteGateTitle: '欢迎进入专属俱乐部空间',
  inviteGateSubtitle: '输入俱乐部邀请码直达门店，或先浏览官方直营体验站',
  officialDemoEnabled: true,
  officialDemoCardTitle: '官方直营体验空间',
  officialDemoCardDesc: '官方示范价目、9秒声线与完整下单流程体验',
  maintenanceEnabled: false,
  maintenanceMessage: '系统维护中，请稍后重试',
})
let ctrl: AbortController | undefined

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true
  try {
    if (!session.value || !can('A10.read')) return
    const res = await api.get('/ops/manage/app/settings', {
      decode: v => v as typeof form,
      signal,
    })
    if (!signal.aborted) Object.assign(form, res)
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

async function save() {
  if (!superAdmin.value || saving.value) return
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
  <div class="eladmin-page">
    <div class="eladmin-table-card" v-loading="loading">
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:18px">
        <strong style="font-size:15px">App 运行模式与入口配置</strong>
        <div>
          <el-button :icon="Refresh" :loading="loading" @click="load()">刷新</el-button>
          <el-button v-if="superAdmin" type="primary" :icon="Check" :loading="saving" @click="save">保存配置</el-button>
        </div>
      </div>

      <el-form label-width="140px" style="max-width:700px" :disabled="!superAdmin">
        <el-form-item label="首次进入模式">
          <el-radio-group v-model="form.entryMode">
            <el-radio value="INVITE_FIRST">先输入邀请码（跳过后展示官方体验站列表）</el-radio>
            <el-radio value="DIRECT_DEMO">直接进入官方体验空间</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="邀请页主标题">
          <el-input v-model="form.inviteGateTitle" maxlength="80" />
        </el-form-item>
        <el-form-item label="邀请页副标题">
          <el-input v-model="form.inviteGateSubtitle" maxlength="200" />
        </el-form-item>
        <el-divider />
        <el-form-item label="开放官方体验站">
          <el-switch v-model="form.officialDemoEnabled" active-text="对外展示官方体验站" />
        </el-form-item>
        <el-form-item label="体验站卡片标题">
          <el-input v-model="form.officialDemoCardTitle" maxlength="64" />
        </el-form-item>
        <el-form-item label="体验站卡片简介">
          <el-input v-model="form.officialDemoCardDesc" type="textarea" :rows="2" maxlength="200" />
        </el-form-item>
        <el-divider />
        <el-form-item label="全局维护模式">
          <el-tag :type="form.maintenanceEnabled ? 'warning' : 'info'">{{ form.maintenanceEnabled ? '维护中' : '正常运行' }}</el-tag>
          <span v-if="form.maintenanceMessage" class="maintenance-note">{{ form.maintenanceMessage }}</span>
        </el-form-item>
      </el-form>
      <el-button v-if="can('A1.read')" link @click="navigate('a1.dashboard')">前往经营大盘查看或调整维护设置</el-button>
    </div>
  </div>
</template>
