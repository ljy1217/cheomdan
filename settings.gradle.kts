pluginManagement {
    // Kotlin 2.4 class files require D8/R8 >= 9.1.29.
    buildscript {
        repositories {
            google()
            mavenCentral()

        }
        dependencies {
            val verifiedJar = System.getenv("CHEOMDAN_R8_JAR")
                ?: error("Set CHEOMDAN_R8_JAR to the verified official R8 9.1.29 JAR; see README.md.")
            val jar = file(verifiedJar)
            require(jar.isFile) { "Verified R8 JAR not found." }
            val sha = java.security.MessageDigest.getInstance("SHA-256")
            jar.inputStream().use { stream ->
                val buffer = ByteArray(65536)
                while (true) { val n = stream.read(buffer); if (n < 0) break; sha.update(buffer, 0, n) }
            }
            require(sha.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } ==
                "9a7d1e9e4c2d3ee05482b9695df5f4d8f92c22ebb74603d6be4eab0505467f1a") { "R8 JAR checksum mismatch." }
            classpath(files(jar))
        }
    }
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "CheomdanAi"
include(":app")
