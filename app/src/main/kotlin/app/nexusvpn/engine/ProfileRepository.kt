package app.nexusvpn.engine

import app.nexusvpn.core.session.ConfigRevision
import android.content.Context
import app.nexusvpn.core.engine.StoredEngineConfig
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.ImportItem
import app.nexusvpn.core.config.ImportReader
import app.nexusvpn.core.config.SecurityCheck
import app.nexusvpn.core.config.ShareLink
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
        val preferredEngine: String? = null,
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
        Item(it.id, it.name, it.protocol, it.host, it.port.toInt(), it.favorite != 0L, it.preferredEngine)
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
        ConfigRevision.bump()
    }

    private fun clearSelection() {
        selectedFile.delete()
        ConfigRevision.bump()
    }

    fun name(id: Long): String? = db.nexusQueries.selectProfileById(id).executeAsOneOrNull()?.name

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
            clearSelection()
            list().firstOrNull()?.let { select(it.id) }
        }
    }

    /** [group] tags every server of this import, so a subscription can later remove exactly its own servers. */
    @Synchronized
    fun importText(text: String, group: String? = null): ImportReport {
        val items = ImportReader.read(text)
        var added = 0
        var duplicates = 0
        val failed = mutableListOf<String>()
        // The same warning for many servers is shown once, with a count.
        val warnings = linkedMapOf<String, Int>()
        // Read once and written once: doing it per server is very slow for large subscriptions.
        val removedByUser = if (group != null) hidden() else emptySet()
        val listed = if (group != null) members().toMutableSet() else mutableSetOf()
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
                    inserted = insert(l.name ?: l.server, l.protocol, l.server, l.port, StoredProfile.encode(l), item.fingerprint, group, removedByUser, listed)
                    notes = l.warnings
                }
                is ImportItem.FullConfig -> {
                    inserted = insert("sing-box JSON", "json", "-", 0, item.json, item.fingerprint, group, removedByUser, listed)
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
        if (group != null) saveMembers(listed)
        if (selectedId() == null) list().firstOrNull()?.let { select(it.id) }
        return ImportReport(added, duplicates, failed, warnings.map { (note, n) -> if (n > 1) "$note (×$n)" else note })
    }

    private fun insert(
        name: String, protocol: String, host: String, port: Int, config: String, fingerprint: String, group: String?,
        removedByUser: Set<String>, listed: MutableSet<String>,
    ): Boolean {
        if (group != null && "$group $fingerprint" in removedByUser) return false
        if (group != null) listed.add("$group $fingerprint")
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
    @Synchronized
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
        val oldSelected = stale.firstOrNull { it.id == selected }
        stale.forEach { db.nexusQueries.deleteProfile(it.id) }
        val left = list()
        // Names are not unique: the same address wins, a name alone counts only when a single server has it.
        fun heir(name: String, host: String, port: Long): Item? {
            val sameName = left.filter { it.name == name }
            return sameName.firstOrNull { it.host == host && it.port.toLong() == port } ?: sameName.singleOrNull()
        }
        for (old in stale) {
            val next = heir(old.name, old.host, old.port) ?: continue
            if (old.favorite != 0L) toggleFavorite(next.id, true)
            old.preferredEngine?.let { setPreferredEngine(next.id, it) }
        }
        if (oldSelected != null) {
            clearSelection()
            val next = heir(oldSelected.name, oldSelected.host, oldSelected.port)
                ?: left.firstOrNull { it.name == oldSelected.name } ?: left.firstOrNull()
            next?.let { select(it.id) }
        }
    }

    /** Removes every server that belongs to [group] and returns how many were removed. */
    @Synchronized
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
            clearSelection()
            list().firstOrNull()?.let { select(it.id) }
        }
        return ids.size
    }

    /** A stored server, decrypted, for the engine layer. */
    class Source(val protocol: String, val config: StoredEngineConfig, val preferredEngine: String?)

    fun source(id: Long): Source? {
        val row = db.nexusQueries.selectProfileById(id).executeAsOneOrNull() ?: return null
        val plain = try {
            SecretBox.decrypt(row.configEncrypted)
        } catch (e: Exception) {
            throw IllegalStateException("The saved server could not be decrypted. Remove it and import it again.")
        }
        val config = StoredEngineConfig(row.engineType, row.configVersion.toInt(), plain)
        return Source(row.protocol, config, row.preferredEngine)
    }

    fun preferredEngine(id: Long): String? =
        db.nexusQueries.selectProfileById(id).executeAsOneOrNull()?.preferredEngine

    /** [engine] null means automatic. */
    fun setPreferredEngine(id: Long, engine: String?) {
        db.nexusQueries.setPreferredEngine(engine, id)
        ConfigRevision.bump()
    }
}
