package cn.xcnya.obfuscation

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

abstract class ObfuscationExtension {
    abstract val enabled: Property<Boolean>
    abstract val buildTypes: ListProperty<String>
    abstract val zkmJar: RegularFileProperty
    abstract val scriptTemplate: RegularFileProperty
    abstract val encryptStrings: Property<Boolean>
    abstract val flowObfuscation: Property<Boolean>
    abstract val renameInZkm: Property<Boolean>
    abstract val javaExecutable: Property<String>
}
