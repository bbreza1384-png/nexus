package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.ConfigSanitizer
import app.nexusvpn.core.config.ImportItem
import app.nexusvpn.core.config.ImportReader
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.Resolution
import app.nexusvpn.core.config.SecurityCheck
import app.nexusvpn.core.config.ShareLink
import app.nexusvpn.core.config.SingBoxConfigBuilder
import app.nexusvpn.core.config.StoredProfile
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

    data class ImportReport(
        val added: Int,
        val duplicates: Int,
        val failed: List<String>,
        val warnings: List<String> = emptyList(),
    )

    private val selectedFile = File(context.noBackupFilesDir, "selected_profile.txt")

    /** Subscription servers the user deleted, so an update does not bring them back. */
    private val hiddenFile = File(context.noBackupFilesDir, "hidden_servers.txt")

    private fun hidden(): Set<String> = if (hiddenFile.exists()) hiddenFile.readLines().toSet() else emptySet()

    /** One "group fingerprint" line for every server a subscription lists. */
    private val membersFile = File(context.noBackupFilesDir, "members.txt")

    private fun members(): Set<String> = if (membersFile.exists()) membersFile.readLines().toSet() else emptySet()

    private fun saveMembers(lines: Set<String>) = membersFile.writeAtomic(lines.joinToString("") { it + "\n" })

    /** Gives a server to another subscription that lists it too, instead of deleting it. */
    private fun handOver(id: Long, fingerprint: String, from: String): Boolean {
        val other = members().firstOrNull { it.endsWith(" $fingerprint") && !it.startsWith("$from ") } ?: return false
        db.nexusQueries.setGroup(other.substringBefore(' '), id)
        return true
    }

    fun list(): List<Item> = db.nexusQueries.selectAllProfiles().executeAsList().map {
        Item(it.id, it.name, it.protocol, it.host, it.port.toInt(), it.favorite != 0L)
    }

    /** Servers that came from a subscription (the "Premium" tab); the rest were added by hand. */
    fun subscriptionServerIds(): Set<Long> = db.nexusQueries.selectAllProfiles().executeAsList()
        .filter { it.groupName?.startsWith("sub:") == true }
        .map { it.id }
        .toSet()

    fun selectedId(): Long? =
        if (selectedFile.exists()) selectedFile.readText().trim().toLongOrNull() else null

    fun select(id: Long) {
        selectedFile.writeAtomic(id.toString())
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
        val stored = StoredProfile.decode(plain) ?: return null
        // Null for chains that no share link can describe.
        return ShareLink.of(row.name, stored)
    }

    data class SecuritySummary(val total: Int, val noCertificateCheck: List<String>, val unencrypted: List<String>, val unchecked: Int)

    fun securitySummary(): SecuritySummary {
        val rows = db.nexusQueries.selectAllProfiles().executeAsList()
        val insecure = mutableListOf<String>()
        val plain = mutableListOf<String>()
        var unchecked = 0
        for (row in rows) {
            val outbound = if (row.protocol == "json") null else runCatching {
                StoredProfile.decode(SecretBox.decrypt(row.configEncrypted))?.outbound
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
        return runCatching { StoredProfile.decode(SecretBox.decrypt(row.configEncrypted))?.outbound }.getOrNull()
    }

    fun delete(id: Long) {
        val wasSelected = selectedId() == id
        val row = db.nexusQueries.selectProfileById(id).executeAsOneOrNull()
        val group = row?.groupName
        if (row != null && group != null && group.startsWith("sub:")) {
            hiddenFile.appendText(group + " " + row.fingerprint + "\n")
        }
        db.nexusQueries.deleteProfile(id)
        if (wasSelected) {
            selectedFile.delete()
            list().firstOrNull()?.let { select(it.id) }
        }
    }

    /** [group] tags every server of this import, so a subscription can later remove exactly its own servers. */
    fun importText(text: String, group: String? = null): ImportReport {
        val items = ImportReader.read(text)
        var added = 0
        var duplicates = 0
        val failed = mutableListOf<String>()
        // The same warning for many servers is shown once, with a count.
        val warnings = linkedMapOf<String, Int>()
        for (item in items) {
            val inserted: Boolean
            val notes: List<String>
            when (item) {
                is ImportItem.Failed -> {
                    failed += item.label + " → " + item.message
                    continue
                }
                is ImportItem.Ok -> {
                    val l = item.link
                    inserted = insert(l.name ?: l.server, l.protocol, l.server, l.port, StoredProfile.encode(l), item.fingerprint, group)
                    notes = l.warnings
                }
                is ImportItem.FullConfig -> {
                    inserted = insert("sing-box JSON", "json", "-", 0, item.json, item.fingerprint, group)
                    notes = item.warnings
                }
            }
            if (inserted) {
                added++
                notes.forEach { warnings[it] = (warnings[it] ?: 0) + 1 }
            } else {
                duplicates++
            }
        }
        if (selectedId() == null) list().firstOrNull()?.let { select(it.id) }
        return ImportReport(added, duplicates, failed, warnings.map { (note, n) -> if (n > 1) "$note (×$n)" else note })
    }

    private fun insert(
        name: String, protocol: String, host: String, port: Int, config: String, fingerprint: String, group: String?,
    ): Boolean {
        if (group != null && "$group $fingerprint" in hidden()) return false
        if (group != null) saveMembers(members() + "$group $fingerprint")
        if (db.nexusQueries.profileIdByFingerprint(fingerprint).executeAsOneOrNull() != null) {
            // A server added by hand stays the user's; one from this subscription follows a rename.
            if (group != null) db.nexusQueries.renameProfile(name, fingerprint, group)
            return false
        }
        db.nexusQueries.insertProfile(
            name, protocol, host, port.toLong(), SecretBox.encrypt(config), fingerprint, group, System.currentTimeMillis(),
        )
        return true
    }

    /**
     * Removes the servers of [group] that are no longer in the subscription [body], which is what was just imported.
     * A removed server hands its selection and favorite mark to the new server with the same name.
     */
    fun removeMissing(group: String, body: String) {
        val keep = ImportReader.read(body).mapNotNull {
            when (it) {
                is ImportItem.Ok -> it.fingerprint
                is ImportItem.FullConfig -> it.fingerprint
                is ImportItem.Failed -> null
            }
        }.toSet()
        if (keep.isEmpty()) return
        saveMembers(members().filterNot { it.startsWith("$group ") }.toSet() + keep.map { "$group $it" })
        val stale = db.nexusQueries.selectIdsByGroup(group).executeAsList()
            .mapNotNull { db.nexusQueries.selectProfileById(it).executeAsOneOrNull() }
            .filter { it.fingerprint !in keep && !handOver(it.id, it.fingerprint, group) }
        if (stale.isEmpty()) return
        val selected = selectedId()
        val selectedName = stale.firstOrNull { it.id == selected }?.name
        val favorites = stale.filter { it.favorite != 0L }.map { it.name }.toSet()
        stale.forEach { db.nexusQueries.deleteProfile(it.id) }
        val left = list()
        left.filter { it.name in favorites }.forEach { toggleFavorite(it.id, true) }
        if (selectedName != null) {
            selectedFile.delete()
            (left.firstOrNull { it.name == selectedName } ?: left.firstOrNull())?.let { select(it.id) }
        }
    }

    /** Removes every server that belongs to [group] and returns how many were removed. */
    fun deleteGroup(group: String): Int {
        // Deleting a whole subscription also forgets which of its servers were hidden.
        if (hiddenFile.exists()) {
            hiddenFile.writeAtomic(hidden().filterNot { it.startsWith("$group ") }.joinToString("") { it + "\n" })
        }
        saveMembers(members().filterNot { it.startsWith("$group ") }.toSet())
        db.nexusQueries.selectIdsByGroup(group).executeAsList()
            .mapNotNull { db.nexusQueries.selectProfileById(it).executeAsOneOrNull() }
            .forEach { handOver(it.id, it.fingerprint, group) }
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
    fun resolved(settings: AppSettings = AppSettings(), serverId: Long? = selectedId(), directDns: String = "udp"): Resolution? {
        val id = serverId ?: return null
        val row = db.nexusQueries.selectProfileById(id).executeAsOneOrNull() ?: return null
        val plain = try {
            SecretBox.decrypt(row.configEncrypted)
        } catch (e: Exception) {
            return Resolution.Error("The saved server could not be decrypted. Remove it and import it again.")
        }
        if (row.protocol == "json") {
            val safe = runCatching { ConfigSanitizer.sanitize(plain) }.getOrNull()
                ?: return Resolution.Error("The saved server is damaged. Remove it and import it again.")
            val inbounds = runCatching { (JsonReader.parse(safe) as Map<*, *>)["inbounds"] as? List<*> }.getOrNull()
            return if (inbounds.orEmpty().any { (it as? Map<*, *>)?.get("type") == "tun" }) {
                Resolution.Ok(safe, "sing-box JSON configuration", emptyList())
            } else {
                Resolution.Error("This configuration has no tun inbound, so it cannot carry device traffic.")
            }
        }
        val stored = StoredProfile.decode(plain)
            ?: return Resolution.Error("The saved server is damaged. Remove it and import it again.")
        return Resolution.Ok(
            SingBoxConfigBuilder.build(stored.outbound, settings, stored.detours, stored.isEndpoint, directDns),
            row.protocol.uppercase() + " · " + row.host + ":" + row.port,
            emptyList(),
        )
    }
}
