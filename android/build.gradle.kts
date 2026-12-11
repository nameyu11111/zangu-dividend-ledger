plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Kotlin 2.0 起 Compose 编译器必须由独立插件提供（不再用 composeOptions.kotlinCompilerExtensionVersion）
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    // Room 用 KSP 生成代码；版本必须与 Kotlin 2.0.21 对齐
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
}
