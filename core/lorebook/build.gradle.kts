plugins {
    kotlin("jvm")
    // 公开 API 里出现 `BookOverride`（:core:model），要用 api 传播给上层
    `java-library`
}

kotlin {
    explicitApi()
}

dependencies {
    // api：`WorldInfoInputs.sessionBookOverrides` 的键值类型来自 :core:model
    api(project(":core:model"))

    testImplementation(kotlin("test-junit5"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.4")
}

tasks.test {
    useJUnitPlatform()
    // 夹具在仓库根的 fixtures/，从模块目录往上两跳
    systemProperty("repo.root", rootProject.projectDir.absolutePath)
    testLogging {
        events("passed", "failed", "skipped")
    }
}
