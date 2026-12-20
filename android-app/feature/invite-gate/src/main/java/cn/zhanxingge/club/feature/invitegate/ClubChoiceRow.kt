package cn.zhanxingge.club.feature.invitegate

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.StarBrandMark
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.ImageKey

@Composable
internal fun ClubChoiceRow(
    name: String, logo: String, official: Boolean = false, available: Boolean = true,
    pinned: Boolean = false, manage: (() -> Unit)? = null, preview: () -> Unit, enter: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(
            enabled = available, role = Role.Button, onClickLabel = "查看俱乐部主页", onClick = preview
        ), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                when {
                    logo.isNotEmpty() -> AppImage(ImageKey.HERO_OFFICIAL, null, imageUrl = logo, modifier = Modifier.fillMaxSize())
                    official -> StarBrandMark(Modifier.size(52.dp))
                    else -> Text(name.take(1), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark,
                        modifier = Modifier.background(AppColors.GoldSoft, CircleShape).padding(14.dp))
                }
            }
            Column(Modifier.padding(start = 14.dp, end = 8.dp)) {
                Text(name, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = AppColors.InkPrimary)
                if (pinned) Text("置顶", fontSize = 12.sp, color = AppColors.InkMuted)
            }
        }
        if (manage != null) IconButton(onClick = manage) {
            Icon(Icons.Rounded.MoreHoriz, "管理" + name, tint = AppColors.InkSecondary)
        }
        if (available) {
            Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = enter),
                contentAlignment = Alignment.Center) {
                Text("进入", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = AppColors.ObsidianOnDark,
                    modifier = Modifier.background(AppColors.Gold, CircleShape).padding(horizontal = 21.dp, vertical = 8.dp))
            }
        } else Text("暂停服务", color = AppColors.InkMuted, fontSize = 13.sp)
    }
    HorizontalDivider(Modifier.padding(start = 70.dp), thickness = 0.5.dp, color = AppColors.DividerSubtle)
}
