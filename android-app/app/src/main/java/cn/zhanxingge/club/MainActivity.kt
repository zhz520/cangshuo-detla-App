package cn.zhanxingge.club

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cn.zhanxingge.club.core.designsystem.theme.XingGeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE)
        )
        setContent {
            XingGeAppRoot(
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
                            SystemBarStyle.light(Color.WHITE, Color.WHITE)
                        }
                    )
                }
            )
        }
    }
}
