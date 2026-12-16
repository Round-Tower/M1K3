package app.m1k3.ai.assistant.privacy

import app.m1k3.ai.assistant.ai.download.PhoneDownloadConsent
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertTrue
import org.w3c.dom.Element

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: #956's second review pass. Backups stay on (Kev, 2026-12-06), but the chat database
 * is encrypted with a passphrase whose own key lives in this phone's Keystore and never travels:
 * a restored copy cannot be opened, and a restored key file fails the app's first open. So those
 * two stay out of every kind of backup, and M1K3 Home's file does too (ADR 0009).
 * Confidence: 0.7 (the rules are pinned here; a real restore onto a second phone is not run).
 */
class BackupRulesTest {
    private val xml = File("src/androidMain/res/xml")

    private fun excluded(
        file: String,
        section: String?,
    ): Set<String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(xml, file)).documentElement
        val within = if (section == null) root else root.getElementsByTagName(section).item(0) as Element
        val rules = within.getElementsByTagName("exclude")
        return (0 until rules.length).map { rules.item(it) as Element }.map { "${it.getAttribute("domain")}:${it.getAttribute("path")}" }.toSet()
    }

    private val mustStay =
        setOf(
            // The senses' switches, pins and counts.
            "sharedpref:m1k3_home.xml",
            // The encrypted chat database, and the file that holds its wrapped passphrase.
            "database:.",
            "sharedpref:ma_secure_prefs.xml",
            // The downloads accepted on this phone and not yet landed: a restored phone asks again.
            "sharedpref:${PhoneDownloadConsent.FILE}.xml",
        )

    @Test
    fun `an old-style backup leaves out what cannot or must not travel`() {
        assertTrue(excluded("backup_rules.xml", null).containsAll(mustStay), "backup_rules.xml: ${excluded("backup_rules.xml", null)}")
    }

    @Test
    fun `a cloud backup and a phone-to-phone transfer leave out the same things`() {
        for (section in listOf("cloud-backup", "device-transfer")) {
            val got = excluded("data_extraction_rules.xml", section)
            assertTrue(got.containsAll(mustStay), "$section: $got")
        }
    }

    // Auto Backup has a size cap (25 MB when this was written, recalled not re-read); 4.6 GB of
    // models under files/models would stop the settings travelling at all.
    @Test
    fun `the model files stay out of a cloud backup, so the settings fit`() {
        assertTrue("file:models" in excluded("backup_rules.xml", null))
        assertTrue("file:models" in excluded("data_extraction_rules.xml", "cloud-backup"))
    }
}
