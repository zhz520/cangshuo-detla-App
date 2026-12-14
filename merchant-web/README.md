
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
