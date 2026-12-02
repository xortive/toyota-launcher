plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// Installed builds are identified in Diagnostics by the commit they were built from, e.g. 0.1.0-cde0404.
val gitHash = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short", "HEAD"); isIgnoreExitValue = true }
        .standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { it.isNotEmpty() }
// The tracked vector icons in android/drawable and three bundled fonts, renamed to Android resource names.
val syncSharedRes by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("generated/shared-res"))
    from("../drawable") { include("*.xml"); into("drawable") }
    val fonts = mapOf("NotoSansJP-Light.ttf" to "noto_sans_jp_light.ttf",
        "NotoSansJP-Bold.ttf" to "noto_sans_jp_bold.ttf",
        "CrownMono-Light.ttf" to "crown_mono_light.ttf")
    from("../../assets/fonts") { include(fonts.keys); rename { fonts.getValue(it) }; into("font") }
}
android {
    namespace = "dev.crown.headunit"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.crown.headunit"
        minSdk = 26
        // This sideloaded Android 10 headunit app must switch STA Wi-Fi for projection.
        // Android 10 blocks WifiManager.setWifiEnabled for targets 29 and later.
        targetSdk = 28
        versionCode = 1
        versionName = listOfNotNull("0.1.0", gitHash).joinToString("-")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].res.srcDir(syncSharedRes)
    lint {
        abortOnError = true
        // Sideloaded legacy headunit build, not a Google Play submission.
        disable += "ExpiredTargetSdkVersion"
    }
}
dependencies { testImplementation("junit:junit:4.13.2") }

// Only our adapter is dexed. The factory receiver stays installed on the headunit.
evaluationDependsOn(":auto-bridge")
evaluationDependsOn(":auto-contract")
val bridgeJar = project(":auto-bridge").tasks.named<Jar>("jar")
val contractJar = project(":auto-contract").tasks.named<Jar>("jar")
val bridgeDex = layout.buildDirectory.dir("generated/auto-bridge")
val d8Tools = configurations.create("d8Tools")
dependencies { add(d8Tools.name, "com.android.tools:r8:8.7.18") }
val compileAutoBridge by tasks.registering(JavaExec::class) {
    dependsOn(bridgeJar, contractJar)
    classpath = d8Tools
    mainClass.set("com.android.tools.r8.D8")
    inputs.file(bridgeJar.flatMap { it.archiveFile })
    inputs.file(contractJar.flatMap { it.archiveFile })
    outputs.dir(bridgeDex)
    doFirst {
        bridgeDex.get().asFile.mkdirs()
        args("--min-api", "26", "--lib", android.bootClasspath.first().absolutePath,
            "--classpath", contractJar.get().archiveFile.get().asFile.absolutePath,
            "--output", bridgeDex.get().asFile.absolutePath,
            bridgeJar.get().archiveFile.get().asFile.absolutePath)
    }
}
android.sourceSets["main"].assets.srcDir(bridgeDex)
tasks.named("preBuild") { dependsOn(compileAutoBridge, syncSharedRes) }
