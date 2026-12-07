import java.time.Instant
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlinSerialization)
}

group = "com.frankegan.recipe_box"
version = "1.0.0"
application {
    mainClass = "com.frankegan.recipe_box.ApplicationKt"
}

dependencies {
    api(project(":core"))
    implementation(libs.logback)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    implementation(libs.ktor.serverContentNegotiation)
    implementation(libs.ktor.serverAuth)
    implementation(libs.ktor.serverStatusPages)
    implementation(libs.ktor.serverCallLogging)
    implementation(libs.ktor.serverCompression)
    implementation(libs.ktor.serverSse)
    implementation(libs.ktor.serverRateLimit)
    implementation(libs.ktor.serverBodyLimit)
    implementation(libs.ktor.serverConditionalHeaders)
    implementation(libs.ktor.serializationJson)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.javaTime)
    implementation(libs.exposed.json)
    implementation(libs.postgresql)
    implementation(libs.hikari)
    implementation(libs.webauthn)
    implementation(libs.ktor.clientCio)
    implementation(libs.ktor.clientContentNegotiation)
    implementation(libs.jsoup)
    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.embeddedPostgres)
}

// The web app is served by this server, so it ships in the same image and needs no CORS.
// Its production build is copied into the server's resources under web/.
tasks.named<ProcessResources>("processResources") {
    dependsOn(":app:webApp:wasmJsBrowserDistribution")
    from(rootProject.layout.projectDirectory.dir("app/webApp/build/dist/wasmJs/productionExecutable")) {
        into("web")
        exclude("**/*.map", "**/*.LICENSE.txt")
    }
}

// The server image (Jib, via the Ktor plugin): `./gradlew :server:buildImage` writes build/jib-image.tar.
ktor {
    docker {
        jreVersion.set(JavaVersion.VERSION_21)
        localImageName.set("recipe-box-server")
        imageTag.set(providers.environmentVariable("IMAGE_TAG").orElse("local"))
    }
}

// Jib dates every file 1970 by default. The server sends that as Last-Modified, so a browser
// asking "changed since 1970?" would hear no, forever, and keep an old index.html. Date the
// files with the build instead, so each deploy counts as a change.
jib {
    container {
        filesModificationTime.set(Instant.now().toString())
    }
}
