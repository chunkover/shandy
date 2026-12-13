pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        maven("https://maven.architectury.dev/")
        maven("https://maven.neoforged.net/releases/")
        gradlePluginPortal()
    }
}

rootProject.name = "shandy"

include("common", "fabric", "neoforge", "community-effect-example", "community-effect-neoforge-example")
project(":community-effect-example").projectDir = file("examples/community-effect")
project(":community-effect-neoforge-example").projectDir = file("examples/community-effect-neoforge")
