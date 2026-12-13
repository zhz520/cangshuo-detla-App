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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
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
internal fun decodeInvite(width: Int, height: Int, pixels: IntArray): String? {
    require(width in 1..MAX_EDGE && height in 1..MAX_EDGE && pixels.size == width * height)
    val source = RGBLuminanceSource(width, height, pixels)
    val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)),
        mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")).text
    return invitationCode(result, linkOnly = !result.startsWith("/s/"))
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
    require(options.outWidth in 1..8192 && options.outHeight in 1..8192 &&
        options.outWidth.toLong() * options.outHeight <= 32_000_000)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    val edge = maxOf(options.outWidth, options.outHeight)
    while (edge > MAX_EDGE * options.inSampleSize) options.inSampleSize *= 2
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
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
                    val bitmap = image()
                    try {
                        val w = bitmap.width
                        val h = bitmap.height
                        require(w in 1..MAX_EDGE && h in 1..MAX_EDGE)
                        val pixels = IntArray(w * h)
                        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                        decodeInvite(w, h, pixels)
                    } finally {
                        bitmap.recycle()
                    }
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
    PrimaryButton(if (scanning) "正在识别二维码" else "拍摄俱乐部二维码", pill = true, onClick = {
        if (!scanning) {
            try { camera.launch(null) }
            catch (_: Exception) { store.showToast("相机不可用，请从相册选择图片") }
        }
    })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlineButton("相册识别", compact = true, modifier = Modifier.weight(1f), onClick = {
            if (!scanning) {
                try { album.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                catch (_: Exception) { store.showToast("无法打开相册，请输入邀请码") }
            }
        })
        OutlineButton("粘贴口令", compact = true, modifier = Modifier.weight(1f), onClick = {
            if (!scanning) {
                // Do not coerce URI clips to text: doing so could read an unrelated file.
                val text = runCatching {
                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                        ?.takeIf { it.length <= 256 }?.toString()
                }.getOrNull()
                preview(text?.let { invitationCode(it) })
            }
        })
    }
}
