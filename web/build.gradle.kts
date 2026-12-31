plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    js {
        browser()
        useEsModules()
        binaries.executable()
    }
    sourceSets {
        commonMain {
            kotlin.srcDir("../core/src/main/kotlin")
            dependencies {
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}
