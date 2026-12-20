package cn.zhanxingge.club.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

@Composable
fun StarBrandMark(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.star_mark), contentDescription = null, modifier = modifier)
}
