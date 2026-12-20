import type { Platform } from './contracts'
import { defaultL1Config } from '../manage/drafts'

export const releaseDraft = () => ({
  releaseId: '', clientType: 'APP_ANDROID' as Platform, versionCode: 2, versionName: '1.0.1',
  updateMode: 'OPTIONAL' as 'OPTIONAL' | 'MANDATORY', minimumCode: 0, rolloutBps: 10000,
  downloadUrl: '', apkSha256: '', apkBytes: 0, notes: '', status: 'DRAFT' as 'DRAFT' | 'ACTIVE' | 'DISABLED',
})
export const patchDraft = () => ({
  patchId: '', clientType: 'APP_ANDROID' as Platform, patchKind: 'CONFIG' as 'CONFIG' | 'NATIVE_PATCH',
  baseVersionCode: 1, patchVersion: 1, rolloutBps: 10000, downloadUrl: '', patchSha256: '',
  patchSignature: '', patchBytes: 0, configText: defaultL1Config, notes: '', status: 'DRAFT' as 'DRAFT' | 'ACTIVE' | 'DISABLED',
})
