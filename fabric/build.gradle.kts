plugins {
    java
}

architectury {
    platformSetupLoomIde()
    fabric()
}

dependencies {
    add("minecraft", "com.mojang:minecraft:${rootProject.property("minecraft_version")}")
    add("modImplementation", "net.fabricmc:fabric-loader:${rootProject.property("fabric_loader_version")}")
    add("modImplementation", "net.fabricmc.fabric-api:fabric-api:${rootProject.property("fabric_api_version")}")
    implementation(project(":common"))
}

val commonMain = project(":common").extensions
    .getByType<SourceSetContainer>()
    .named("main")

tasks.named<Jar>("jar") {
    from(commonMain.get().output)
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
}
