plugins {
    `java-library`
    id("net.neoforged.moddev")
}

neoForge {
    version = rootProject.property("neoforge_version").toString()

    mods {
        register("shandy") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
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
