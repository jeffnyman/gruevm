plugins {
    id("gruevm.java-conventions")
    `java-library`
}

dependencies {
    api(project(":zmachine"))
    testImplementation(testFixtures(project(":zmachine")))
}

// The acceptance scripts are Rezrov's, played in place from the rezrov
// repository beside this one, with their games in its entharion checkout.
// The suite skips itself when they aren't there, as in CI.
val acceptance = layout.projectDirectory.dir("../../rezrov/acceptance").asFile.absolutePath

tasks.test {
    systemProperty("gruevm.acceptance", acceptance)
}
