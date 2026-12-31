import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    // Analyzed by the app's lint (checkDependencies): core runs on the phone too, Android 10 included.
    alias(libs.plugins.android.lint)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

// src/main: plain Kotlin, also compiled for iOS by :core-ios. src/jvm: what needs the JVM (java.io,
// XML, java.text, locks): the replay and audit tools, GPX reading, the canvas cache, the demo resource.
sourceSets {
    main {
        kotlin.srcDir("src/jvm/kotlin")
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    implementation(libs.concentus)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// ./gradlew :core:replay --args="trajet.gpx [radars.json] [dossier des tuiles]"
tasks.register<JavaExec>("replay") {
    group = "zenith"
    description = "Rejoue un trajet GPX et liste les annonces."
    mainClass = "zenith.core.ReplayKt"
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
}

// ./gradlew :core:audit --args="radars.json dossier_des_tuiles [trajets] [graine]"
tasks.register<JavaExec>("audit") {
    group = "zenith"
    description = "Trajets simulés sur les vraies routes et les vrais radars : radars ratés, annonces hors route."
    mainClass = "zenith.core.FieldAuditMain"
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
}

// ./gradlew :core:limits --args="dossier_des_tuiles [trajets] [graine] [tot]"
tasks.register<JavaExec>("limits") {
    group = "zenith"
    description = "Trajets simulés à la limite sur les vraies routes : limite affichée fausse, « Limite X » dit à tort."
    mainClass = "zenith.core.LimitAuditMain"
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
}

// ./gradlew :core:sweep --args="radars.json dossier_des_tuiles [variantes] [graine]"
tasks.register<JavaExec>("sweep") {
    group = "zenith"
    description = "Chaque radar des tuiles, de chaque côté, avec des variantes de conduite : ratés, annonces tardives, doublons."
    mainClass = "zenith.core.RadarSweepMain"
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
}

// ./gradlew -q :core:phrases : what the voice must have recorded (scripts/voice.py).
tasks.register<JavaExec>("phrases") {
    group = "zenith"
    description = "Toutes les phrases que la voix de Zenith doit savoir dire."
    mainClass = "zenith.core.PhrasesKt"
    classpath = sourceSets["main"].runtimeClasspath
    defaultCharacterEncoding = "UTF-8"
    jvmArgs("-Dstdout.encoding=UTF-8")
}
