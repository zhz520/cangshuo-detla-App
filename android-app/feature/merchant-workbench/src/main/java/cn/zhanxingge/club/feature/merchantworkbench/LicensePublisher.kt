package cn.zhanxingge.club.feature.merchantworkbench

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.*

private data class Cover(val from: Offset, val to: Offset) {
    val left get() = minOf(from.x,to.x)
    val top get() = minOf(from.y,to.y)
    val right get() = maxOf(from.x,to.x)
    val bottom get() = maxOf(from.y,to.y)
}

// 清除照片元数据，已涂黑区域先在本地绘制并压平，只上传最终副本。
private fun redacted(source: Bitmap, covers: List<Cover>): ByteArray {
    val clean = Bitmap.createBitmap(source.width,source.height,Bitmap.Config.ARGB_8888)
    val canvas = Canvas(clean)
    canvas.drawColor(android.graphics.Color.WHITE)
    canvas.drawBitmap(source,0f,0f,null)
    val paint = Paint().apply { color = android.graphics.Color.BLACK }
    covers.forEach {
        canvas.drawRect(it.left*source.width,it.top*source.height,it.right*source.width,it.bottom*source.height,paint)
    }
    return ByteArrayOutputStream().use { out ->
        require(clean.compress(Bitmap.CompressFormat.JPEG,90,out) && out.size() in 1..2_097_152)
        out.toByteArray()
    }
}

@Composable
internal fun LicensePublisher(store: AppLiveStore) {
    val state = merchantData(store,"license")
    val data = state.data
    val context = LocalContext.current
    val revision = data.num("revision")
    if (state.error.isNotBlank()) {
        SurfaceCard { SettingRowItem(state.error, trailingText = "重试", onClick = { state.run { state.reload() } }) }
        return
    }
    if (!state.loaded || !data.flag("canManage")) return
    key(state,revision) {
        var selected by remember { mutableStateOf<Bitmap?>(null) }
        val masks = remember { mutableStateListOf<Cover>() }
        var drawing by remember { mutableStateOf(false) }
        var draft by remember { mutableStateOf<Cover?>(null) }
        var request by remember { mutableStateOf(UUID.randomUUID().toString()) }
        val owner = LocalLifecycleOwner.current
        val scope = rememberCoroutineScope()
        var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        var pendingUri by remember { mutableStateOf<android.net.Uri?>(null) }
        var approving by remember { mutableStateOf(false) }
        var upload by remember { mutableStateOf<Job?>(null) }
        fun clearPreview() {
            selected=null; masks.clear(); draft=null; drawing=false; approving=false; pendingUri=null
        }
        DisposableEffect(owner,state,revision) {
            fun leave() {
                foreground=false
                clearPreview()
                upload?.cancel()
            }
            val listener=LifecycleEventObserver { _,event ->
                if (event==Lifecycle.Event.ON_STOP) leave()
                if (event==Lifecycle.Event.ON_START) foreground=true
            }
            owner.lifecycle.addObserver(listener)
            onDispose { owner.lifecycle.removeObserver(listener); leave() }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            pendingUri=uri
        }
        LaunchedEffect(pendingUri,foreground) {
            val uri=pendingUri ?: return@LaunchedEffect
            if (!foreground) return@LaunchedEffect
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val mime = context.contentResolver.getType(uri)
                    require(mime == "image/png" || mime == "image/jpeg")
                    val raw = requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            require(output.size()+n <= 5*1024*1024)
                            output.write(buffer,0,n)
                        }
                        output.toByteArray()
                    }
                    val meta = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(raw,0,raw.size,meta)
                    require(meta.outMimeType == mime && meta.outWidth in 240..2400 && meta.outHeight in 240..2400 &&
                        meta.outWidth.toLong()*meta.outHeight <= 3_500_000)
                    requireNotNull(BitmapFactory.decodeByteArray(raw,0,raw.size))
                }
                if (foreground && pendingUri==uri) {
                    selected=bitmap
                    request=UUID.randomUUID().toString()
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { store.showToast("请检查图片类型和尺寸") }
              finally { if (pendingUri==uri) pendingUri=null }
        }
        val busy=state.busy || upload!=null || pendingUri!=null
        if (foreground) SurfaceCard {
            Heading("经营者亮照 · " + when {
                !data.flag("verificationReady") -> "查验暂不可用"
                data.flag("published") -> "已公示"
                else -> "未公示"
            })
            Caption("另选公示副本，遮挡身份证号、私人地址等隐私。留档原件不会用于公示。")
            selected?.let { image ->
                val overlay = if (drawing) Modifier.pointerInput(image) {
                    fun normalized(point: Offset) = Offset((point.x/size.width).coerceIn(0f,1f),(point.y/size.height).coerceIn(0f,1f))
                    detectDragGestures(
                        onDragStart = { val start = normalized(it); draft = Cover(start,start) },
                        onDrag = { change,_ -> change.consume(); draft = draft?.copy(to=normalized(change.position)) },
                        onDragEnd = {
                            draft?.let { if (it.right>it.left && it.bottom>it.top) masks.add(it) }
                            draft = null
                            request = UUID.randomUUID().toString()
                        },
                        onDragCancel = { draft = null }
                    )
                } else Modifier
                Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat()/image.height).then(overlay)) {
                    Image(image.asImageBitmap(), "公示副本预览", Modifier.fillMaxSize())
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        (masks + listOfNotNull(draft)).forEach {
                            drawRect(Color.Black, Offset(it.left*size.width,it.top*size.height),
                                androidx.compose.ui.geometry.Size((it.right-it.left)*size.width,(it.bottom-it.top)*size.height))
                        }
                    }
                }
                if (drawing) Caption("拖动框选隐私区域，再点完成遮挡")
                if (!busy && approving) {
                    Caption("我确认公示副本与本店经营主体一致，且所有隐私信息已遮挡。发布后本店顾客可在通过图形验证后查验。")
                    OutlineButton("返回编辑", { approving=false }, compact=true)
                    PrimaryButton("同意公示", {
                        if (!foreground || selected!==image || !approving || upload!=null) return@PrimaryButton
                        val snapshot=masks.toList()
                        val requestKey=request
                        approving=false
                        upload=scope.launch {
                            try {
                                val copy=withContext(Dispatchers.Default) { redacted(image,snapshot) }
                                if (!foreground || selected!==image) return@launch
                                state.client.publishLicense(revision,copy,requestKey)
                                clearPreview()
                                state.reload()
                                store.showToast("公示副本已更新")
                            } catch (e: CancellationException) { throw e }
                              catch (e: Exception) { store.showToast((e as? Rejected)?.message ?: "发布失败，请检查图片或重试") }
                              finally { upload=null }
                        }
                    })
                } else if (!busy) {
                    val undo = if (masks.isEmpty()) emptyList() else listOf("撤销")
                    Options(listOf(if (drawing) "完成遮挡" else "遮挡隐私") + undo + "取消选图") {
                        when(it) {
                            "撤销" -> { masks.removeAt(masks.lastIndex); request = UUID.randomUUID().toString() }
                            "取消选图" -> clearPreview()
                            else -> drawing = !drawing
                        }
                    }
                    if (!drawing) PrimaryButton("确认已脱敏并公示", { if (foreground && selected===image) approving=true })
                }
            }
            if (busy) Caption("处理中…")
            else if (selected == null) {
                if (data.flag("canPublish")) {
                    Caption("JPG / PNG，单边 240–2400 像素，最多 350 万像素，5 MB 以内")
                    OutlineButton("选择公示图片", { picker.launch("image/*") }, compact=true)
                } else Caption("查验服务恢复后才可发布新副本。")
                if (data.flag("hasImage")) SettingRowItem("撤下公示副本",onClick = {
                    store.showConfirm("撤下公示副本？","原图留档与经营主体信息不受影响。",confirmText="撤下",danger=true,
                        onConfirm={ state.send("license/$revision/revoke", success="已撤下") })
                })
            }
        }
    }
}
