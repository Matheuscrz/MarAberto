import java.io.File
import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// O google-services.json é específico de cada instalação e não é versionado.
// Sem o arquivo não há como o plugin do Google Services gerar os recursos do
// Firebase; em builds de CI (APK debug) ele é aplicado apenas quando existir,
// para não quebrar o build por ausência de configuração.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("key.properties")
if (keystorePropertiesFile.exists()) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}
val releaseStoreFilePath = keystoreProperties.getProperty("storeFile")
    ?: System.getenv("ANDROID_KEYSTORE_FILE")
val releaseStorePassword = keystoreProperties.getProperty("storePassword")
    ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = keystoreProperties.getProperty("keyAlias")
    ?: System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword = keystoreProperties.getProperty("keyPassword")
    ?: System.getenv("ANDROID_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank()
    && !releaseStorePassword.isNullOrBlank()
    && !releaseKeyAlias.isNullOrBlank()
    && !releaseKeyPassword.isNullOrBlank()
val isReleaseTaskRequested = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true)
}

fun readBuildParam(propName: String, envName: String): String? =
    (project.findProperty(propName) as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(envName)?.trim()?.takeIf { it.isNotEmpty() }

val pinDomain = readBuildParam("pinDomain", "MARABERTO_PIN_DOMAIN")
val pinPrimary = readBuildParam("pinPrimary", "MARABERTO_PIN_PRIMARY")
val pinBackup = readBuildParam("pinBackup", "MARABERTO_PIN_BACKUP")
val pinExpiration = readBuildParam("pinExpiration", "MARABERTO_PIN_EXPIRATION") ?: "2028-01-01"
val allowUnpinnedRelease = readBuildParam("allowUnpinnedRelease", "MARABERTO_ALLOW_UNPINNED_RELEASE")
    ?.equals("true", ignoreCase = true) == true
val enablePinningInDebug = readBuildParam("enablePinningInDebug", "MARABERTO_ENABLE_PINNING_IN_DEBUG")
    ?.equals("true", ignoreCase = true) == true
val hasPinConfig = !pinDomain.isNullOrBlank() && !pinPrimary.isNullOrBlank() && !pinBackup.isNullOrBlank()

val sha256PinRegex = Regex("^[A-Za-z0-9+/]{43}=$")

if (hasPinConfig) {
    if (pinPrimary == pinBackup) {
        throw org.gradle.api.GradleException(
            "Configuração de certificate pinning inválida: pinPrimary e pinBackup devem ser distintos para permitir rotação segura."
        )
    }
    if (!sha256PinRegex.matches(pinPrimary!!) || !sha256PinRegex.matches(pinBackup!!)) {
        throw org.gradle.api.GradleException(
            "Configuração de certificate pinning inválida: pinPrimary e pinBackup devem ser hashes SHA-256 em Base64 válido (44 caracteres terminando em '=')."
        )
    }
}

if (isReleaseTaskRequested && !hasReleaseSigning) {
    throw org.gradle.api.GradleException(
        "Build de release Android bloqueado: configure mobile/android/key.properties " +
            "ou as variáveis ANDROID_KEYSTORE_FILE, ANDROID_KEYSTORE_PASSWORD, " +
            "ANDROID_KEY_ALIAS e ANDROID_KEY_PASSWORD. Assinatura com chave de debug não é permitida em release."
    )
}

if (isReleaseTaskRequested && !hasPinConfig && !allowUnpinnedRelease) {
    throw org.gradle.api.GradleException(
        "Build de release Android bloqueado: configure MARABERTO_PIN_DOMAIN, MARABERTO_PIN_PRIMARY e MARABERTO_PIN_BACKUP " +
            "(ou -PpinDomain / -PpinPrimary / -PpinBackup). Para builds de homologação sem domínio fixo, use -PallowUnpinnedRelease=true."
    )
}

fun writePinnedNetworkSecurityConfig(targetBuildType: String) {
    val xmlDir = layout.buildDirectory.dir("generated/res/pinning/$targetBuildType/xml").get().asFile
    xmlDir.mkdirs()
    val safeDomain = pinDomain!!.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val safeExpiration = pinExpiration.replace("\"", "")
    val xmlFile = File(xmlDir, "network_security_config.xml")
    xmlFile.writeText(
        """
        <?xml version="1.0" encoding="utf-8"?>
        <network-security-config>
            <base-config cleartextTrafficPermitted="false">
                <trust-anchors>
                    <certificates src="system" />
                </trust-anchors>
            </base-config>
            <domain-config>
                <domain includeSubdomains="true">$safeDomain</domain>
                <pin-set expiration="$safeExpiration">
                    <pin digest="SHA-256">$pinPrimary</pin>
                    <pin digest="SHA-256">$pinBackup</pin>
                </pin-set>
            </domain-config>
        </network-security-config>
        """.trimIndent() + "\n",
        Charsets.UTF_8,
    )
}

android {
    namespace = "org.maraberto.app"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "org.maraberto.app"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        // Uses the version code from pubspec.yaml. When using split APKs, 1000 * ABI_VERSION
        // is added automatically by Flutter. (https://developer.android.com/studio/build/configure-apk-splits#configure-APK-versions)
        // You can force using the value of versionCode by specifying the `-P force-version-code-ignoring-abi=true`
        // flag during build.
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    if (hasPinConfig) {
        writePinnedNetworkSecurityConfig("release")
        sourceSets.getByName("release").res.srcDir(
            layout.buildDirectory.dir("generated/res/pinning/release").get().asFile
        )
        if (enablePinningInDebug) {
            writePinnedNetworkSecurityConfig("debug")
            sourceSets.getByName("debug").res.setSrcDirs(
                listOf(layout.buildDirectory.dir("generated/res/pinning/debug").get().asFile)
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}
