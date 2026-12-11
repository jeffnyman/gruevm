plugins {
    id("gruevm.java-conventions")
    `java-library`
    `java-test-fixtures`
}

dependencies {
    api(project(":core"))
}
