plugins {
    id("gruevm.java-conventions")
    application
}

dependencies {
    implementation(project(":zmachine"))
    testImplementation(testFixtures(project(":zmachine")))
}

application {
    applicationName = "gruevm"
    mainClass = "io.github.jeffnyman.gruevm.cli.Main"
}
