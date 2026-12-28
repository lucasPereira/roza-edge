plugins {
    id("org.springframework.boot") version "4.2.1"
}

dependencies {
    implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))
    implementation(project(":engine"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:3.3.1")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
}

tasks.bootRun {
    dependsOn(":frontendBuild")
    workingDir = rootProject.projectDir
    systemProperty("spring.web.resources.static-locations", "file:./frontend/dist/")
}

tasks.register<Test>("generateOpenApiDocs") {
    description = "Exports the Springdoc API contract from a temporary local server."
    group = "documentation"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter.includeTestsMatching("*.OpenApiTest")
    val contract = layout.buildDirectory.file("openapi.json")
    outputs.file(contract)
    systemProperty("roza.contract", contract.get().asFile.absolutePath)
}

tasks.bootJar {
    archiveFileName.set("roza-edge.jar")
    dependsOn(":frontendBuild")
    from(rootProject.file("frontend/dist")) {
        into("BOOT-INF/classes/static")
    }
}
