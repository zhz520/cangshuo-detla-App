# Keep Compose, core models, and Retrofit Endpoints safe when R8 minify is enabled for release builds
-keep class cn.zhanxingge.club.core.model.** { *; }
-keep interface cn.zhanxingge.club.core.network.** { *; }
