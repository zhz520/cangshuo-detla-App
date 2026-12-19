package cn.zhanxingge.club

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.zhanxingge.club.core.network.invitationCode

class MainActivity : ComponentActivity() {
    private var invitation by mutableStateOf<String?>(null)

    // Never forward external extras, ClipData or a navigation back stack to Compose.
    private fun receive(source: Intent?) {
        if (source == null || source.action != Intent.ACTION_VIEW ||
            (source.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        source.dataString?.let { invitationCode(it, linkOnly = true) }?.let { invitation = it }
    }

    override fun onNewIntent(intent: Intent) {
        val clean = Intent(this, MainActivity::class.java)
        setIntent(clean)
        super.onNewIntent(clean)
        receive(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val source = intent
        setIntent(Intent(this, MainActivity::class.java))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(source)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContent {
            XingGeAppRoot(
                invitation = invitation,
                consumeInvitation = { if (invitation == it) invitation = null },
                onDecline = { finishAndRemoveTask() },
                onUpdateStatusBarLightContent = { darkHero ->
                    enableEdgeToEdge(
                        statusBarStyle = if (darkHero) {
                            SystemBarStyle.dark(Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                        },
                        navigationBarStyle = if (darkHero) {
                            SystemBarStyle.dark(Color.parseColor("#171A21"))
                        } else {
                            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                        }
                    )
                }
            )
        }
    }
}
