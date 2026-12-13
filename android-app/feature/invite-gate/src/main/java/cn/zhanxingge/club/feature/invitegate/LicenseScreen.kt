package cn.zhanxingge.club.feature.invitegate

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonElement

private suspend fun licenseBitmap(value: String, challenge: Boolean): ImageBitmap = withContext(Dispatchers.Default) {
    require(value.length in 1..(if (challenge) 65536 else 2097152))
    val bytes = Base64.decode(value, Base64.NO_WRAP)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    val max = if (challenge) 256 else 1600
    require(bounds.outWidth in 1..max && bounds.outHeight in 1..max)
    require(bounds.outMimeType == if (challenge) "image/png" else "image/jpeg")
    requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size)).asImageBitmap()
}

@Composable
fun ClubLicenseScreen(store: AppLiveStore, onBack: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) foreground = false
            if (event == Lifecycle.Event.ON_START) foreground = true
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("经营者亮照", onBack = onBack, grayBg = true)
        SecureDocument { if (foreground) key(store.api) { LicenseContent(store.api) } }
    }
}

@Composable
private fun LicenseContent(api: ClubApi) {
    val scope = rememberCoroutineScope()
    val path = STORE + "license"
    var info by remember { mutableStateOf<JsonElement?>(null) }
    var challenge by remember { mutableStateOf<ImageBitmap?>(null) }
    var challengeId by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    fun request(verify: Boolean) {
        if (loading) return
        if (verify && answer.length != 5) { error = "请输入 5 位图形验证码"; return }
        val payload = if (verify) body("challengeId" to challengeId, "answer" to answer) else body()
        loading = true
        error = ""
        answer = ""
        challenge = null
        challengeId = ""
        photo = null
        scope.launch {
            try {
                val data = api.write(path + if (verify) "/view" else "/challenge", payload)
                val image = licenseBitmap(data.str("imageBase64"), !verify)
                if (verify) photo = image else {
                    challengeId = data.str("challengeId")
                    challenge = image
                }
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) {
                  error = when ((e as? Rejected)?.code) {
                      40000 -> "图形验证码错误或已失效，请重新获取"
                      40400 -> { refresh++; "公示信息已更新，请重新查验" }
                      else -> (e as? Rejected)?.message ?: "查验失败，请重试"
                  }
              } finally { loading = false }
        }
    }
    LaunchedEffect(refresh) {
        info = null
        try { info = api.get(path) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = (e as? Rejected)?.message ?: "无法加载经营主体" }
    }
    LaunchedEffect(photo) {
        if (photo != null) {
            delay(60_000)
            photo = null
            refresh++
        }
    }
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        info?.let { data ->
            SurfaceCard {
                Text(data.str("company"), fontSize = 17.sp, color = AppColors.InkPrimary)
                Text("统一社会信用代码：" + data.str("creditCode"), fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 8.dp), color = AppColors.InkSecondary)
                Text("经营门店：" + data.str("clubName"), fontSize = 13.sp, color = AppColors.InkSecondary)
            }
            when {
                !data.flag("published") -> Text("经营者尚未公示执照图片", fontSize = 14.sp, color = AppColors.InkMuted)
                !data.flag("verificationReady") -> Text("证照暂无法查验，请稍后再试", fontSize = 14.sp, color = AppColors.InkMuted)
                photo != null -> {
                    val image = requireNotNull(photo)
                    Image(image, "经营者提交的营业执照公示副本", Modifier.fillMaxWidth().aspectRatio(image.width.toFloat()/image.height))
                    Text("仅供本店查验，60 秒后隐藏", fontSize = 12.sp, color = AppColors.InkMuted)
                    OutlineButton("收起", { photo = null; refresh++ }, compact = true)
                }
                loading -> InlineRegionSkeleton()
                challenge == null -> PrimaryButton("获取图形验证码", { request(false) })
                else -> {
                    val image = requireNotNull(challenge)
                    UnderlineTextField(answer, { answer = it.filter { c -> c in '0'..'9' }.take(5) }, "图形验证码", trailing = {
                        Image(image,"验证码，点击换一张",Modifier.width(114.dp).height(42.dp).clickable { request(false) })
                    })
                    PrimaryButton("查看公示副本", { request(true) })
                }
            }
        } ?: if (error.isEmpty()) InlineRegionSkeleton() else {
            OutlineButton("重新加载", { error = ""; refresh++ })
        }
        if (error.isNotEmpty()) Text(error, color = AppColors.Crimson, fontSize = 13.sp)
    }
}
