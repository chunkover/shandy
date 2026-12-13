plugins {
    java
}

dependencies {
    compileOnly(project(":common"))
    compileOnly("net.fabricmc:fabric-loader:${rootProject.property("fabric_loader_version")}")
    compileOnly("net.fabricmc.fabric-api:fabric-api:${rootProject.property("fabric_api_version")}")
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
}
