import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties

// Aplicația pentru calculator: tabla pe 3 săptămâni, ziua, cronometrul, măsurarea automată.
// Folosește aceeași logică (:core) ca telefonul și se sincronizează prin același server.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.org.json)
    implementation(libs.jna.platform)       // fereastra activă și inactivitatea, din Windows (măsurarea automată)
    testImplementation(libs.junit)
}

// adresa serverului și cheia Firebase (publică, ca în aplicația de telefon) vin din local.properties
// și din google-services.json, nu din cod, ca să nu ajungă în Git
val generatedConfig = layout.buildDirectory.dir("generated/config")
val writeConfig = tasks.register("writeDesktopConfig") {
    // valorile se citesc aici (la configurare), ca sarcina să țină doar texte și fișiere (cache-ul Gradle)
    val localProps = rootProject.file("local.properties")
    val googleServices = rootProject.file("app/google-services.json")
    val props = Properties().apply { if (localProps.exists()) localProps.inputStream().use(::load) }
    val cloudUrl = props.getProperty("CLOUD_URL", "").trim().trimEnd('/')
    val apiKey = if (googleServices.exists())
        Regex("\"current_key\"\\s*:\\s*\"([^\"]+)\"").find(googleServices.readText())?.groupValues?.get(1).orEmpty()
    else ""
    val outFile = generatedConfig.get().file("md/utm/digitalmirror/desktop/Config.kt").asFile
    inputs.property("cloudUrl", cloudUrl)
    inputs.property("apiKey", apiKey)
    outputs.file(outFile)
    doLast {
        val file = outFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package md.utm.digitalmirror.desktop
            |
            |/** Generat la build din local.properties și google-services.json. */
            |object Config {
            |    const val CLOUD_URL = "$cloudUrl"
            |    const val FIREBASE_API_KEY = "$apiKey"
            |}
            """.trimMargin()
        )
    }
}
sourceSets.main { kotlin.srcDir(generatedConfig) }
tasks.named("compileKotlin") { dependsOn(writeConfig) }

compose.desktop {
    application {
        mainClass = "md.utm.digitalmirror.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "DigitalMirror"
            packageVersion = "1.0.0"
            description = "Planificare din istoricul tău"
        }
    }
}
