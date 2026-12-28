import java.time.Duration

plugins {
    id("com.android.application")
}

android {
    namespace = "dev.grumb13.soulshelper"
    compileSdk = 37

    lint {
        checkReleaseBuilds = false
    }

    defaultConfig {
        applicationId = "dev.grumb13.soulshelper"
        minSdk = 30   // takeScreenshot, WindowMetrics og WindowInsets.Type kræver Android 11
        targetSdk = 37
        versionCode = 28
        versionName = "0.9.0"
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
        // Navnet "Souls Helper Test" står i src/debug.
        getByName("debug") {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
        }
        getByName("release") {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Rigtige skærmbilleder fra spillet til GameTest. De tilhører spillets udgiver og ligger
    // uden for repoet; mangler mappen, springes de test over.
    val testImages = rootProject.file("../test-images")
    if (testImages.isDirectory) sourceSets.getByName("test").resources.srcDir(testImages)
}

// Til daglig springes de langsomme tests (@Category(Slow)) over. Alle tests: tilføj -Pfull.
// Tidsgrænsen stopper en kørsel, der løber løbsk.
val fullTests = providers.gradleProperty("full").isPresent
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(if (fullTests) 45 else 4))
    useJUnit { if (!fullTests) excludeCategories("dev.grumb13.soulshelper.Slow") }
    // Flere runder i simulationerne (Logic*SimTest): -Pfull -Dsim.scale=5
    providers.systemProperty("sim.scale").orNull?.let { systemProperty("sim.scale", it) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
