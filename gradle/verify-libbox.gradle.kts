// Integrity check for the native engine AAR. Applied from app/build.gradle.kts.
import java.security.MessageDigest

fun verifyLibbox(requirePin: Boolean) {
    val aar = file("libs/libbox.aar")
    val pinFile = file("libbox.sha256")
    if (!aar.isFile) throw GradleException("Missing ${aar.path}. See docs/release/BUILD_AND_RELEASE.md")

    val digest = MessageDigest.getInstance("SHA-256")
    aar.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }

    val pins = if (pinFile.isFile) {
        pinFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    } else emptyList()

    if (pins.isEmpty()) {
        val message = "libbox.aar is NOT pinned. Actual SHA-256: $actual (record it in app/libbox.sha256)"
        if (requirePin) throw GradleException(message)
        logger.warn("WARNING: $message")
        return
    }
    val expected = pins.singleOrNull()?.lowercase()
    if (expected == null || !expected.matches(Regex("[0-9a-f]{64}"))) {
        throw GradleException("app/libbox.sha256 must contain exactly one 64-character hex digest")
    }
    if (expected != actual) throw GradleException("libbox.aar checksum mismatch: expected $expected, got $actual")
    logger.lifecycle("libbox.aar SHA-256 verified")
}

tasks.register("verifyLibboxDebug") { doLast { verifyLibbox(requirePin = false) } }
tasks.register("verifyLibboxRelease") { doLast { verifyLibbox(requirePin = true) } }
tasks.matching { it.name == "preDebugBuild" }.configureEach { dependsOn("verifyLibboxDebug") }
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn("verifyLibboxRelease") }
