plugins {
    java
}

architectury {
    platformSetupLoomIde()
    neoForge()
}

dependencies {
    add("minecraft", "com.mojang:minecraft:${rootProject.property("minecraft_version")}")
    add("neoForge", "net.neoforged:neoforge:${rootProject.property("neoforge_version")}")
    implementation(project(":common"))
}

val commonMain = project(":common").extensions
    .getByType<SourceSetContainer>()
    .named("main")

tasks.named<Jar>("jar") {
    from(commonMain.get().output)
}

tasks.processResources {
    inputs.property("mod_version", project.version)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand("mod_version" to project.version)
    }
}
