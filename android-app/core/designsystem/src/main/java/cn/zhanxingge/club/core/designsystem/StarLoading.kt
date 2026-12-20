package cn.zhanxingge.club.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.zhanxingge.club.core.designsystem.components.SvgRefreshSpinnerIcon

/** Only the data region owns progress; do not block the bottom bar or the toolbar. */
@Composable
fun StarLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        SvgRefreshSpinnerIcon(
            pullFractionProvider = { 1f }, isRefreshing = true, size = 26.dp,
            modifier = Modifier.semantics { contentDescription = "加载中" }
        )
    }
}
