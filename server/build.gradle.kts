plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

// Repositories kommen zentral aus settings.gradle.kts (FAIL_ON_PROJECT_REPOS).

dependencies {
    // org.json fürs Lobby-Protokoll (kommt auf dem Pi mit, kein Android nötig)
    implementation("org.json:json:20261213")

    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.example.streitpatience.server.MainKt")
}

// Fat-Alternative ohne Extra-Plugin: installDist liefert build/install/server/bin/server
// (Startskript + lib/*.jar) – genau was das systemd-Service auf dem Pi 3 braucht.
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}
