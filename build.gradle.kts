plugins {
    `kotlin-dsl`
    `java-gradle-plugin`
    `maven-publish`
}

group = "cn.xcnya"
version = "0.1.4"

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
    compileOnly("com.android.tools.build:gradle-api:8.13.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
}

gradlePlugin {
    plugins {
        create("obfuscation") {
            id = "cn.xcnya.obfuscation"
            implementationClass = "cn.xcnya.obfuscation.ObfuscationPlugin"
            displayName = "ZKM Obfuscation Orchestrator"
            description = "Insert Zelix KlassMaster (string encryption + control flow obfuscation) before R8"
        }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

publishing {}
