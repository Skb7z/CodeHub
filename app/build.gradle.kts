plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.chaquo.python")
}

android {
    namespace = "dev.pycode.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.codehub.app"
        minSdk = 24
        targetSdk = 35
        // CI passes the run number so every build has a higher version and installs over the previous one.
        val vc = (project.findProperty("pycode.versionCode") as String?)?.toIntOrNull() ?: 1
        versionCode = vc
        versionName = "1.0.$vc"
        // Address of your CodeHub server (see /server). Can also be changed inside the app: Settings -> Online.
        val server = ((project.findProperty("codehub.server") as String?) ?: "").replace("\"", "").trim()
        buildConfigField("String", "SERVER_URL", "\"$server\"")
        ndk {
            val abis = (project.findProperty("pycode.abis") as String?) ?: "arm64-v8a"
            abiFilters += abis.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    // One fixed signing key for every build, so a new APK can update the installed app (keeping its data).
    // The key is NEVER stored in the repository: GitHub Actions rebuilds it from encrypted Secrets and passes it in
    // through environment variables. Without them the build falls back to a random debug key.
    signingConfigs {
        val ks = System.getenv("CODEHUB_KEYSTORE")
        if (!ks.isNullOrBlank() && file(ks).exists()) {
            create("pycode") {
                storeFile = file(ks)
                storePassword = System.getenv("CODEHUB_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CODEHUB_KEY_ALIAS") ?: "codehub"
                keyPassword = System.getenv("CODEHUB_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug { signingConfigs.findByName("pycode")?.let { signingConfig = it } }
        // Release = the version for real users. It is signed with the fixed key when the secret exists,
        // otherwise with the standard debug key so the APK is still installable (it just cannot update an app signed with another key).
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("pycode") ?: signingConfigs.getByName("debug")
        }
    }
    // A lint finding must not stop the release APK from being built.
    lint { checkReleaseBuilds = false; abortOnError = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}

chaquopy {
    defaultConfig {
        version = "3.13"
        val bundle = ((project.findProperty("pycode.bundle") as String?) ?: "")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (bundle.isNotEmpty()) {
            pip { bundle.forEach { install(it) } }
        }
    }
}

// Builds the CodeMirror 6 bundle (editor-src -> assets/editor/bundle.js) when it is missing. Needs Node.js 18+.
val editorBundle = tasks.register<Exec>("buildEditorBundle") {
    workingDir = file("../editor-src")
    val cmd = "npm install --no-audit --no-fund && npm run build"
    if (System.getProperty("os.name").lowercase().contains("windows")) {
        commandLine("cmd", "/c", cmd)
    } else {
        commandLine("sh", "-c", cmd)
    }
    onlyIf { !file("src/main/assets/editor/bundle.js").exists() }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(editorBundle) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    testImplementation("junit:junit:4.13.2")
}
