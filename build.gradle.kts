plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 ships built-in Kotlin support; declaring KGP here only pins the Kotlin version.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}
