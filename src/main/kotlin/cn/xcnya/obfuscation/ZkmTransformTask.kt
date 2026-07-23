package cn.xcnya.obfuscation

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject

abstract class ZkmTransformTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val inputJars: ListProperty<RegularFile>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val inputDirs: ListProperty<Directory>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val bootClasspath: ListProperty<RegularFile>

    @get:Classpath
    abstract val dependencyClasspath: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val zkmJar: RegularFileProperty

    @get:[InputFile Optional]
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scriptTemplate: RegularFileProperty

    @get:Input abstract val encryptStrings: Property<Boolean>
    @get:Input abstract val flowObfuscation: Property<Boolean>
    @get:Input abstract val renameInZkm: Property<Boolean>
    @get:Input abstract val javaExecutable: Property<String>

    @get:OutputFile abstract val outputJar: RegularFileProperty

    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun run() {
        val work = temporaryDir
        val mergedJar = File(work, "merged-in.jar")
        val scriptFile = File(work, "generated.zkm")
        val out = outputJar.get().asFile
        out.parentFile?.mkdirs()
        out.delete() // saveAll 不覆盖历史残留时会出错，先清掉

        mergeInputs(mergedJar)
        val javaBase = extractJavaBase(work)
        scriptFile.writeText(renderScript(mergedJar, out, listOfNotNull(javaBase)))

        val result = exec.exec {
            executable = javaExecutable.get()
            args("-jar", zkmJar.get().asFile.absolutePath, scriptFile.absolutePath)
            workingDir = work
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0 || !out.exists()) {
            throw RuntimeException(
                "ZKM Failed (Exit code ${result.exitValue}, Output exist?=${out.exists()})\n" +
                    "Script: ${scriptFile.absolutePath}\nLog: ${File(work, "ZKM_log.txt").absolutePath}\n" +
                    "Command: java -jar \"${zkmJar.get().asFile}\" \"${scriptFile.absolutePath}\""
            )
        }
    }

    private fun File.zkmPath() = absolutePath.replace('\\', '/')

    private fun extractJavaBase(work: File): File? {
        val outJar = File(work, "jdk-java.base.jar")
        val jmod = File(System.getProperty("java.home"), "jmods/java.base.jmod")
        if (jmod.exists()) {
            ZipFile(jmod).use { zf ->
                ZipOutputStream(outJar.outputStream().buffered()).use { zos ->
                    val entries = zf.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (e.isDirectory || !e.name.startsWith("classes/") || !e.name.endsWith(".class")) continue
                        zos.putNextEntry(ZipEntry(e.name.removePrefix("classes/")))
                        zf.getInputStream(e).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            return outJar
        }

        return try {
            val fs = try {
                java.nio.file.FileSystems.getFileSystem(java.net.URI.create("jrt:/"))
            } catch (_: java.nio.file.FileSystemNotFoundException) {
                java.nio.file.FileSystems.newFileSystem(java.net.URI.create("jrt:/"), emptyMap<String, Any>())
            }
            val base = fs.getPath("/modules/java.base")
            ZipOutputStream(outJar.outputStream().buffered()).use { zos ->
                java.nio.file.Files.walk(base).use { stream ->
                    stream.filter { it.toString().endsWith(".class") }.forEach { p ->
                        val rel = base.relativize(p).toString().replace('\\', '/')
                        zos.putNextEntry(ZipEntry(rel))
                        java.nio.file.Files.newInputStream(p).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            logger.lifecycle("[ZKM Plugin] jmods missing; extracted java.base from jrt:/ (runtime=${System.getProperty("java.home")})")
            outJar
        } catch (t: Throwable) {
            logger.warn("[ZKM Plugin] Neither jmods/java.base.jmod exists nor is jrt:/ readable; skipping java.base as a fallback:${t.message}")
            null
        }
    }

    private fun renderScript(input: File, out: File, extraClasspath: List<File>): String {
        val template = scriptTemplate.orNull?.asFile?.readText()
            ?: javaClass.getResource("/template.zkm")!!.readText()

        val cpFiles = bootClasspath.get().map { it.asFile } + dependencyClasspath.files + extraClasspath
        val classpathStmt = cpFiles
            .takeIf { it.isNotEmpty() }
            ?.joinToString(separator = "\n          ") { "\"${it.zkmPath()}\"" }
            ?.let { "classpath   $it;" }
            ?: ""

        val excludeStmt = if (renameInZkm.get()) "" else
            "exclude *.^*^ and\n        *.^*^ *(*) and\n        *.^*^ *;"

        val options = buildList {
            add("obfuscateFlow=" + if (flowObfuscation.get()) "aggressive" else "none")
            add("encryptStringLiterals=" + if (encryptStrings.get()) "enhanced" else "none")
            add("encryptIntegerConstants=none")
            add("exceptionObfuscation=none")
            add("obfuscateReferences=none")
            add("lineNumbers=keep")
            add("localVariables=keep")
        }.joinToString(separator = "\n          ")

        return template
            .replace("@CLASSPATH_STMT@", classpathStmt)
            .replace("@INPUT@", "\"${input.zkmPath()}\"")
            .replace("@EXCLUDE@", excludeStmt)
            .replace("@OBFUSCATE_OPTIONS@", options)
            .replace("@OUTPUT@", "\"${out.zkmPath()}\"")
    }

    private fun mergeInputs(target: File) {
        val seen = HashSet<String>()
        ZipOutputStream(target.outputStream().buffered()).use { zos ->
            inputJars.get().forEach { rf ->
                val jar = rf.asFile
                if (!jar.exists()) return@forEach
                ZipFile(jar).use { zf ->
                    val entries = zf.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (e.isDirectory || !seen.add(e.name)) continue
                        zos.putNextEntry(ZipEntry(e.name))
                        zf.getInputStream(e).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            inputDirs.get().forEach { d ->
                val root = d.asFile
                if (!root.exists()) return@forEach
                root.walkTopDown().filter { it.isFile }.forEach fileLoop@{ f ->
                    val name = root.toPath().relativize(f.toPath()).toString().replace('\\', '/')
                    if (!seen.add(name)) return@fileLoop
                    zos.putNextEntry(ZipEntry(name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }
}
