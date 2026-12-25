package net.ryuya_dev.profiletools

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class ProfilesShellTest {
    @Test
    fun androidUserReportsAndRecoverySnapshots() {
        assumeTrue(File("/bin/sh").canExecute())
        val app = if (File("src/main/assets/profiles.sh").exists()) File(".") else File("app")
        val process = ProcessBuilder("/bin/sh", "src/test/sh/profiles-test.sh", "src/main/assets/profiles.sh")
            .directory(app).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.waitFor())
    }
}
