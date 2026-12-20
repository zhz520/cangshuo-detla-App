import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'

const read = path => readFileSync(new URL('../' + path, import.meta.url), 'utf8')
const components = readdirSync(new URL('../src/', import.meta.url), { recursive: true })
  .filter(file => file.endsWith('.vue'))
  .map(file => [file, read('src/' + file.replaceAll('\\', '/'))])

test('boot and session use accessible, textless Art dots with no inline code', () => {
  const html = read('index.html')
  const loading = read('src/components/art/ArtLoading.vue')
  for (const source of [html, loading]) {
    assert.match(source, /role="status" aria-label="加载中"/)
    assert.equal(source.match(/class="art-dot"/g)?.length, 4)
    assert.doesNotMatch(source, /<style|v-html|<script(?! [^>]*(?:src=|setup))/)
  }
  const app = read('src/app/AdminApp.vue')
  assert.match(app, /<ArtLoading v-if="checkingSession" full/)
  assert.doesNotMatch(app, /登录成功|已退出登录/)
  assert.match(read('src/ui/art-motion.css'), /prefers-reduced-motion: reduce/)
})

test('workspaces share Art loading, form and table paths', () => {
  for (const [name, source] of components) {
    assert.doesNotMatch(source, /正在恢复|恢复安全会话|正在读取|加载中…|v-loading=|<el-skeleton|ui-skeleton/, name)
    assert.doesNotMatch(source, /<(?:table|form|el-table|el-form)(?=[ >\n])/, name)
    assert.doesNotMatch(source, /translateY\(|scale\(|v-html=|<KeepAlive/, name)
  }
})

test('native inputs keep their validation and refs inside Art controls only', () => {
  for (const [name, source] of components) {
    if (name.replaceAll('\\', '/').startsWith('components/art/')) continue
    const withoutSlots = source.replace(/<Art(?:Check|Field)\b[^>]*>\s*<input\b[^>]*\/>\s*<\/Art(?:Check|Field)>/g, '')
    assert.doesNotMatch(withoutSlots, /<(?:input|select|textarea|button|audio|video)\b/, name)
  }
  assert.match(read('src/components/art/ArtRequiredSelect.vue'), /required[\s\S]+@invalid\.prevent/)
  assert.match(read('src/components/art/ArtFilePicker.vue'), /type="file"[^>]+@change="choose"/)
  assert.match(read('src/features/compliance/AccessPage.vue'), /<ArtField secret><input type="password" name="currentPassword"/)
})
