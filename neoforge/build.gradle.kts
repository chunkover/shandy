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

    runs {
        create("client") {
            client()
            gameDirectory = project.layout.projectDirectory.dir("runs/client")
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
    val modLicense = rootProject.property("mod_license").toString()
    inputs.property("mod_version", project.version)
    inputs.property("mod_license", modLicense)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(
            "mod_version" to project.version,
            "mod_license" to modLicense
        )
    }
}

val communityEffectExampleJar = project(":community-effect-neoforge-example").tasks.named<Jar>("jar")
val stageCommunityEffectExampleForClient by tasks.registering(Copy::class) {
    dependsOn(communityEffectExampleJar)
    from(communityEffectExampleJar.flatMap { it.archiveFile })
    into(layout.projectDirectory.dir("runs/client/mods"))
}

tasks.named("runClient") {
    dependsOn(stageCommunityEffectExampleForClient)
}
