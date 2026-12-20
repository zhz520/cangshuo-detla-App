package cn.zhanxingge.club.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.zhanxingge.club.core.designsystem.theme.AppColors

/** Only the data region owns progress; do not block the bottom bar or the toolbar. */
@Composable
fun StarLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            Modifier.size(28.dp).semantics { contentDescription = "加载中" },
            color = AppColors.InkPrimary, strokeWidth = 2.5.dp, trackColor = AppColors.Gold
        )
    }
}
