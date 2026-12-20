package cn.zhanxingge.club.feature.invitegate

import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicturePreview
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.network.invitationCode
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_EDGE = 1600
private const val MAX_BYTES = 8 * 1024 * 1024

/** Merchant customer QR uses /s/; a bare QR could be an employee or promoter code. */
internal fun decodeQrText(width: Int, height: Int, pixels: IntArray): String {
    require(width in 1..MAX_EDGE && height in 1..MAX_EDGE && pixels.size == width * height)
    val source = RGBLuminanceSource(width, height, pixels)
    return QRCodeReader().decode(
        BinaryBitmap(HybridBinarizer(source)),
        mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")
    ).text
}

internal fun decodeInvite(width: Int, height: Int, pixels: IntArray): String? =
    decodeQrText(width, height, pixels).let { invitationCode(it, linkOnly = !it.startsWith("/s/")) }

private fun readPixels(bitmap: Bitmap, decode: (Int, Int, IntArray) -> String?): String? = try {
    val w = bitmap.width
    val h = bitmap.height
    require(w in 1..MAX_EDGE && h in 1..MAX_EDGE)
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    decode(w, h, pixels)
} finally {
    bitmap.recycle()
}

private fun pickedImage(resolver: ContentResolver, uri: Uri): Bitmap {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT && resolver.getType(uri)?.startsWith("image/") == true)
    val bytes = requireNotNull(resolver.openInputStream(uri)).use { stream ->
        val buffer = ByteArray(16 * 1024)
        val out = ByteArrayOutputStream()
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            require(n > 0 && out.size() + n <= MAX_BYTES)
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(
        options.outWidth in 1..8192 && options.outHeight in 1..8192 &&
            options.outWidth.toLong() * options.outHeight <= 32_000_000
    )
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    val edge = maxOf(options.outWidth, options.outHeight)
    while (edge > MAX_EDGE * options.inSampleSize) options.inSampleSize *= 2
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}

internal fun pasteInviteFromClipboard(context: Context, store: AppLiveStore) {
    // Do not coerce URI clips to text: doing so could read an unrelated file.
    val text = runCatching {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
            ?.takeIf { it.length <= 256 }?.toString()
    }.getOrNull()
    val parsed = text?.let { invitationCode(it) } ?: text?.trim()?.takeIf { it.isNotEmpty() }
    if (parsed == null) {
        store.showToast("剪贴板暂无可用口令", ToastTone.WARN)
    } else {
        store.inviteInput = parsed
        store.resolve()
    }
}

@Composable
internal fun InvitationReader(store: AppLiveStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    fun preview(value: String?) {
        store.inviteInput = value.orEmpty()
        if (value == null) store.showToast("未识别到有效的俱乐部邀请码", ToastTone.WARN)
        else store.resolve()
    }
    fun read(image: () -> Bitmap) {
        if (scanning) return
        scanning = true
        store.inviteInput = ""
        scope.launch {
            try {
                val code = withContext(Dispatchers.IO) {
                    readPixels(image(), ::decodeInvite)
                }
                if (store.inviteInput.isEmpty()) preview(code)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                store.showToast("无法识别。请选取清晰、完整且不超过 8 MB 的二维码图片", ToastTone.WARN)
            } finally {
                scanning = false
            }
        }
    }
    val camera = rememberLauncherForActivityResult(TakePicturePreview()) { image ->
        if (image != null) read { image }
    }
    val album = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) read { pickedImage(context.contentResolver, uri) }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f), thickness = 0.6.dp, color = AppColors.DividerSubtle)
            Text("其他加入方式", fontSize = 12.sp, color = AppColors.InkMuted)
            HorizontalDivider(modifier = Modifier.weight(1f), thickness = 0.6.dp, color = AppColors.DividerSubtle)
        }
        Spacer(Modifier.height(22.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InviteMethodCircleAction(
                icon = Icons.Rounded.QrCodeScanner,
                label = if (scanning) "识别中" else "扫描二维码"
            ) {
                if (!scanning) {
                    try { camera.launch(null) }
                    catch (_: Exception) { store.showToast("相机不可用，请从相册选择图片") }
                }
            }
            InviteMethodCircleAction(
                icon = Icons.Outlined.Image,
                label = "相册识别"
            ) {
                if (!scanning) {
                    try { album.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                    catch (_: Exception) { store.showToast("无法打开相册，请输入邀请码") }
                }
            }
        }
    }
}

@Composable
private fun InviteMethodCircleAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(AppColors.BgSurface)
                .border(0.8.dp, AppColors.BorderHairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = AppColors.InkPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(label, fontSize = 12.5.sp, color = AppColors.InkSecondary)
    }
}

/** Does not interpret, navigate or transmit decoded text. Only explicit camera/import actions can launch it. */
@Composable
fun <Ticket : Any> rememberLocalQrPicker(
    canRead: (Ticket) -> Boolean, result: (Ticket, String?) -> Unit
): (camera: Boolean, ticket: Ticket) -> Boolean {
    val context = LocalContext.current
    val active by rememberUpdatedState(canRead)
    val complete by rememberUpdatedState(result)
    val scope = rememberCoroutineScope()
    var launched by remember { mutableStateOf<Ticket?>(null) }
    var reading by remember { mutableStateOf(false) }
    fun finish(ticket: Ticket, text: String?) {
        if (launched === ticket) {
            launched = null
            reading = false
            complete(ticket, text)
        }
    }
    fun read(ticket: Ticket, image: () -> Bitmap) {
        if (reading) return
        if (launched !== ticket || !active(ticket)) { finish(ticket, null); return }
        reading = true
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { readPixels(image(), ::decodeQrText) }
                finish(ticket, text.takeIf { active(ticket) })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { finish(ticket, null) }
        }
    }
    val camera = rememberLauncherForActivityResult(TakePicturePreview()) { image ->
        val ticket = launched
        if (ticket == null || image == null || reading || !active(ticket)) {
            image?.recycle()
            if (ticket != null && !reading) finish(ticket, null)
        } else read(ticket) { image }
    }
    val album = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        val ticket = launched
        if (ticket != null) {
            if (uri == null) finish(ticket, null) else read(ticket) { pickedImage(context.contentResolver, uri) }
        }
    }
    return { takePicture, ticket ->
        if (launched != null || !active(ticket)) false
        else {
            launched = ticket
            try {
                if (takePicture) camera.launch(null)
                else album.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                true
            } catch (_: Exception) {
                finish(ticket, null)
                false
            }
        }
    }
}
