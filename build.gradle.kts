import com.diffplug.gradle.spotless.SpotlessExtension
import com.github.gradle.node.npm.task.NpmTask
import com.github.gradle.node.npm.task.NpxTask

plugins {
    base
    id("com.github.node-gradle.node") version "7.1.0"
    id("com.diffplug.spotless") version "8.10.4" apply false
}

node {
    version = "24.22.3"
    download = true
}

val markdownLint = tasks.register<NpxTask>("markdownLint") {
    group = "verification"
    description = "Checks Markdown formatting."
    command = "markdownlint-cli2@0.24.2"
    environment.put("npm_config_yes", "true")
}

allprojects {
    group = "br.dev.lucas"
}

subprojects {
    apply(plugin = "java")
    apply(plugin = "com.diffplug.spotless")

    repositories {
        mavenCentral()
    }

    dependencies {
        add("testImplementation", platform("org.junit:junit-bom:6.1.3"))
        add("testImplementation", "org.junit.jupiter:junit-jupiter")
        add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(25)
        }
    }

    extensions.configure<SpotlessExtension> {
        java {
            palantirJavaFormat("2.102.0")
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}

tasks.check {
    dependsOn(markdownLint)
    dependsOn(subprojects.map { it.tasks.named("check") })
}

val frontendInstall = tasks.register<NpmTask>("frontendInstall") {
    workingDir.set(file("frontend"))
    args.set(listOf("ci", "--no-audit", "--no-fund"))
    inputs.files("frontend/package.json", "frontend/package-lock.json")
    outputs.file("frontend/node_modules/.package-lock.json")
}

val frontendGenerate = tasks.register<NpmTask>("frontendGenerate") {
    dependsOn(frontendInstall, ":backend:generateOpenApiDocs")
    workingDir.set(file("frontend"))
    args.set(listOf("run", "generate"))
    inputs.file("backend/build/openapi.json")
    inputs.file("frontend/package-lock.json")
    outputs.file("frontend/src/api/generated/schema.d.ts")
}

tasks.register<NpmTask>("frontendDev") {
    description = "Starts Vite with hot reload."
    dependsOn(frontendGenerate)
    workingDir.set(file("frontend"))
    args.set(listOf("run", "dev"))
}

val frontendBuild = tasks.register<NpmTask>("frontendBuild") {
    dependsOn(frontendGenerate)
    workingDir.set(file("frontend"))
    args.set(listOf("run", "build"))
    inputs.files(fileTree("frontend") {
        exclude("node_modules/**", "dist/**", "coverage/**")
    })
    outputs.dir("frontend/dist")
}

val frontendTest = tasks.register<NpmTask>("frontendTest") {
    dependsOn(frontendGenerate)
    workingDir.set(file("frontend"))
    args.set(listOf("test"))
}

tasks.register<NpmTask>("frontendE2eTest") {
    description = "Runs Playwright tests against the running application."
    dependsOn(frontendInstall)
    workingDir.set(file("frontend"))
    args.set(listOf("run", "test:e2e"))
}

tasks.check {
    dependsOn(frontendTest, frontendBuild)
}
