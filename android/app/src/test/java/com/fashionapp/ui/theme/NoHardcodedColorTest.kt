package com.fashionapp.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** FR-41: screen code under ui/ (theme excluded) uses WearonColors tokens, never Color(0x…) literals. */
class NoHardcodedColorTest {

    @Test
    fun `screen code has no Color hex literals`() {
        val uiDir = listOf(
            File("src/main/java/com/fashionapp/ui"),
            File("app/src/main/java/com/fashionapp/ui")
        ).firstOrNull { it.isDirectory }
        assertTrue("ui source directory not found from ${File(".").absolutePath}", uiDir != null)

        val files = uiDir!!.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filterNot { it.invariantSeparatorsPath.contains("/ui/theme/") }
            .toList()
        assertTrue("no screen files scanned", files.size > 10)

        val offenders = files.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (HEX_COLOR.containsMatchIn(line)) "${file.name}:${index + 1}: ${line.trim()}" else null
            }
        }
        assertTrue("hardcoded colors:\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }

    private companion object {
        val HEX_COLOR = Regex("""Color\(\s*0x[0-9A-Fa-f]+""")
    }
}
