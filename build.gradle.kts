import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Jar
import java.io.File
import java.security.MessageDigest

plugins {
	id("net.fabricmc.fabric-loom")
	`maven-publish`
}

dependencies {
	minecraft("com.mojang:minecraft:${providers.gradleProperty("minecraft_version").get()}")
	implementation("net.fabricmc:fabric-loader:${providers.gradleProperty("loader_version").get()}")

	implementation("net.fabricmc.fabric-api:fabric-api:${providers.gradleProperty("fabric_api_version").get()}")

	// Pure-Java MP3 decoding for the cinematic menu soundtrack.
	implementation("javazoom:jlayer:1.0.1")
	include("javazoom:jlayer:1.0.1")
}

tasks.processResources {
	val version = version
	inputs.property("version", version)
	val commit = providers.exec {
		commandLine("git", "rev-parse", "HEAD")
	}.standardOutput.asText.get().trim()
	inputs.property("commit", commit)

	filesMatching("fabric.mod.json") {
		expand("version" to version)
	}
	filesMatching("saturnclient-beta.properties") {
		expand("commit" to commit)
	}
}

tasks.withType<JavaCompile>().configureEach {
	options.release = 25
}

java {
	withSourcesJar()

	sourceCompatibility = JavaVersion.VERSION_25
	targetCompatibility = JavaVersion.VERSION_25
}

tasks.jar {
	archiveFileName.set("Saturn ${project.version}.jar")

	val projectName = project.name
	inputs.property("projectName", projectName)

	from("LICENSE") {
		rename { "${it}_$projectName" }
	}
}

publishing {
	publications {
		register<MavenPublication>("mavenJava") {
			from(components["java"])
		}
	}
}

// Beta release hygiene: source and binary jars get SHA-256 sums for issue reports and release notes.
abstract class JarChecksumsTask : org.gradle.api.DefaultTask() {
	@get:InputFiles
	abstract val jars: ConfigurableFileCollection

	@get:OutputDirectory
	abstract val outputDirectory: DirectoryProperty

	@TaskAction
	fun generate() {
		val directory = outputDirectory.get().asFile
		directory.mkdirs()
		val sums = mutableListOf<String>()
		for (file in jars.files) {
			if (!file.isFile) continue
			val digest = MessageDigest.getInstance("SHA-256")
			file.inputStream().use { input ->
				val buffer = ByteArray(8192)
				while (true) {
					val read = input.read(buffer)
					if (read < 0) break
					digest.update(buffer, 0, read)
				}
			}
			val checksum = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
			val line = "$checksum  ${file.name}"
			println(line)
			sums.add(line)
			File(directory, "${file.name}.sha256").writeText("$line\n")
		}
		if (sums.isNotEmpty()) File(directory, "SHA256SUMS.txt").writeText(sums.joinToString("\n", postfix = "\n"))
	}
}

tasks.register<JarChecksumsTask>("jarChecksums") {
	group = "verification"
	description = "Print and write SHA-256 checksums for the built Saturn Client jars."
	jars.from(
		tasks.named<Jar>("jar").flatMap(Jar::getArchiveFile),
		tasks.named<Jar>("sourcesJar").flatMap(Jar::getArchiveFile)
	)
	outputDirectory.set(layout.buildDirectory.dir("checksums"))
}
