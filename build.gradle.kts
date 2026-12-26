import java.util.zip.ZipFile

plugins {
    java
}

group = "local.blockintegrations"
version = "2.58.0-26.2"

val vystormCoreJar = providers.gradleProperty("vystormCoreJar")
    .orElse("libs/Vystorm_Core.jar")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly(files(vystormCoreJar))
    testImplementation("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    testImplementation(files(vystormCoreJar))
    testImplementation(platform("org.junit:junit-bom:6.0.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.mockito:mockito-core:5.20.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

sourceSets {
    main {
        java.setSrcDirs(listOf("src"))
        resources {
            setSrcDirs(listOf("."))
            include("plugin.yml", "config.yml", "xp-burner-values.yml", "setup.yml", "tutorial.yml", "tutorial_*.yml", "tutorial/*.gif", "tutorial/key/*.gif", "lang/*.yml", "LICENSE")
        }
    }
    test {
        java.setSrcDirs(listOf("tests"))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 21
}

tasks.test {
    useJUnitPlatform()
}

// Writes tutorial/*.gif from the code's build data (GuidePictures); GuidePicturesTest checks the checked-in files.
// Optional: -PpicturePreviews=<folder> also writes every frame as PNG.
tasks.register<JavaExec>("guidePictures") {
    description = "Draws the tutorial build pictures (tutorial/*.gif)."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "local.blockintegrations.GuidePicturesGenerator"
    args = listOfNotNull(projectDir.path, providers.gradleProperty("picturePreviews").orNull)
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") { expand("version" to project.version) }
}

tasks.jar {
    archiveFileName = "BlockIntegrations-${project.version}.jar"
}

val integration by sourceSets.creating {
    java.srcDir("integration/src")
    resources.srcDir("integration/resources")
    compileClasspath += sourceSets.main.get().output + configurations.compileClasspath.get()
}

tasks.register<Jar>("integrationJar") {
    dependsOn(tasks.named(integration.classesTaskName))
    from(integration.output)
    archiveFileName = "BlockIntegrationsPortabilityAcceptance.jar"
}


tasks.compileJava {
    doFirst {
        require(file(vystormCoreJar.get()).isFile) { "Vystorm Core jar (0.65.0+) missing: put it at libs/Vystorm_Core.jar or pass -PvystormCoreJar=/path/to/Vystorm_Core.jar" }
    }
}

val paper1206Libraries = providers.gradleProperty("paper1206Libraries")
    .orElse((System.getProperty("user.home") + "/source/tools/smoke-1206/libraries"))
val compat1206 by tasks.registering(JavaCompile::class) {
    description = "Compiles main sources against the offline Paper 1.20.6 libraries."
    source = sourceSets.main.get().java
    classpath = files(fileTree(paper1206Libraries.get()) { include("**/*.jar") }, vystormCoreJar)
    destinationDirectory = layout.buildDirectory.dir("classes/compat1206")
    javaCompiler = javaToolchains.compilerFor { languageVersion = JavaLanguageVersion.of(25) }
    options.release = 21
}
tasks.check { dependsOn(compat1206) }
val modern by sourceSets.creating {
    java.setSrcDirs(listOf("modern"))
    compileClasspath += sourceSets.main.get().output + configurations.compileClasspath.get()
}
sourceSets.test { compileClasspath += modern.output; runtimeClasspath += modern.output }
tasks.jar { from(modern.output) }

val test1206 by tasks.registering(Test::class) {
    description = "Runs compatibility selection and linkage tests with the real 1.20.6 API."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(fileTree(paper1206Libraries.get()) { include("**/*.jar") }) +
        sourceSets.test.get().runtimeClasspath.filter { !it.name.startsWith("paper-api-") && !it.name.startsWith("adventure-") }
    useJUnitPlatform()
    include("**/CompatibilityTest.class")
    systemProperty("compat1206", "true")
}
tasks.check { dependsOn(test1206) }

// Bootstrap only the item registries, using exactly the library versions in the distribution.
val purpur263Home = file(providers.gradleProperty("purpur263Home")
    .getOrElse(System.getProperty("user.home") + "/source/tools/smoke-263"))
val checkBurnerValues263 by tasks.registering(JavaExec::class) {
    dependsOn(tasks.testClasses)
    mainClass = "local.blockintegrations.XpBurnerRegistryCheck"
    systemProperty("terminal.jline", "false")
    val scratch = layout.buildDirectory.dir("registry-check")
    workingDir(scratch)
    doFirst {
        scratch.get().asFile.mkdirs()
        val libraries = ZipFile(purpur263Home.resolve("server.jar")).use { jar ->
            jar.getInputStream(jar.getEntry("META-INF/libraries.list")).bufferedReader().useLines { lines ->
                lines.map { purpur263Home.resolve("libraries/" + it.substringAfterLast('\t')) }.toList()
            }
        }
        classpath = files(purpur263Home.resolve("versions/26.3/purpur-26.3.jar"), libraries,
            sourceSets.test.get().output, sourceSets.main.get().output)
    }
}
if (purpur263Home.resolve("server.jar").isFile) tasks.check { dependsOn(checkBurnerValues263) }

// compat1206 compiles the sources again, so it cannot see that the released classes call InventoryView, Art, Biome ... in
// the way of the newer API (class or interface). This reads the calls out of the jar itself.
val apiKinds1206 by tasks.registering(Exec::class) {
    group = "verification"
    description = "Fails when the jar contains calls that end in an IncompatibleClassChangeError on Paper 1.20.6."
    dependsOn(tasks.jar)
    commandLine(javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }.get().executablePath.asFile.path,
        file("gradle/ApiKindCheck.java").path, tasks.jar.get().archiveFile.get().asFile.path,
        providers.gradleProperty("paper1206Libraries").getOrElse(System.getProperty("user.home") + "/source/tools/smoke-1206/libraries"))
}
tasks.check { dependsOn(apiKinds1206) }
