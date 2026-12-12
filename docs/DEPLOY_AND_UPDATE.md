# Club 服务部署与更新

## 当前部署（2026-12-12）

- 154.201.90.33，Ubuntu 24.04；https://club.idcgov.cn → 宝塔 Nginx → 127.0.0.1:31867。只开放域名入口，不开放应用端口。
- 服务 cangshuo-club-api.service，以 clubapi 运行；独立 Temurin /www/server/java/jdk-21.0.13.1，虚拟线程。/www/wwwroot/club-api/ 下 app.jar、releases/、config/.env（root:root 600）、media/、logs/application.log。prod 禁用本地支付；未开通微信服务商分账，报价/建单返回 40203，严禁拿开发种子冒充授权。
- 宝塔 MySQL 8.0.46，库/账号 cangshuo_club，仅本机、仅该库增删改查。Flyway V001–V007，25 个触发器。媒体二进制在 media_file，media/ 预留，不能单独备份该目录代替备库。初始压缩库备份 /www/backup/club-deploy/20261212T142539Z/cangshuo_club.sql.gz。
- 站点 ID 7，静态根目录 /www/wwwroot/club.idcgov.cn。宝塔「网站 → 设置」查看域名、配置、SSL、访问/错误日志；「数据库」按库名查找、备份、维护。勿重置 root、直接写面板数据库或将业务账号放开远程访问。不要在日志中记录 Authorization、口令、Cookie 或请求体。
- 主配置 /www/server/panel/vhost/nginx/club.idcgov.cn.conf 保持面板生成结构。extension/club.idcgov.cn/club-api.conf 引用 proxy/club.idcgov.cn/*.conf；独立 club-api.conf 转发 /api/、/merchant-api/、/media/，包含 WebSocket 升级，上传请求 6 MB、文件 5 MB。媒体访问仍需店头和权限。不要在面板新建同路径代理；保留 SSL、PROXY、PHP、REWRITE、CERT-APPLY-CHECK 起止标记、include 及 .well-known。修改前完整备份，校验失败只还原本站文件，不覆盖其他站点。
- 首张证书到期 2027-03-12 UTC。Certbot webroot + certbot.timer，面板证书路径软链接到 /etc/letsencrypt/live/club.idcgov.cn；续期后 51-club-nginx 钩子校验再重载。不要同时开启宝塔自动续签或覆盖软链接；更换签发方前先备份并确认唯一续期来源。

## HTTP/2 与官方体验数据（2026-12-12）

- 本站已启用 HTTP/2、JSON gzip（256 B 起）、TLS 会话缓存 20 MB / 1 天。其他站点仍使用 10 MB 的 SSL 共享区，本站用独立 ClubSSL，不能以相同区名声明不同大小。静态映射在 extension/club.idcgov.cn/club-api.conf，保留面板的 SSL、PROXY 及证书标记。只允许 GET/HEAD 访问 /media/public/<sha256>.<jpg|png|m4a|wav>；ETag、30 天 immutable，更新需换哈希，不覆盖原 URL。私聊与举证不放公开目录。
- Nginx 变更前备份：/www/backup/club-deploy/20261212T151732Z/；服务切换前备份（含公开媒体）：/www/backup/club-deploy/20261212T154235Z/。V008、V009 已通过隔离副本试迁移，**正式库仍为 V007**；正式切换未执行。新 JAR 已在 releases/ 下校验，SHA-256 为 `5c3bb99edf5f6405de76353327925d64e87ca0aabca8076d4381554e1726bd14`。先停写、复核备份后由 DBA 迁移并验证，再设置 MEDIA_PUBLIC_DIR=/www/wwwroot/club-api/media/public，切换相同摘要制品。应用用户须能写此目录，Nginx 只读；切勿开放 config/ 和 releases/。
- 此次演示数据包 bundle.tar.gz 放在 20261212T151732Z 备份目录（SHA-256 `39eded5bca0d187dd5449d7e52bd9db87165a1d663685525338637a7dee6bf22`），含 catalog.json 和 236 个哈希文件，不含账号。更新只在校验 club_id=1 且 is_official_demo=1 后进行。按文件摘要、类型、字节数验收后先发布文件，再事务导入媒体索引、分类、商品与基础规格、Android 准入、海报、公告和展示卡；验证数量分别为 11 个分类、107 件、2 张、2 条、94 人。旧公开 BLOB 须逐个核验导出文件摘要后再清空 content。私域不变，不能用开发库覆盖。数据入库尚未上线。
- 体验接口 /api/v1/demo/orders、/api/v1/player/demo/、/merchant-api/v1/demo/refunds 独立于真实交易，DEMO_SIMULATED 不进支付或结算账本；复核使用 demo.read、demo.review、demo.approve，待配置：体验运营初审、黎明终审，仅模拟权限，不能审核本人购买或履约订单，终审人不能与初审人相同。未配微信分账的私域维持 40203。发布后验收首页、媒体 200/304、隔离拒绝和模拟下单、履约、双审；如已转存媒体，旧 JAR 不可单独回切。

## Windows PowerShell 5.1 公共初始化

从仓库根目录执行。SSH 主机指纹经控制台核对，独立 known_hosts 不覆盖全局记录。换机先线下核实并配置该记录；指纹变化立即停止。

~~~powershell
$ErrorActionPreference = 'Stop'
$repo = (Get-Location).Path
if (!$repo.StartsWith('D:\')) { throw '请从 D 盘项目根目录执行' }
$env:JAVA_HOME = 'D:\Android\Android Studio\jbr'
$env:ANDROID_HOME = 'D:\Android\sdk'
$env:MYSQL_HOME = 'D:\mysql\mysql-8.4.4-winx64'
$t = 'D:\CodexData\temp\delta-app-java'
$env:TEMP = $env:TMP = $env:TMPDIR = $t
$env:GRADLE_USER_HOME = "$t\gradle"
$env:ANDROID_USER_HOME = "$t\android"
$env:GRADLE_RO_DEP_CACHE = "$t\android-cache"
$dest = 'root@154.201.90.33'
$known = 'D:\CodexData\outputs\club-deploy\known_hosts'
$f = ssh-keygen.exe -lf $known
if ($LASTEXITCODE -ne 0 -or ($f -split ' ')[1] -cne 'SHA256:Nd9HJwk7E8C/tCA+wQzjC42wLbMO78Qnn4GCiLv771M') { throw '主机记录不匹配' }
$opt = @('-i',"$env:USERPROFILE\.ssh\club_154_ed25519",'-o','ServerAliveInterval=15',
 '-o','ServerAliveCountMax=8','-o','TCPKeepAlive=yes','-o','ConnectTimeout=15',
 '-o','StrictHostKeyChecking=yes','-o','BatchMode=yes','-o','IdentitiesOnly=yes',
 '-o',"UserKnownHostsFile=$known",'-o','HostKeyAlgorithms=ssh-ed25519','-o','UpdateHostKeys=no')
function Remote([string]$script) {
    $payload = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($script.Replace([string][char]13,'')))
    & ssh.exe @opt $dest "echo $payload | base64 -d | bash -eu"
    if ($LASTEXITCODE -ne 0) { throw "SSH 失败 $LASTEXITCODE" }
}
function Health {
    $h = @{'X-App-Version'='2.0.4';'X-Workspace-Mode'='PLAYER_MODE';'X-Client-Type'='APP_ANDROID'}
    $base = 'https://club.idcgov.cn/api/v1/'
    $b = Invoke-RestMethod ($base+'bootstrap') -Headers $h -TimeoutSec 12
    if ($b.code -ne 200 -or !$b.data.officialExperienceClubId) { throw 'bootstrap 异常' }
    $h['X-Club-Id'] = [string]$b.data.officialExperienceClubId
    $storefront = Invoke-RestMethod ($base+'club/home') -Headers $h -TimeoutSec 12
    if ($storefront.code -ne 200 -or !$storefront.data.products.Count) { throw '首页异常' }
    "首页正常，商品数 $($storefront.data.products.Count)"
}
Remote 'bt status; systemctl is-active cangshuo-club-api certbot.timer; /www/server/nginx/sbin/nginx -t'
Health
~~~

本机验收账号仅保存在 Windows 当前用户 DPAPI 密文，切勿发到群或提交。需要时在私人终端用以下命令读取，验收后停用或轮换账号。客户端登录用短 ID 和对应口令。

~~~powershell
Add-Type -AssemblyName System.Security
$enc = [IO.File]::ReadAllBytes('D:\CodexData\outputs\club-deploy\acceptance.dpapi')
$buf = [Security.Cryptography.ProtectedData]::Unprotect($enc,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
$accounts = [Text.Encoding]::UTF8.GetString($buf) | ConvertFrom-Json
$buf.Clear()
$accounts.PSObject.Properties.Name
# 仅本人在私密终端按需查看 $accounts.体验会员 或 $accounts.体验运营 等。使用后关闭终端。
~~~

## 更新和回滚

先审查后端 diff。以下标准更新限数据库版本相同的构建；新增迁移先停写并在隔离副本试迁移，完成下方备份后，由 DBA 对照 JAR 内 db/migration 审查，使用独立受控 Flyway 任务只对本库 migrate、validate，核对历史成功记录。线上启用 binlog，触发器需要受控 DDL 权限，不给运行账号提权、不改全局参数、不改历史 SQL、不 clean。若迁移不兼容旧程序，禁止直接回滚 JAR；先停写、对账，人工制定恢复方案。

~~~powershell
Set-Location "$repo\backend"
.\gradlew.bat test bootJar --console=plain
if ($LASTEXITCODE -ne 0) { throw '后端验证失败' }
$jar = "$repo\backend\build\libs\delta-club.jar"
$sha = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant()
$backup = @'
set -o pipefail
umask 077
cd /www/wwwroot/club-api
b=/www/backup/club-deploy/$(date -u +%Y%m%dT%H%M%SZ)
mkdir "$b"
cp -a media "$b/"
cp -a app.jar config/.env /etc/systemd/system/cangshuo-club-api.service "$b/"
cp -a /www/server/nginx/conf "$b/nginx-conf"
cp -a /www/server/panel/vhost/nginx "$b/nginx"
cd /www/server/panel
./pyenv/bin/python - "$b" <<'PY'
import os,sys,subprocess,pathlib
sys.path.insert(0,'class')
import public
out=pathlib.Path(sys.argv[1])/'cangshuo_club.sql'
with out.open('xb') as f:
 subprocess.run(['/www/server/mysql/bin/mysqldump','-uroot','--socket=/tmp/mysql.sock','--single-transaction','--set-gtid-purged=OFF','--no-tablespaces','--hex-blob','--triggers','cangshuo_club'],stdout=f,check=True,env=dict(os.environ,MYSQL_PWD=public.M('config').where('id=?',(1,)).getField('mysql_root')))
PY
gzip "$b/cangshuo_club.sql"
gzip -t "$b/cangshuo_club.sql.gz"
echo "$b"
'@
Remote $backup
~~~

确认备份路径及容量。仅在维护窗口单人执行，禁止并发更新。以下函数同时提供一键回滚，上一版保留在 releases/previous.jar；首次上线无前一版。

~~~powershell
function Switch-Club([string]$file) {
    if ($file -notmatch '^(previous|[0-9a-f]{64})$') { throw '版本不合法' }
    $swap = @'
set -o pipefail
umask 077
cd /www/wwwroot/club-api
exec 9>config/release.lock
flock -n 9
file=VERSION
if [ "$file" = previous ]; then
    test -s releases/previous.jar
    cp -a app.jar releases/before-rollback.jar
else
    echo "$file  releases/$file.jar" | sha256sum -c -
    cp -a app.jar releases/previous.jar
fi
install -o root -g clubapi -m 640 "releases/$file.jar" app.jar.next
mv -f app.jar.next app.jar
systemctl restart cangshuo-club-api
for i in $(seq 1 45); do
    if curl -fs --max-time 3 -H 'X-Client-Type: APP_ANDROID' -H 'X-Workspace-Mode: PLAYER_MODE' -H 'X-App-Version: 2.0.4' http://127.0.0.1:31867/api/v1/bootstrap | grep -q '"code":200'; then exit 0; fi
    sleep 1
done
exit 1
'@
    Remote ($swap.Replace('VERSION',$file))
    Health
}
function Undo-Club { Switch-Club previous }
& scp.exe @opt $jar "${dest}:/www/wwwroot/club-api/releases/$sha.jar"
if ($LASTEXITCODE -ne 0) { throw '上传失败' }
Switch-Club $sha
~~~

异常先用 `Remote 'journalctl -u cangshuo-club-api -n 40 --no-pager'` 在私密终端排查。确认库兼容后在同一 PowerShell 窗口执行 `Undo-Club`，再验登录、首页和订单。首版归档 releases/420f4bc.jar。若仅调整 Nginx，先运行 `Remote $backup`，编辑本站独立文件，再执行 `Remote '/www/server/nginx/sbin/nginx -t; /www/server/nginx/sbin/nginx -s reload; bt status'` 和 `Health`。

## 安卓发布

发布时调整 app/build.gradle.kts 的 versionCode、versionName。两包默认直连本站；仅隔离调试给 Debug 加 -PLOCAL_DEBUG=true。按顺序执行：

~~~powershell
Set-Location "$repo\android-app"
.\gradlew.bat :app:assembleDebug --no-parallel --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Debug 失败' }
.\gradlew.bat :app:assembleRelease --no-parallel --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Release 失败' }
Get-ChildItem app\build\outputs\apk -Recurse -Filter *.apk | Get-FileHash
~~~

Debug 可直接安装。Release 的 app-release-unsigned.apk 需发布方用原正式证书签名、验签，再做升级覆盖、登录、换店、媒体和购物车验证；不要用调试签名发布。
