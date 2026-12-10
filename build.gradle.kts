plugins {
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

repositories {
    mavenCentral()
}

dependencies {
    // 服务端只允许这两个第三方依赖（AGENTS 编码规范：依赖白名单）
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.xerial:sqlite-jdbc:3.46.1.3")

    testImplementation("junit:junit:4.13.2")
}

application {
    mainClass.set("edu.hitsz.aircraftwar.server.ServerMain")
    // 控制台/日志统一 UTF-8：Windows 下配合 start-server.bat 的 chcp 65001，
    // 避免中文日志与房间名按系统代码页输出成乱码。
    applicationDefaultJvmArgs = listOf(
        "-Dfile.encoding=UTF-8",
        "-Dstdout.encoding=UTF-8",
        "-Dstderr.encoding=UTF-8",
    )
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

// installDist 的启动脚本可直接拷到云服务器运行；jar 指定 Main-Class 便于 java -jar
tasks.jar {
    manifest {
        attributes["Main-Class"] = "edu.hitsz.aircraftwar.server.ServerMain"
    }
}
