package com.fashionapp.data.datastore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** FR-03: the login token DataStore is excluded from cloud backup and device transfer. */
class BackupRulesTest {

    private val mainDir: File = listOf(File("src/main"), File("app/src/main"))
        .firstOrNull { it.isDirectory }
        ?: error("main source directory not found from ${File(".").absolutePath}")

    /** Path of the token DataStore file relative to the app's files/ directory, read from TokenDataStore.kt. */
    private val tokenStorePath: String by lazy {
        val source = File(mainDir, "java/com/fashionapp/data/datastore/TokenDataStore.kt").readText()
        val name = Regex("""preferencesDataStore\(\s*name\s*=\s*"([^"]+)"""").find(source)
            ?.groupValues?.get(1)
            ?: error("preferencesDataStore name not found in TokenDataStore.kt")
        "datastore/$name.preferences_pb"
    }

    @Test
    fun `token store path matches the auth DataStore`() {
        assertEquals("datastore/auth.preferences_pb", tokenStorePath)
    }

    @Test
    fun `data extraction rules exclude token store from cloud backup`() {
        assertSectionExcludesTokenStore("cloud-backup")
    }

    @Test
    fun `data extraction rules exclude token store from device transfer`() {
        assertSectionExcludesTokenStore("device-transfer")
    }

    @Test
    fun `full backup content excludes token store`() {
        val root = parse("res/xml/backup_rules.xml")
        assertEquals("full-backup-content", root.tagName)
        assertTrue("backup_rules.xml must exclude $tokenStorePath", excludesTokenStore(root))
    }

    @Test
    fun `manifest references both backup rule files`() {
        val app = parse("AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
    }

    private fun assertSectionExcludesTokenStore(section: String) {
        val root = parse("res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", root.tagName)
        val sections = root.getElementsByTagName(section)
        assertEquals("exactly one <$section> expected", 1, sections.length)
        assertTrue("<$section> must exclude $tokenStorePath", excludesTokenStore(sections.item(0) as Element))
    }

    private fun excludesTokenStore(parent: Element): Boolean {
        val excludes = parent.getElementsByTagName("exclude")
        return (0 until excludes.length).map { excludes.item(it) as Element }.any {
            it.getAttribute("domain") == "file" && it.getAttribute("path") == tokenStorePath
        }
    }

    private fun parse(relativePath: String): Element {
        val file = File(mainDir, relativePath)
        assertTrue("$relativePath not found", file.isFile)
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
    }
}
