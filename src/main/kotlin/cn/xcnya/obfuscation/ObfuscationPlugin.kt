package cn.xcnya.obfuscation

import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ScopedArtifacts
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.attributes.Attribute
import org.gradle.kotlin.dsl.register

class ObfuscationPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        val ext = project.extensions.create("obfuscation", ObfuscationExtension::class.java).apply {
            enabled.convention(true)
            buildTypes.convention(listOf("release"))
            encryptStrings.convention(true)
            flowObfuscation.convention(true)
            renameInZkm.convention(false)
            javaExecutable.convention("java")
        }

        val androidComponents =
            project.extensions.findByType(ApplicationAndroidComponentsExtension::class.java)
                ?: error("cn.xcnya.obfuscation must be applied to the com.android.application module")

        androidComponents.onVariants { variant ->
            if (!ext.enabled.get()) return@onVariants
            if (variant.buildType !in ext.buildTypes.get()) return@onVariants

            val artifactType = Attribute.of("artifactType", String::class.java)
            val depClasses = variant.runtimeConfiguration.incoming.artifactView {
                lenient(true)
                attributes.attribute(artifactType, "android-classes-jar")
            }.files

            val cap = variant.name.replaceFirstChar { it.uppercase() }
            val task = project.tasks.register<ZkmTransformTask>("zkmObfuscate$cap") {
                zkmJar.set(ext.zkmJar)
                scriptTemplate.set(ext.scriptTemplate)
                encryptStrings.set(ext.encryptStrings)
                flowObfuscation.set(ext.flowObfuscation)
                renameInZkm.set(ext.renameInZkm)
                javaExecutable.set(ext.javaExecutable)
                bootClasspath.set(androidComponents.sdkComponents.bootClasspath)
                dependencyClasspath.from(depClasses)
            }

            variant.artifacts
                .forScope(ScopedArtifacts.Scope.PROJECT)
                .use(task)
                .toTransform(
                    ScopedArtifact.CLASSES,
                    ZkmTransformTask::inputJars,
                    ZkmTransformTask::inputDirs,
                    ZkmTransformTask::outputJar,
                )
        }
    }
}
