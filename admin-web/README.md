# 平台 PC 后台

本目录独立运行 Vue 3、TypeScript、Vite。使用 Node 22.13.0、pnpm 10.2.0 和本机依赖缓存。只通过同源 Java 平台 API，不连接生产、不读取商家会话。

~~~powershell
$env:Path = 'D:\codeStudy\nodejs;' + $env:Path
$env:COREPACK_ENABLE_NETWORK = '0'
$env:npm_config_offline = 'true'
$env:PLATFORM_LOCAL_API_PORT = '31867'
$pnpm = Join-Path $env:APPDATA 'npm\node_modules\pnpm\bin\pnpm.cjs'
& 'D:\codeStudy\nodejs\node.exe' $pnpm install --offline --ignore-scripts --frozen-lockfile
if ($LASTEXITCODE -ne 0) { throw '本机缓存无法安装' }
& 'D:\codeStudy\nodejs\node.exe' $pnpm run typecheck
if ($LASTEXITCODE -ne 0) { throw '类型检查失败' }
& 'D:\codeStudy\nodejs\node.exe' $pnpm test
if ($LASTEXITCODE -ne 0) { throw '测试失败' }
& 'D:\codeStudy\nodejs\node.exe' $pnpm run build
if ($LASTEXITCODE -ne 0) { throw '构建失败' }
~~~

开发/预览仅监听 127.0.0.1（5178/4178），将列出的平台路径交给本机 Java，不替换 Host、不代理 WebSocket。构建产物在 dist。正式站点若以后获批准，可由运维以同源方式配置单一入口，保留严格来源策略；本工程不修改部署配置。

## 权限与签署

平台会话令牌只放内存，页面刷新后重新登录。应用在角色刷新、退出或到期后废止旧作用域。没有独立证明时，只可查询或预检，不能代为签署。受控 Web 操作展示权限、确切意图、随机请求标识，独立签署器完成后可手动提交证明。输入立即清空。同一未确认请求重试需使用原请求及有效独立证明，不自动换键。

需要本机审批链、历史托管授权或外部凭据的操作不能从普通网页触发。资料工单没有授权时不提供原件，聊天巡检未核验不会渲染为正常，域名只展示已验证的自有可用来源，账号工单转交不代表已注销。旧式直接签署接口不进入浏览器访问白名单。
