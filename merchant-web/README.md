
# 商家 PC 工作台

Vue 3、TypeScript、Vite。仅连接同源的真实 Java 商家接口；无商家数据样本、浏览器持久令牌或本地数据兜底。工程约定见仓库 AGENTS.md 和 docs/PC_MERCHANT_API.md。

## Windows 离线验证

在已填充依赖的 pnpm 本地仓库上运行。若缓存不完整，停止并报告缺项，不从外部下载。环境变量只接受本机 Java 端口，默认 31867；Vite 仅绑定 127.0.0.1，不覆盖 Host/Origin。

~~~powershell
$node = 'D:\codeStudy\nodejs\node.exe'
$pnpm = Join-Path $env:APPDATA 'npm\node_modules\pnpm\bin\pnpm.cjs'
$env:COREPACK_ENABLE_NETWORK = '0'
$env:MERCHANT_LOCAL_API_PORT = '31867'
& $node $pnpm install --offline --ignore-scripts --frozen-lockfile
if ($LASTEXITCODE -ne 0) { throw '离线依赖不可用' }
& $node $pnpm run typecheck
if ($LASTEXITCODE -ne 0) { throw '类型检查失败' }
& $node $pnpm test
if ($LASTEXITCODE -ne 0) { throw '测试失败' }
& $node $pnpm run build
if ($LASTEXITCODE -ne 0) { throw '构建失败' }
& $node $pnpm run preview
~~~

预览仅由本机浏览器打开 http://127.0.0.1:4177/，使用经授权的本机隔离库员工登录。公开发布须另行审查同源 HTTPS、反代、会话和静态资源配置，不能把 Vite 服务对公网开放。

## 商家端界面与验收

Art Design Pro 源码版本、路径和 MIT 声明随构建发布，见 [许可清单](public/art-design-pro.LICENSE.txt)。src/ui/art 保留布局、表单、表格和卡片插槽；登录和工作区只接本店会话与通过权限过滤的路由。不得引入示例账号、历史搜索持久化、跨店页面缓存、外部图标服务或演示数据。

- 加载是系统职责，用户无需知道内部步骤。启动、恢复会话、异步路由和数据等待共用四点动画，无障碍名称仅为“加载中”。禁止把会话恢复、身份核验、接口请求等过程写在页面上。出错时说清用户能做什么；资金结果未确认、不可重复提交等必要风险提示不能删。
- 新列表使用 ArtTable 与服务端返回的游标，不臆造总页数；金额展示不转浮点。可见控件使用本地 Art / Element Plus。必选下拉、确认框和日期通过不可见的原生字段保留浏览器约束，文件选择器只转交本地文件事件，不自行上传。业务按钮统一使用 ArtButton，只有明确的提交按钮才用 native-type="submit"。
- 验收覆盖首屏、慢网、无权限、空结果、失败重试、重复提交防护、换店、退出、键盘搜索与弹窗互斥。只用淡入和横向过渡；减弱动态效果时禁用动效；小图标无灰底。
