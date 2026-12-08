import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))

    implementation(compose.desktop.currentOs)
    implementation(compose.runtime)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.46.0")

    // :shared declares these as implementation()/compileOnly(), so the desktop module adds them itself.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")   // Dispatchers.Main on desktop
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")

    // DPAPI (Crypt32Util) and Advapi32Util (theme registry key).
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation("net.java.dev.jna:jna-platform:5.19.1")
}

// :shared brings androidx.compose.runtime:runtime:1.13.0 (jvm). Compose Multiplatform 1.13.0 ships
// org.jetbrains.compose.runtime built from the same Jetpack 1.13.0 sources with the same packages, so the
// desktop classpath keeps only one copy: the CMP one. Excluded from the resolved classpaths only.
// (no exclusion: CMP 1.13 desktop runtime resolves to the androidx.compose.runtime jvm artifacts)

// ---- Localisation ----
// Generates strings_en.properties and strings_zh_CN.properties at build time from:
//   1. HermesAndroid/core/src/main/res/values{,-zh-rCN}/strings.xml (single source of truth for shared keys)
//   2. desktop/src/main/strings/values{,-zh-rCN}/strings.xml (desktop-only keys; they win on a name clash)
// Nothing is copied by hand, so the desktop cannot drift from the Android strings.
val stringsOut = layout.buildDirectory.dir("generated/hermes-strings")
val androidRes = rootProject.file("../HermesAndroid/core/src/main/res")
val desktopStrings = project.file("src/main/strings")

fun unescapeAndroid(s: String): String = Regex("""\\(.)""").replace(s) { m ->
    when (val c = m.groupValues[1]) {
        "n" -> "\n"
        "t" -> "\t"
        else -> c
    }
}

fun parseAndroidStrings(xml: File): Map<String, String> {
    val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml)
    val nodes = doc.getElementsByTagName("string")
    val out = LinkedHashMap<String, String>()
    for (i in 0 until nodes.length) {
        val el = nodes.item(i) as org.w3c.dom.Element
        if (el.getAttribute("translatable") == "false") continue
        out[el.getAttribute("name")] = unescapeAndroid(el.textContent)
    }
    return out
}

fun propValue(v: String): String {
    val escaped = v.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
    // Leading spaces would be trimmed by Properties.load; escape them.
    return escaped.replace(Regex("^ +")) { "\\u0020".repeat(it.value.length) }
}

val generateStrings = tasks.register("generateStrings") {
    inputs.dir(androidRes)
    inputs.dir(desktopStrings)
    outputs.dir(stringsOut)
    doLast {
        val out = stringsOut.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val targets = listOf("values" to "strings_en.properties", "values-zh-rCN" to "strings_zh_CN.properties")
        for ((valuesDir, fileName) in targets) {
            val table = LinkedHashMap<String, String>()
            table.putAll(parseAndroidStrings(androidRes.resolve("$valuesDir/strings.xml")))
            table.putAll(parseAndroidStrings(desktopStrings.resolve("$valuesDir/strings.xml")))
            val text = table.toSortedMap().entries.joinToString("") { (k, v) -> "$k=${propValue(v)}\n" }
            out.resolve(fileName).writeText(text, Charsets.UTF_8)
        }
    }
}

// ---- Version ----
// The desktop app shares the phone's version.properties (HermesAndroid root): name 0.X.Y -> MSI 1.X.Y
// (MSI needs a non-zero major), versionCode = VERSION_CODE. Both are bundled as desktop_version.properties.
val appVersion: Map<String, String> = project(":shared").projectDir.parentFile.resolve("version.properties")
    .readLines().filter { "=" in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
val versionName: String = appVersion.getValue("VERSION_NAME")
val versionCode: String = appVersion.getValue("VERSION_CODE")
// MSI refuses to overwrite an equal version, so every packageMsi run bumps desktop/msi-iter.txt (0..99):
// MSI version = 1.<minor>.<patch*100 + iter>, e.g. 0.3.40 -> 1.3.4001, 4002, ... (a new patch always sorts higher).
val msiIterFile = projectDir.resolve("msi-iter.txt")
var msiIter: Int = msiIterFile.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0
if (gradle.startParameter.taskNames.any { it.endsWith("packageMsi") || it.endsWith("packageReleaseMsi") }) {
    msiIter = (msiIter + 1).coerceAtMost(99)
    msiIterFile.writeText(msiIter.toString())
}
val msiParts = versionName.split('.')
val msiVersion: String = "1." + msiParts[1] + "." + (msiParts[2].toInt() * 100 + msiIter)
val versionOut = layout.buildDirectory.dir("generated/version")
val generateVersion by tasks.registering {
    inputs.property("name", versionName)
    inputs.property("code", versionCode)
    outputs.dir(versionOut)
    doLast {
        versionOut.get().asFile.resolve("desktop_version.properties").apply { parentFile.mkdirs() }
            .writeText("name=$versionName\ncode=$versionCode\n", Charsets.UTF_8)
    }
}

sourceSets.named("main") {
    resources.srcDir(stringsOut)
    resources.srcDir(versionOut)
}

tasks.named("processResources") {
    dependsOn(generateStrings, generateVersion)
}

compose.desktop {
    application {
        mainClass = "dev.oscar.hermes.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Hermes"
            packageVersion = msiVersion
            vendor = "Hermes"
            description = "Hermes desktop client for Windows"
            windows {
                menuGroup = "Hermes"
                iconFile.set(project.file("icons/hermes.ico"))
                shortcut = true
                upgradeUuid = "8a3e5f21-c7d4-4b96-a1e0-5d2f9c6b7e48"
            }
        }
    }
}

// Every MSI stops the running Hermes.exe of the install dir before replacing files (see scripts/msi-stop-running.ps1).
tasks.matching { it.name == "packageMsi" || it.name == "packageReleaseMsi" }.configureEach {
    doLast {
        val dir = layout.buildDirectory.dir("compose/binaries/main/msi").get().asFile
        dir.listFiles { f -> f.extension == "msi" }?.forEach { msi ->
            val p = ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                projectDir.resolve("scripts/msi-stop-running.ps1").absolutePath, "-Msi", msi.absolutePath)
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            check(p.waitFor() == 0) { "msi-stop-running failed: " + out }
        }
    }
}
