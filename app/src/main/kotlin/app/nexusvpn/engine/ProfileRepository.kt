package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.Fingerprint
import app.nexusvpn.core.config.ImportItem
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.LinkImport
import app.nexusvpn.core.config.MiniJson
import app.nexusvpn.core.config.Resolution
import app.nexusvpn.core.config.SecurityCheck
import app.nexusvpn.core.config.ShareLink
import app.nexusvpn.core.config.SingBoxConfigBuilder
import app.nexusvpn.core.config.SubscriptionSync
import app.nexusvpn.data.db.NexusDatabase
import java.io.File

/** Stored servers. The proxy credentials are encrypted with a Keystore key before they touch the database. */
class ProfileRepository(private val db: NexusDatabase, context: Context) {

    data class Item(
        val id: Long,
        val name: String,
        val protocol: String,
        val host: String,
        val port: Int,
        val favorite: Boolean,
    )

    data class ImportReport(val added: Int, val duplicates: Int, val failed: List<String>)

    private val selectedFile = File(context.noBackupFilesDir, "selected_profile.txt")

    fun list(): List<Item> = db.nexusQueries.selectAllProfiles().executeAsList().map {
        Item(it.id, it.name, it.protocol, it.host, it.port.toInt(), it.favorite != 0L)
    }

    fun selectedId(): Long? =
        if (selectedFile.exists()) selectedFile.readText().trim().toLongOrNull() else null

    fun select(id: Long) {
        selectedFile.writeText(id.toString())
    }

    fun selected(): Item? {
        val id = selectedId() ?: return null
        return list().firstOrNull { it.id == id }
    }

    fun toggleFavorite(id: Long, value: Boolean) {
        db.nexusQueries.setFavorite(if (value) 1L else 0L, id)
    }

    /** The share link (or JSON) of one server. It contains the server's credentials. */
    fun shareText(id: Long): String? {
        val row = db.nexusQueries.selectProfileById(id).executeAsOneOrNull() ?: return null
        val plain = runCatching { SecretBox.decrypt(row.configEncrypted) }.getOrNull() ?: return null
        if (row.protocol == "json") return plain
        val outbound = runCatching { JsonReader.parse(plain) }.getOrNull() as? Map<*, *> ?: return null
        return ShareLink.of(row.name, outbound)
    }

    data class SecuritySummary(val total: Int, val noCertificateCheck: List<String>, val unencrypted: List<String>, val unchecked: Int)

    fun securitySummary(): SecuritySummary {
        val rows = db.nexusQueries.selectAllProfiles().executeAsList()
        val insecure = mutableListOf<String>()
        val plain = mutableListOf<String>()
        var unchecked = 0
        for (row in rows) {
            val outbound = if (row.protocol == "json") null else runCatching {
                JsonReader.parse(SecretBox.decrypt(row.configEncrypted)) as? Map<*, *>
            }.getOrNull()
            if (outbound == null) {
                unchecked++
                continue
            }
            val issues = SecurityCheck.issues(outbound)
            if (SecurityCheck.Issue.NO_CERTIFICATE_CHECK in issues) insecure += row.name
            if (SecurityCheck.Issue.UNENCRYPTED in issues) plain += row.name
        }
        return SecuritySummary(rows.size, insecure, plain, unchecked)
    }

    /** The stored proxy settings of one server, or null for full JSON profiles. */
    fun outbound(id: Long): Map<*, *>? {
        val row = db.nexusQueries.selectProfileById(id).executeAsOneOrNull() ?: return null
        if (row.protocol == "json") return null
        return runCatching { JsonReader.parse(SecretBox.decrypt(row.configEncrypted)) as? Map<*, *> }.getOrNull()
    }

    fun delete(id: Long) {
        val wasSelected = selectedId() == id
        db.nexusQueries.deleteProfile(id)
        if (wasSelected) {
            selectedFile.delete()
            list().firstOrNull()?.let { select(it.id) }
        }
    }

    /** [group] tags every server of this import, so a subscription can later remove exactly its own servers. */
    fun importText(text: String, group: String? = null): ImportReport {
        val t = text.trim()
        if (t.isEmpty()) return ImportReport(0, 0, listOf("Nothing to import"))
        val report = if (t.startsWith("{")) importJson(t, group) else importLinks(t, group)
        if (selectedId() == null) list().firstOrNull()?.let { select(it.id) }
        return report
    }

    private fun importJson(json: String, group: String?): ImportReport {
        val ok = try {
            JsonReader.parse(json) is Map<*, *>
        } catch (e: IllegalArgumentException) {
            false
        }
        if (!ok) return ImportReport(0, 0, listOf("The JSON is not valid"))
        val added = insert("sing-box JSON", "json", "-", 0, json, Fingerprint.sha256(json), group)
        return if (added) ImportReport(1, 0, emptyList()) else ImportReport(0, 1, emptyList())
    }

    private fun importLinks(text: String, group: String?): ImportReport {
        var added = 0
        var duplicates = 0
        val failed = mutableListOf<String>()
        for (item in LinkImport.parseMany(text)) {
            when (item) {
                is ImportItem.Failed -> failed += item.label + " → " + item.message
                is ImportItem.Ok -> {
                    val l = item.link
                    val inserted = insert(
                        l.name ?: l.server, l.protocol, l.server, l.port,
                        MiniJson.write(l.outbound), item.fingerprint, group,
                    )
                    if (inserted) added++ else duplicates++
                }
            }
        }
        return ImportReport(added, duplicates, failed)
    }

    private fun insert(
        name: String, protocol: String, host: String, port: Int, config: String, fingerprint: String, group: String?,
    ): Boolean {
        if (db.nexusQueries.profileIdByFingerprint(fingerprint).executeAsOneOrNull() != null) {
            // Already stored. If it has no owner yet, the subscription adopts it.
            if (group != null) {
                db.nexusQueries.claimProfile(group, fingerprint)
                // Follow the provider when it renames a server.
                db.nexusQueries.renameInGroup(name, fingerprint, group)
            }
            return false
        }
        db.nexusQueries.insertProfile(
            name, protocol, host, port.toLong(), SecretBox.encrypt(config), fingerprint, group, System.currentTimeMillis(),
        )
        return true
    }

    /** Applies a refreshed list to [group]'s saved servers. [others] are the lists of the other subscriptions. */
    fun syncGroup(group: String, incoming: Set<String>, others: Map<String, Set<String>>) {
        val owned = db.nexusQueries.selectByGroup(group).executeAsList()
            .map { SubscriptionSync.Owned(it.id, it.fingerprint, it.favorite != 0L) }
        val selected = selectedId()
        var lostSelection = false
        db.transaction {
            for (action in SubscriptionSync.plan(owned, incoming, others)) {
                when (action) {
                    is SubscriptionSync.Action.Delete -> {
                        db.nexusQueries.deleteProfile(action.id)
                        if (action.id == selected) lostSelection = true
                    }
                    is SubscriptionSync.Action.Transfer -> db.nexusQueries.setGroup(action.group, action.id)
                    is SubscriptionSync.Action.Detach -> db.nexusQueries.setGroup(null, action.id)
                }
            }
        }
        if (lostSelection) {
            selectedFile.delete()
            list().firstOrNull()?.let { select(it.id) }
        }
    }

    /** Removes every server that belongs to [group] and returns how many were removed. */
    fun deleteGroup(group: String, others: Map<String, Set<String>> = emptyMap()): Int {
        db.nexusQueries.selectByGroup(group).executeAsList().forEach { row ->
            others.entries.firstOrNull { row.fingerprint in it.value }?.let { db.nexusQueries.setGroup(it.key, row.id) }
        }
        val ids = db.nexusQueries.selectIdsByGroup(group).executeAsList()
        if (ids.isEmpty()) return 0
        val selected = selectedId()
        db.nexusQueries.deleteProfilesByGroup(group)
        if (selected != null && selected in ids) {
            selectedFile.delete()
            list().firstOrNull()?.let { select(it.id) }
        }
        return ids.size
    }

    /** The ready-to-run sing-box configuration for the selected server, or null if none is selected. */
    fun resolved(settings: AppSettings = AppSettings()): Resolution? {
        val id = selectedId() ?: return null
        val row = db.nexusQueries.selectProfileById(id).executeAsOneOrNull() ?: return null
        val plain = try {
            SecretBox.decrypt(row.configEncrypted)
        } catch (e: Exception) {
            return Resolution.Error("The saved server could not be decrypted. Remove it and import it again.")
        }
        if (row.protocol == "json") return Resolution.Ok(plain, "sing-box JSON configuration", emptyList())
        val parsed = try {
            JsonReader.parse(plain)
        } catch (e: IllegalArgumentException) {
            null
        }
        @Suppress("UNCHECKED_CAST")
        val outbound = parsed as? Map<String, Any?>
            ?: return Resolution.Error("The saved server is damaged. Remove it and import it again.")
        return Resolution.Ok(
            SingBoxConfigBuilder.build(outbound, settings),
            row.protocol.uppercase() + " · " + row.host + ":" + row.port,
            emptyList(),
        )
    }
}
