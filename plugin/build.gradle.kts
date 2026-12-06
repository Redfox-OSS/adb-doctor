import org.jetbrains.changelog.Changelog
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.5.0"
    id("org.jetbrains.intellij.platform") version "2.20.1"
    id("org.jetbrains.changelog") version "2.5.0"
}

group = "com.redfox.adbdoctor"
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

// Compile against a local Android Studio when there is one (no download); CI downloads IntelliJ IDEA instead.
val ideLocalPath: String = providers.gradleProperty("ideLocalPath")
    .orElse("${System.getProperty("user.home")}/Applications/Android Studio.app").get()
val useLocalIde = file(ideLocalPath).exists() && !providers.gradleProperty("ciPlatform").isPresent

dependencies {
    intellijPlatform {
        if (useLocalIde) local(ideLocalPath)
        else intellijIdea(providers.gradleProperty("platformVersion"))
        testFramework(TestFrameworkType.Platform)
        pluginVerifier()
    }
    testImplementation("junit:junit:4.13.2")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Use the platform's interface default methods instead of generating bridges to them; the bridges
        // count as "internal API usage" in the Plugin Verifier and Marketplace review.
        jvmDefault.set(JvmDefaultMode.NO_COMPATIBILITY)
    }
}
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

changelog {
    path = file("../CHANGELOG.md").canonicalPath
    groups.empty()
    repositoryUrl = "https://github.com/Redfox-OSS/adb-doctor"
}

// Rendered once at configuration time (a lazy provider here breaks the configuration cache).
val releaseNotes: String = with(changelog) {
    renderItem(
        (getOrNull(project.version.toString()) ?: getUnreleased()).withHeader(false).withEmptySections(false),
        Changelog.OutputType.HTML,
    )
}

intellijPlatform {
    buildSearchableOptions = false
    instrumentCode = false
    pluginConfiguration {
        version = project.version.toString()
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
        // "What's new" in Settings › Plugins comes from CHANGELOG.md.
        changeNotes = releaseNotes
    }
    // Marketplace signing and upload, from environment variables (GitHub secrets in the Release workflow).
    // See docs/PUBLISHING.md. Without them, signPlugin/publishPlugin are simply not run.
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
    // Locally: verify against the installed Studio (no download). CI: the IDEs JetBrains recommends.
    pluginVerification {
        ides {
            if (useLocalIde) local(ideLocalPath) else recommended()
        }
    }
}

// Ship the same script the terminal uses, so both always run identical checks.
val generatedResources = layout.buildDirectory.dir("generated/resources")
val writeVersion = tasks.register("writeVersion") {
    val version = project.version.toString()
    val out = generatedResources.map { it.file("adbdoctor/version.txt") }
    inputs.property("version", version)
    outputs.file(out)
    doLast { out.get().asFile.apply { parentFile.mkdirs(); writeText(version) } }
}

tasks.processResources {
    from(generatedResources) // the plugin reads its own version without internal platform APIs
    dependsOn(writeVersion)
}

// `./gradlew runIde` opens a sandboxed Studio on this repo folder to try the plugin.
tasks.named<org.jetbrains.intellij.platform.gradle.tasks.RunIdeTask>("runIde") {
    args(rootDir.parentFile.absolutePath)
    // `./gradlew runIde -PfakeAdb` swaps in tests/fake-adb (driven by FAKE_* variables), to try failure paths
    // without touching the real adb server or phone.
    if (providers.gradleProperty("fakeAdb").isPresent) {
        environment("ADB_PATH", rootDir.resolve("../tests/fake-adb").canonicalPath)
        System.getenv().filterKeys { it.startsWith("FAKE_") || it.startsWith("ADB_DOCTOR_TEST_") }.forEach { (k, v) -> environment(k, v) }
    }
    jvmArgumentProviders += CommandLineArgumentProvider {
        listOf("-Didea.trust.all.projects=true", "-Djb.consents.confirmation.enabled=false", "-Djb.privacy.policy.text=<!--999.999-->")
    }
}

// `./gradlew test --tests '*HostSmokeTest*' -Psmoke` prints what the real OS checks find on this machine (read-only).
tasks.test {
    if (providers.gradleProperty("smoke").isPresent) systemProperty("adbdoctor.smoke", "true")
    testLogging { showStandardStreams = providers.gradleProperty("smoke").isPresent }
}
