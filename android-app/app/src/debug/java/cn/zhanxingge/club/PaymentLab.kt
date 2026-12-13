package cn.zhanxingge.club

import cn.zhanxingge.club.core.network.WxLabIdentity

// Independent, loopback-only lab build. No WeChat client initialization or real merchant keys.
internal val paymentLab: WxLabIdentity? =
    if (BuildConfig.APPLICATION_ID == "cn.zhanxingge.club.local" &&
        BuildConfig.API_BASE_URL == "http://127.0.0.1:31867/") WxLabIdentity("wx1234567890abcd11", "1000000011")
    else null
