import java.util.zip.ZipFile

plugins {
    java
    id("net.neoforged.moddev")
}

neoForge {
    version = rootProject.property("neoforge_version").toString()

    mods {
        register("shandy_community_effect_example") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    compileOnly(project(":common"))
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand("version" to project.version)
    }
}

val verifyConsumerModJar by tasks.registering {
    val jarTask = tasks.named<Jar>("jar")
    dependsOn(jarTask)

    doLast {
        val archive = jarTask.get().archiveFile.get().asFile
        ZipFile(archive).use { zip ->
            val requiredEntries = listOf(
                "META-INF/neoforge.mods.toml",
                "examplemod/ExampleMod.class",
                "examplemod/ExampleEffects.class",
                "assets/examplemod/shaders/shandy/post/contrast.vsh",
                "assets/examplemod/shaders/shandy/post/contrast.fsh"
            )
            val missing = requiredEntries.filter { zip.getEntry(it) == null }
            check(missing.isEmpty()) {
                "NeoForge consumer mod JAR is missing required entries: $missing"
            }
            check(zip.getEntry("dev/chunkover/shandy/Shandy.class") == null) {
                "Consumer mod JAR must not bundle Shandy classes; Shandy is a runtime dependency"
            }
        }
    }
}

tasks.named("check") {
    dependsOn(verifyConsumerModJar)
}
