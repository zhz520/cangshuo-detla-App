package cn.zhanxingge.club.feature.invitegate

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.StarBrandMark
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.ImageKey

@Composable
internal fun ClubChoiceRow(
    name: String,
    logo: String,
    official: Boolean = false,
    available: Boolean = true,
    pinned: Boolean = false,
    subtitle: String = "",
    memberLevelNo: Int = 0,
    memberLevelIconUrl: String = "",
    manage: (() -> Unit)? = null,
    preview: () -> Unit,
    enter: () -> Unit,
    expandedContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.BgSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        enabled = available,
                        role = Role.Button,
                        onClickLabel = "查看俱乐部主页",
                        onClick = preview
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when {
                                logo.isNotEmpty() -> Color.Transparent
                                official -> Color(0xFF11131A)
                                else -> AppColors.GoldSoft
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        logo.isNotEmpty() -> AppImage(ImageKey.HERO_OFFICIAL, null, imageUrl = logo, modifier = Modifier.fillMaxSize())
                        official -> StarBrandMark(Modifier.size(38.dp))
                        else -> Text(
                            name.take(1),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.ObsidianOnDark
                        )
                    }
                }
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = name,
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = AppColors.InkPrimary
                    )
                    when {
                        official -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = Color(0xFFD99A00),
                                modifier = Modifier.size(14.dp)
                            )
                            Text("官方体验", fontSize = 12.5.sp, color = AppColors.InkSecondary)
                        }
                        pinned -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("置顶俱乐部", fontSize = 12.sp, color = AppColors.GoldText)
                            if (memberLevelNo > 0) {
                                NobleInlineRibbonBadge(
                                    level = memberLevelNo,
                                    text = "Lv.$memberLevelNo ${subtitle.ifBlank { "" }}".trim(),
                                    iconUrl = memberLevelIconUrl
                                )
                            }
                        }
                        memberLevelNo > 0 -> NobleInlineRibbonBadge(
                            level = memberLevelNo,
                            text = "Lv.$memberLevelNo ${subtitle.ifBlank { "" }}".trim(),
                            iconUrl = memberLevelIconUrl
                        )
                        subtitle.isNotBlank() -> Text(subtitle, fontSize = 12.5.sp, color = AppColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (manage != null) {
                IconButton(onClick = manage, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.MoreHoriz, "管理$name", tint = AppColors.InkMuted)
                }
            }
            if (available) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .clickable(role = Role.Button, onClick = enter)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "进入",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.ObsidianOnDark
                    )
                }
            } else {
                Text("暂停服务", color = AppColors.InkMuted, fontSize = 13.sp)
            }
        }
        if (expandedContent != null) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 0.5.dp,
                color = AppColors.DividerSubtle
            )
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                content = expandedContent
            )
        }
    }
}
