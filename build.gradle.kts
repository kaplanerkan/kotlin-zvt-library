plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.ksp) apply false
    // AGP provides Kotlin for Android. The simulator uses the standalone JVM plugin.
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.maven.publish) apply false
}

// The Kotlin IDE importer registers this task only during sync. Its classpath
// includes both debug JARs even when no Android build has run yet.
tasks.named { it == "prepareKotlinIdeaImport" }.configureEach {
    dependsOn(
        ":panda-zvt-library:createFullJarDebug",
        ":app:bundleDebugClassesToCompileJar",
    )
}
