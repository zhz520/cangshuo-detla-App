package cn.zhanxingge.club.feature.invitegate

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.R as DesignR
import cn.zhanxingge.club.core.designsystem.StarBrandMark
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.UserProfile
import cn.zhanxingge.club.core.network.API
import cn.zhanxingge.club.core.network.Rejected
import cn.zhanxingge.club.core.network.body
import cn.zhanxingge.club.core.network.num
import cn.zhanxingge.club.core.network.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private val SetupInk = Color(0xFF171821)
private val SetupStar = Color(0xFFFFD548)
private val SetupMuted = Color(0xFF696B76)
private val SetupLine = Color(0xFFE9E9ED)
private val StarStyles = listOf("暖黄" to Color(0xFFFFF1BC), "晴蓝" to Color(0xFFDDF2FF), "浅紫" to Color(0xFFEDE5FF))
private const val PROFILE_PATH = API + "profile"
private const val AVATAR_SIZE = 512

private class Portrait(val image: Bitmap, val style: Color?) {
    // 资料提交失败可复用已上传的头像；更换选择或退出后即丢弃。
    var uploaded: AvatarUpload? = null
}

private data class AvatarUpload(val id: Long, val url: String)

/** 仅在玩家当前俱乐部的资料加载完成后挂载。跳过或确认完成时调用 onFinish。 */
@Composable
fun ProfileSetupScreen(store: AppLiveStore, onFinish: () -> Unit) {
    val account = store.api.currentBossId(store.userProfile.shortId) ?: return
    key(store, account) {
        val initial = remember { store.userProfile }
        ProfileSteps(store, initial, onFinish)
    }
}

@Composable
private fun ProfileSteps(store: AppLiveStore, initial: UserProfile, onFinish: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val finish by rememberUpdatedState(onFinish)
    var step by remember { mutableIntStateOf(0) }
    var portrait by remember { mutableStateOf<Portrait?>(null) }
    val originalName = initial.nick.takeUnless { it == initial.shortId }
    var name by remember { mutableStateOf(originalName.orEmpty()) }
    var gender by remember { mutableStateOf(initial.gender) }
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val transition = updateTransition(step, label = "profileSetup")
    fun ready() = !reading && !saving && transition.currentState == step
    val enabled = ready()

    fun selectPhoto(uri: Uri?, style: Color?) {
        reading = true
        error = null
        scope.launch {
            try {
                portrait = withContext(Dispatchers.IO) { createPortrait(context, uri, style) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "图片无法读取，请换一张"
            } finally {
                reading = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null && step == 0 && !saving) selectPhoto(uri, null)
    }

    fun back() {
        if (!ready() || step == 0) return
        focus.clearFocus()
        error = null
        step--
    }
    fun next() {
        if (!ready()) return
        val nick = name.trim().takeIf { it.isNotEmpty() && it != initial.nick.trim() }
        if (step > 0 && nick != null) {
            if (nick.length !in 2..15 || !nick.first().isLetter() || nick.any { !it.isLetterOrDigit() && it != '_' }) {
                step = 1
                error = "昵称需 2–15 个字，以汉字或字母开头，可含数字或下划线"
                return
            }
        }
        focus.clearFocus()
        error = null
        if (step < 2) {
            step++
            return
        }
        val sex = gender.takeIf { it != initial.gender }
        val avatar = portrait
        if (nick == null && sex == null && avatar == null) {
            finish()
            return
        }
        saving = true
        scope.launch {
            try {
                store.saveSetup(initial.shortId, nick, sex, avatar)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saving = false
                error = when ((e as? Rejected)?.code) {
                    40000, 41300 -> "请检查昵称和头像后重试"
                    40100 -> "登录已过期，请重新登录"
                    40301, 40302 -> "当前俱乐部暂时无法修改资料"
                    42900 -> "操作频繁，请稍后重试"
                    else -> "未能确认保存结果，请重试"
                }
                return@launch
            }
            finish()
        }
    }

    BackHandler(enabled = step > 0 || saving) { back() }
    Column(
        Modifier.fillMaxSize().background(Color.White).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val width = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp)
        Row(width.height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { i ->
                Spacer(Modifier.padding(end = 5.dp).size(24.dp, 4.dp)
                    .background(if (i <= step) SetupStar else SetupLine, CircleShape))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.height(48.dp).clickable(enabled = !saving, role = Role.Button) {
                focus.clearFocus()
                finish()
            }, contentAlignment = Alignment.Center) {
                Text("跳过设置", color = SetupMuted, fontSize = 15.sp)
            }
        }
        transition.AnimatedContent(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                slideInHorizontally(tween(380)) { it * direction } togetherWith
                    slideOutHorizontally(tween(380)) { -it * direction }
            }
        ) { page ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(width.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                    if (page > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PortraitPreview(initial, portrait, 68.dp)
                            if (page == 2 && name.isNotBlank()) {
                                Text(name.trim(), Modifier.padding(start = 16.dp), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold, color = SetupInk)
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                    Text(when (page) {
                        0 -> "选个头像"
                        1 -> "怎么称呼你？"
                        else -> "你的性别"
                    }, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = SetupInk)
                    Spacer(Modifier.height(28.dp))
                    when (page) {
                        0 -> AvatarStep(initial, portrait, enabled, onStyle = { style ->
                            if (style == null) {
                                portrait = null
                                error = null
                            } else selectPhoto(null, style)
                        }, onAlbum = {
                            try {
                                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                            } catch (_: Exception) {
                                error = "暂时无法打开相册，请重试"
                            }
                        })
                        1 -> NicknameStep(name, originalName, enabled, {
                            name = it
                            error = null
                        }, ::next)
                        else -> GenderStep(gender, enabled) {
                            gender = if (it == gender) initial.gender else it
                            error = null
                        }
                    }
                }
            }
        }
        error?.let {
            Text(it, width.semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 14.sp, color = Color(0xFFBA3434))
        }
        Row(width.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) {
                Box(Modifier.size(52.dp).clip(CircleShape)
                    .clickable(enabled, role = Role.Button, onClick = ::back), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一步", Modifier.size(32.dp), tint = SetupInk)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(152.dp).heightIn(min = 52.dp).clip(CircleShape).background(SetupInk)
                .clickable(enabled, role = Role.Button, onClick = ::next), contentAlignment = Alignment.Center) {
                if (saving || reading) CircularProgressIndicator(Modifier.size(21.dp), color = SetupStar, strokeWidth = 2.dp)
                else Text(if (step == 2) "完成" else "下一步", fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, color = SetupStar)
            }
        }
    }
}

@Composable
private fun PortraitPreview(initial: UserProfile, portrait: Portrait?, size: Dp) {
    val circle = Modifier.size(size).clip(CircleShape)
    when {
        portrait != null -> Image(portrait.image.asImageBitmap(), "头像预览", circle)
        initial.avatarUrl.isNotBlank() -> UserAvatar(initial.avatar, size, imageUrl = initial.avatarUrl)
        else -> StarBrandMark(Modifier.size(size))
    }
}

@Composable
private fun AvatarStep(
    initial: UserProfile, portrait: Portrait?, enabled: Boolean,
    onStyle: (Color?) -> Unit, onAlbum: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PortraitPreview(initial, portrait, 104.dp)
        Spacer(Modifier.width(24.dp))
        Column {
            Row(Modifier.height(48.dp).clickable(enabled, role = Role.Button, onClick = onAlbum),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(21.dp), tint = SetupInk)
                Spacer(Modifier.width(8.dp))
                Text("从相册选择", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SetupInk)
            }
            if (portrait != null) {
                Box(Modifier.height(48.dp).clickable(enabled, role = Role.Button) { onStyle(null) },
                    contentAlignment = Alignment.Center) {
                    Text("还原", fontSize = 14.sp, color = SetupMuted)
                }
            }
        }
    }
    Spacer(Modifier.height(36.dp))
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StarStyles.forEach { (title, color) ->
            val selected = portrait?.style == color
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val outline = if (selected) Modifier.border(3.dp, SetupStar, CircleShape) else Modifier
                Box(Modifier.widthIn(max = 86.dp).aspectRatio(1f).clip(CircleShape)
                    .selectable(selected, enabled, role = Role.RadioButton) { onStyle(color) }
                    .then(outline).padding(5.dp).background(color, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Image(painterResource(DesignR.drawable.star_mark), title + "星星", Modifier.fillMaxSize(0.82f))
                }
            }
        }
    }
}

@Composable
private fun NicknameStep(name: String, original: String?, enabled: Boolean, onName: (String) -> Unit, next: () -> Unit) {
    BasicTextField(
        value = name, onValueChange = onName, singleLine = true, enabled = enabled,
        textStyle = TextStyle(color = SetupInk, fontSize = 19.sp, fontWeight = FontWeight.Medium),
        cursorBrush = SolidColor(SetupInk),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { next() }),
        modifier = Modifier.fillMaxWidth().background(Color(0xFFF7F7F9), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 18.dp)
    ) { field ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (name.isEmpty()) Text(original ?: "输入昵称", color = SetupMuted, fontSize = 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            Text("${name.trim().length}/15", Modifier.padding(start = 12.dp), color = SetupMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GenderStep(value: String, enabled: Boolean, choose: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("女" to "女生", "男" to "男生", "保密" to "保密").forEach { (gender, title) ->
            val selected = value == gender
            val shape = RoundedCornerShape(18.dp)
            Row(Modifier.weight(1f).heightIn(min = 68.dp).clip(shape)
                .background(if (selected) SetupStar else Color.White)
                .border(1.dp, if (selected) SetupStar else SetupLine, shape)
                .selectable(selected, enabled, role = Role.RadioButton) { choose(gender) },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (selected) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = SetupInk)
                    Spacer(Modifier.width(4.dp))
                }
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SetupInk)
            }
        }
    }
}

// 后台解码。只上传预览中间的方形区域，不带原图和 EXIF 信息。
private fun createPortrait(context: Context, uri: Uri?, style: Color?): Portrait {
    val options = BitmapFactory.Options().apply { inScaled = false }
    val result = Bitmap.createBitmap(AVATAR_SIZE, AVATAR_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    if (uri == null) {
        canvas.drawColor(requireNotNull(style).toArgb())
        val star = requireNotNull(BitmapFactory.decodeResource(context.resources, DesignR.drawable.star_mark, options))
        val inset = (AVATAR_SIZE * 0.09f).toInt()
        canvas.drawBitmap(star, null, Rect(inset, inset, AVATAR_SIZE - inset, AVATAR_SIZE - inset), paint)
    } else {
        val resolver = context.contentResolver
        require(uri.scheme == ContentResolver.SCHEME_CONTENT && resolver.getType(uri)?.startsWith("image/") == true)
        fun decode() = requireNotNull(resolver.openInputStream(uri)).use {
            BitmapFactory.decodeStream(it, null, options)
        }
        options.inJustDecodeBounds = true
        decode()
        val edge = maxOf(options.outWidth, options.outHeight)
        require(edge in 1..16384 && minOf(options.outWidth, options.outHeight) > 0)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (edge > 2 * AVATAR_SIZE * options.inSampleSize) options.inSampleSize *= 2
        val photo = requireNotNull(decode())
        val orientation = requireNotNull(resolver.openInputStream(uri)).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val half = AVATAR_SIZE / 2f
        canvas.drawColor(android.graphics.Color.WHITE)
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> canvas.scale(-1f, 1f, half, half)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> canvas.scale(1f, -1f, half, half)
            ExifInterface.ORIENTATION_ROTATE_180 -> canvas.rotate(180f, half, half)
            ExifInterface.ORIENTATION_ROTATE_90 -> canvas.rotate(90f, half, half)
            ExifInterface.ORIENTATION_ROTATE_270 -> canvas.rotate(-90f, half, half)
            ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE -> {
                canvas.rotate(if (orientation == ExifInterface.ORIENTATION_TRANSPOSE) -90f else 90f, half, half)
                canvas.scale(-1f, 1f, half, half)
            }
        }
        val side = minOf(photo.width, photo.height)
        val x = (photo.width - side) / 2
        val y = (photo.height - side) / 2
        canvas.drawBitmap(photo, Rect(x, y, x + side, y + side), Rect(0, 0, AVATAR_SIZE, AVATAR_SIZE), paint)
    }
    return Portrait(result, style)
}

private suspend fun AppLiveStore.uploadPortrait(portrait: Portrait): AvatarUpload {
    portrait.uploaded?.let { return it }
    val bytes = withContext(Dispatchers.Default) {
        ByteArrayOutputStream().use {
            check(portrait.image.compress(Bitmap.CompressFormat.PNG, 100, it))
            it.toByteArray()
        }
    }
    val result = api.upload(bytes, "image/png", avatar = true)
    val image = AvatarUpload(result.num("mediaId"), api.storeImage(result.str("url")))
    check(image.id > 0 && image.url.isNotBlank())
    portrait.uploaded = image
    return image
}

private suspend fun AppLiveStore.saveSetup(owner: String, nick: String?, gender: String?, portrait: Portrait?) {
    fun checkOwner() {
        if (api.currentBossId(userProfile.shortId) != owner) throw Rejected(40100)
    }
    checkOwner()
    val image = portrait?.let { uploadPortrait(it) }
    // PUT 即使只改头像也要求带昵称；沿用提交前读到的最新值，而不是引导开始时的快照。
    val latest = api.get(PROFILE_PATH)
    checkOwner()
    check(latest.str("bossShortId") == owner)
    val name = nick ?: latest.str("nickname")
    check(name.isNotBlank())
    val newGender = gender?.takeUnless { it == latest.str("gender") }
    val newImage = image?.takeUnless { it.url == latest.str("avatarUrl") }
    val confirmed = if (name != latest.str("nickname") || newGender != null || newImage != null) {
        val saved = api.write(PROFILE_PATH, body(
            "nickname" to name,
            "gender" to newGender,
            "avatarMediaId" to newImage?.id
        ), "PUT")
        check(saved.str("nickname") == name)
        if (newGender != null) check(saved.str("gender") == newGender)
        if (newImage != null) check(saved.num("avatarMediaId") == newImage.id)
        // PUT 回显请求体；回读本店资料，确认落库后再退出引导。
        api.get(PROFILE_PATH)
    } else latest
    currentCoroutineContext().ensureActive()
    checkOwner()
    val confirmedName = confirmed.str("nickname")
    check(confirmed.str("bossShortId") == owner && confirmedName.isNotBlank())
    if (nick != null) check(confirmedName == nick)
    if (gender != null) check(confirmed.str("gender") == gender)
    if (image != null) check(confirmed.str("avatarUrl") == image.url)
    userProfile = userProfile.copy(
        nick = confirmedName,
        gender = confirmed.str("gender"),
        avatarUrl = confirmed.str("avatarUrl")
    )
    val index = joinedClubs.indexOfFirst { it.id == api.club }
    if (index >= 0) joinedClubs[index] = joinedClubs[index].copy(nickname = confirmedName)
}
