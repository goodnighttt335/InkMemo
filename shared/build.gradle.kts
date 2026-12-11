import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    jvmToolchain(17)
    jvm()
    val xcf = XCFramework("InkMemoCore")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "InkMemoCore"
            isStatic = true
            xcf.add(this)
        }
    }
    js {
        nodejs()
        useCommonJs()
        generateTypeScriptDefinitions()
        binaries.library()
    }

    sourceSets {
        jsMain.dependencies {
            implementation(npm("adm-zip", "0.5.16"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation("junit:junit:4.13.2")
        }
    }
}

for (nodeProject in listOf(project, rootProject)) {
    nodeProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin> {
        nodeProject.the<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().download = false
    }
}
