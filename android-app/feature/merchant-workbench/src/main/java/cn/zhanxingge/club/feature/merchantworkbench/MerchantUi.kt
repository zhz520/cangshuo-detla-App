package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.util.UUID

internal class MerchantData(
    val store: AppLiveStore,
    val client: ClubApi,
    val path: String,
    private val scope: CoroutineScope
) {
    var data by mutableStateOf<JsonElement>(body())
    var loaded by mutableStateOf(false)
    var fetching by mutableStateOf(false)
    var error by mutableStateOf("")
    var busy by mutableStateOf(false)
    private var retry: Pair<String,String>? = null
    private var retired = false

    // M0 owns a separate client for each page read; its sensitive state must not wait for Compose disposal.
    fun retire() {
        if (retired) return
        retired = true
        retry = null
        data = body()
        loaded = false
        fetching = false
        busy = false
        error = ""
        scope.cancel()
        client.close()
    }

    private fun message(e: Exception) = when {
        e is Rejected && e.code == 40904 -> "不能推广自己或同一主体的俱乐部"
        e is Rejected -> e.message ?: "请求被拒绝"
        e is IllegalArgumentException -> "请检查输入格式"
        else -> "连接失败，请重试"
    }

    suspend fun reload() {
        if (retired || fetching) return
        fetching = true
        try {
            val result = if (path.isNotBlank()) client.get(client.root + path) else body()
            currentCoroutineContext().ensureActive()
            if (retired) return
            if (path.isNotBlank()) data = result
            loaded = true
            error = ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (retired) return
            if (path == MerchantRbac.PATH) { data = body(); loaded = false }
            error = message(e)
        }
        finally { fetching = false }
    }

    fun run(work: suspend () -> Unit) {
        if (retired || busy) return
        busy = true
        scope.launch {
            try { if (!retired) work() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (retired) return@launch
                if (path == MerchantRbac.PATH && e is Rejected && e.code in setOf(40100,40301,40302,40907)) {
                    data = body()
                    loaded = false
                    error = message(e)
                } else store.showToast(message(e))
            }
            finally { busy = false }
        }
    }

    // Keep the same key after transport failure. A confirmed write gets a new key next time.
    fun send(url: String, payload: JsonObject = body(), method: String = "POST",
             success: String = "已保存", done: (JsonElement) -> Unit = {}) =
        sendChecked(url, payload, method, success, { true }, done)

    fun sendChecked(url: String, payload: JsonObject, method: String = "POST", success: String,
                    approved: () -> Boolean, done: (JsonElement) -> Unit) {
        run {
            if (!approved()) return@run
            val digest = method + ":" + url + ":" + payload
            val key = retry?.takeIf { it.first == digest }?.second ?: UUID.randomUUID().toString()
            retry = digest to key
            val result = client.write(client.root + url, payload, method, key)
            currentCoroutineContext().ensureActive()
            if (retired) return@run
            retry = null
            if (success.isNotBlank()) store.showToast(success)
            done(result)
            reload()
        }
    }
}

@Composable
internal fun merchantData(store: AppLiveStore, path: String, player: Boolean = false): MerchantData {
    val scope = rememberCoroutineScope()
    val client = remember(store.api, player) {
        store.api.at(store.api.club, if (player) Mode.PLAYER_MODE else Mode.MERCHANT_MODE)
    }
    DisposableEffect(client) { onDispose { client.close() } }
    val state = remember(client, path) { MerchantData(store,client,path,scope) }
    LaunchedEffect(state) { state.reload() }
    return state
}

@Composable
internal fun MerchantPage(state: MerchantData, title: String, back: (() -> Unit)? = null,
        trailing: @Composable RowScope.() -> Unit = {},
        tabs: @Composable () -> Unit = {}, list: LazyListScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(title, onBack=back, largeTitle=back==null, trailing=trailing)
        tabs()
        OnDemandRefreshBox(isRefreshing=state.fetching && state.loaded,
            onRefresh={ scope.launch { state.reload(); if (state.store.demo) state.store.reviews() } },
            modifier=Modifier.weight(1f)) {
            key(state) {
                LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=PaddingValues(14.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (state.error.isNotEmpty()) item {
                        SurfaceCard { SettingRowItem(state.error, trailingText="重试", onClick={ scope.launch { state.reload() } }) }
                    }
                    if (state.loaded) list() else if (state.error.isBlank()) item { InlineRegionSkeleton() }
                }
            }
        }
    }
}

@Composable
internal fun Caption(text:String) {
    Text(text, color=AppColors.InkMuted, fontSize=12.sp, modifier=Modifier.padding(vertical=5.dp))
}

@Composable
internal fun Heading(text:String) {
    Text(text, color=AppColors.InkPrimary, fontSize=15.sp, fontWeight=FontWeight.SemiBold,
        modifier=Modifier.padding(vertical=5.dp))
}

@Composable
internal fun FormField(label:String, initial:String="", reset:Any?=initial):String {
    var value by remember(reset) { mutableStateOf(initial) }
    Caption(label)
    SoftTextField(value, { value=it }, label, modifier=Modifier.fillMaxWidth())
    return value.trim()
}

@Composable
internal fun Toggle(label:String, checked:Boolean, update:(Boolean)->Unit) {
    SettingRowItem(label, showChevron=false, trailingContent={ PrecisionSwitch(checked,update) })
}

@Composable
internal fun Options(labels:List<String>, selected:String="", onSelect:(String)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=6.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        labels.forEach { label ->
            if (selected==label) PrimaryButton(label,{onSelect(label)},compact=true)
            else OutlineButton(label,{onSelect(label)},compact=true)
        }
    }
}

internal fun String.cents():Long? = runCatching { toBigDecimal().movePointRight(2).longValueExact() }.getOrNull()
internal fun Collection<Long>.ids() = JsonArray(map { JsonPrimitive(it) })
internal fun String.values() = trim('[',']').split(',').map { it.trim().trim('"') }.filter { it.isNotEmpty() }

@Composable
internal fun MerchantImageField(state:MerchantData, label:String, initial:Long=0, privateFile:Boolean=false, withdrawalId:Long?=null):Long? {
    val context=LocalContext.current
    var id by remember(initial) { mutableStateOf(initial.takeIf { it>0 }) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri!=null) state.run {
            val (bytes,mime)=withContext(Dispatchers.IO) {
                val type=context.contentResolver.getType(uri)
                require(type=="image/png" || type=="image/jpeg")
                val bytes=context.contentResolver.openInputStream(uri)!!.use { src ->
                    val out=java.io.ByteArrayOutputStream()
                    val buf=ByteArray(8192)
                    while(true) {
                        val n=src.read(buf)
                        if(n<0)break
                        require(out.size()+n<=(if(withdrawalId==null)8 else 5)*1024*1024)
                        out.write(buf,0,n)
                    }
                    out.toByteArray()
                }
                bytes to requireNotNull(type)
            }
            val asset=if(withdrawalId!=null)state.client.uploadWithdrawalEvidence(withdrawalId,bytes,mime)
                else state.client.upload(bytes,mime,scope=if(privateFile)"EVIDENCE" else null)
            id=asset.num("mediaId")
            if(withdrawalId!=null) {
                state.store.showToast("凭证已提交，等待其他财务人员核验")
                state.reload()
            }
        }
    }
    SettingRowItem(label, subtitle=if(privateFile)"私密凭据，仅用于审核" else "公开展示，请先遮挡隐私信息",
        trailingText=if(id==null)"选图" else "已上传",onClick={
            if(withdrawalId==null) picker.launch("image/*")
            else if(id==null) state.store.showConfirm("上传已付款凭证？",
                "请核对提现单号和金额。选图后将立即提交，不能撤销或再次打款，需由另一人核验。",onConfirm={picker.launch("image/*")})
        })
    if(id!=null && !privateFile) OutlineButton("移除图片",{id=null},compact=true)
    return id
}

@Composable
internal fun MerchantEvidence(state:MerchantData, url:String):Boolean {
    var bitmap by remember(state,url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    if(bitmap==null) OutlineButton("查看凭据",{
        state.run {
            val raw=state.client.media(url)
            bitmap=withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(raw,0,raw.size) }
        }
    },compact=true)
    else Image(bitmap!!.asImageBitmap(),"凭据",Modifier.fillMaxWidth().heightIn(max=300.dp).clickable { bitmap=null })
    return bitmap!=null
}

@Composable
internal fun ShareCode(value:String) {
    val context=LocalContext.current
    var show by remember(value){mutableStateOf(false)}
    Options(listOf("复制","二维码")) {
        if(it=="复制") {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("邀请码",value))
        } else show=!show
    }
    if(show) {
        val matrix=remember(value) {
            com.google.zxing.qrcode.QRCodeWriter().encode(value, com.google.zxing.BarcodeFormat.QR_CODE, 1,1,
                mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
        }
        Canvas(Modifier.size(182.dp).background(Color.White)) {
            val side=kotlin.math.floor(size.minDimension/matrix.width)
            val origin=(size.minDimension-side*matrix.width)/2
            for(y in 0 until matrix.height) for(x in 0 until matrix.width) if(matrix[x,y]) {
                drawRect(Color.Black,androidx.compose.ui.geometry.Offset(origin+x*side,origin+y*side),
                    androidx.compose.ui.geometry.Size(side,side))
            }
        }
    }
}
