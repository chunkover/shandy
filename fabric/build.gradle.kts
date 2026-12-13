plugins {
    java
    id("dev.architectury.loom-no-remap")
    id("architectury-plugin")
}

architectury {
    platformSetupLoomIde()
    fabric()
}

dependencies {
    add("minecraft", "com.mojang:minecraft:${rootProject.property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${rootProject.property("fabric_loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${rootProject.property("fabric_api_version")}")
    implementation(project(":common"))
}

val commonMain = project(":common").extensions
    .getByType<SourceSetContainer>()
    .named("main")

tasks.named<Jar>("jar") {
    from(commonMain.get().output)
}

tasks.processResources {
    val modLicense = rootProject.property("mod_license").toString()
    inputs.property("version", project.version)
    inputs.property("mod_license", modLicense)
    filesMatching("fabric.mod.json") {
        expand(
            "version" to project.version,
            "mod_license" to modLicense
        )
    }
}
