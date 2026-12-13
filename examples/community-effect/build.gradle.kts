import java.util.zip.ZipFile

plugins {
    java
    id("dev.architectury.loom-no-remap")
}

dependencies {
    add("minecraft", "com.mojang:minecraft:${rootProject.property("minecraft_version")}")
    compileOnly("net.fabricmc:fabric-loader:${rootProject.property("fabric_loader_version")}")
    compileOnly("net.fabricmc.fabric-api:fabric-api:${rootProject.property("fabric_api_version")}")
    compileOnly(project(":common"))
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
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
                "fabric.mod.json",
                "examplemod/ExampleMod.class",
                "examplemod/ExampleEffects.class",
                "assets/examplemod/shaders/shandy/post/contrast.vsh",
                "assets/examplemod/shaders/shandy/post/contrast.fsh"
            )
            val missing = requiredEntries.filter { zip.getEntry(it) == null }
            check(missing.isEmpty()) {
                "Consumer mod JAR is missing required entries: $missing"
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
