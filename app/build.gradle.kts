import com.android.build.api.variant.FilterConfiguration
import java.time.Duration

plugins {
    id("com.android.application")
}

// -PnoRust: ren Kotlin-build uden Rust-værktøjskæden og uden native-bibliotek i APK'en.
val rustEnabled = !providers.gradleProperty("noRust").isPresent

// Én APK pr. slags telefon, med navnet folk ser. En APK uden telefonens slags kan ikke installeres på den.
// Emulatoren på computeren: tilføj -Pemulator.
val abis = buildMap {
    put("arm64-v8a", "arm64")
    put("armeabi-v7a", "arm32")
    if (providers.gradleProperty("emulator").isPresent) put("x86_64", "x86_64")
}

// Pixelløkkerne i Rust: hver slags telefon og denne computer (tests).
val rustAndroid = layout.buildDirectory.dir("rust/android").get().asFile
val rustHost = layout.buildDirectory.dir("rust/host").get().asFile
val rustHostLib = File(rustHost, "libsouls_pixels.so")
val buildRust = if (rustEnabled) tasks.register<Exec>("buildRust") {
    commandLine("bash", rootProject.file("native/build.sh").path, rustAndroid.path, rustHost.path, *abis.keys.toTypedArray())
    // Følg hele native-mappen, så nye eller ændrede kilder altid bygger igen.
    inputs.files(fileTree(rootProject.file("native")) { include("**/*.rs", "build.sh", "rust-version") })
    // Flagene står i build.sh, og versionen i rust-version. Resten, der kan ændre resultatet, er disse valg.
    inputs.property("abis", abis.keys.toList())
    listOf("RUSTC", "RUSTUP_HOME", "SOULS_TOOLS", "ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "SOULS_ANDROID_API").forEach {
        inputs.property(it, providers.environmentVariable(it).orElse(""))
    }
    outputs.dirs(rustAndroid, rustHost)
} else null
val rustTask = buildRust
if (rustTask != null) {
    val rust = rustTask
    tasks.configureEach { if (name == "preBuild") dependsOn(rust) }
}

android {
    namespace = "dev.grumb13.soulshelper"
    compileSdk = 37

    lint {
        checkReleaseBuilds = true
        abortOnError = true
        disable += "ChromeOsAbiSupport"   // appen er til telefoner; x86_64 bygges kun til emulatoren
    }

    defaultConfig {
        applicationId = "dev.grumb13.soulshelper"
        minSdk = 30   // takeScreenshot, WindowMetrics og WindowInsets.Type kræver Android 11
        targetSdk = 37
        versionCode = 32
        versionName = "0.9.4"
    }

    // Debug: fast lokal nøgle (ikke i git), så debug-builds kan installeres oven på hinanden.
    // Release: nøglen ligger uden for repoet og angives med miljøvariabler:
    //   SOULS_KEYSTORE (sti til .jks), SOULS_KEYSTORE_PASSWORD (samme kode til nøglelager og nøgle),
    //   SOULS_KEY_ALIAS (valgfri, standard "souls-helper").
    signingConfigs {
        val debugKs = rootProject.file(".android/debug.keystore")
        if (debugKs.isFile) getByName("debug") {
            storeFile = debugKs
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        val ks = System.getenv("SOULS_KEYSTORE")
        if (ks != null) create("release") {
            storeFile = file(ks)
            storePassword = System.getenv("SOULS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("SOULS_KEY_ALIAS") ?: "souls-helper"
            keyPassword = System.getenv("SOULS_KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        // Testversionen er sin egen app, så den ligger ved siden af den udgivne og aldrig overskriver den.
        // Navnet "Souls Helper Test" står i src/debug. Det skjulte id beholder ".rust", så testversionen
        // kan opdateres uden at miste indstillinger. Den udgivne app har ingen af delene.
        getByName("debug") {
            applicationIdSuffix = ".rust"
            versionNameSuffix = "-test"
            // -Pspeed: til tidsmåling. Android kører en debuggable app langsommere end den udgivne.
            if (providers.gradleProperty("speed").isPresent) isDebuggable = false
        }
        getByName("release") {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Uden Rust er der intet, der skiller telefonerne ad, og én APK passer til alle.
    splits.abi {
        isEnable = rustEnabled
        reset()
        include(*abis.keys.toTypedArray())
        isUniversalApk = false
    }

    // I Kotlin-only-tilstand må et gammelt Rust-build i build/ ikke ende i APK'en.
    if (rustEnabled) sourceSets.getByName("main").jniLibs.srcDir(rustAndroid)

    // Rigtige skærmbilleder fra spillet til GameTest. De tilhører spillets udgiver og ligger
    // uden for repoet; mangler mappen, springes de test over.
    val testImages = rootProject.file("../test-images")
    if (testImages.isDirectory) sourceSets.getByName("test").resources.srcDir(testImages)
}

// Fx SoulsHelper_v0.9.2_arm64.apk og SoulsHelper_v0.9.2_arm32.apk.
androidComponents.onVariants { variant ->
    variant.outputs.forEach { output ->
        val abi = output.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
        val suffix = abi?.let { "_" + abis.getValue(it) }.orEmpty()
        output.outputFileName.set(output.versionName.map { "SoulsHelper_v$it$suffix.apk" })
    }
}

// Til daglig springes de langsomme tests (@Category(Slow)) over. Alle tests: tilføj -Pfull.
// Tidsgrænsen stopper en kørsel, der løber løbsk.
val fullTests = providers.gradleProperty("full").isPresent
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(if (fullTests) 45 else 4))
    useJUnit { if (!fullTests) excludeCategories("dev.grumb13.soulshelper.Slow") }
    // Alle tests bruger Rust, som appen gør. Kun Kotlin: tilføj -PnoRust.
    val rust = rustTask
    if (rust != null) {
        dependsOn(rust)
        // Test-kørslen skal køre igen, når det nybyggede native-bibliotek ændrer sig.
        inputs.file(rustHostLib).withPropertyName("rustHostLibrary")
        systemProperty("souls.native", rustHostLib.path)
    } else {
        // NativeTest springer kun over, når dette eksplicit er sat af -PnoRust.
        systemProperty("souls.noRust", "true")
    }
    // Flere runder i simulationerne (Logic*SimTest): -Pfull -Dsim.scale=5
    providers.systemProperty("sim.scale").orNull?.let { systemProperty("sim.scale", it) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
