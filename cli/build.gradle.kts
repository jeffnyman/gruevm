plugins {
    id("gruevm.java-conventions")
    application
}

dependencies {
    implementation(project(":accept"))
    testImplementation(testFixtures(project(":zmachine")))
}

application {
    applicationName = "gruevm"
    mainClass = "io.github.jeffnyman.gruevm.cli.Main"
}
