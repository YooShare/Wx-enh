plugins { java }

repositories { mavenCentral() }

dependencies {
    runtimeOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.4.20")
    runtimeOnly("org.jetbrains.kotlin:kotlin-stdlib:2.4.20")
    runtimeOnly("com.squareup.okhttp3:okhttp:4.12.0")
    runtimeOnly("com.squareup.okio:okio-jvm:3.6.0")
    runtimeOnly("junit:junit:4.13.2")
    runtimeOnly("org.json:json:20240303")
}

tasks.register("prepareOfflineTests") {
    inputs.files(configurations.runtimeClasspath)
    doLast { check(inputs.files.files.isNotEmpty()) }
}
