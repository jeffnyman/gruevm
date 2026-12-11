plugins {
    id("gruevm.java-conventions")
    `java-library`
    `java-test-fixtures`
}

dependencies {
    api(project(":core"))
}

// Tests that read real story files find them in the entharion reference
// repository beside this one, and skip themselves when it isn't there.
val entharion = layout.projectDirectory.dir("../../entharion").asFile.absolutePath

tasks.test {
    systemProperty("gruevm.entharion", entharion)
}
