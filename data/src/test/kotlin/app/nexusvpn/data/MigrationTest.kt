package app.nexusvpn.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.nexusvpn.data.db.NexusDatabase
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MigrationTest {
    @Test fun version1ProfilesSurviveWithTheirConfigurationUntouched() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(
            null,
            "CREATE TABLE profile (id INTEGER PRIMARY KEY AUTOINCREMENT, subscriptionId INTEGER, " +
                "name TEXT NOT NULL, protocol TEXT NOT NULL, host TEXT NOT NULL, port INTEGER NOT NULL, " +
                "configEncrypted BLOB NOT NULL, fingerprint TEXT NOT NULL UNIQUE, " +
                "favorite INTEGER NOT NULL DEFAULT 0, groupName TEXT, createdAt INTEGER NOT NULL)",
            0,
        )
        driver.execute(
            null,
            "INSERT INTO profile(name, protocol, host, port, configEncrypted, fingerprint, favorite, createdAt) " +
                "VALUES ('a', 'vless', 'h', 443, x'010203', 'f', 1, 5)",
            0,
        )

        NexusDatabase.Schema.migrate(driver, 1, 2)

        val row = NexusDatabase(driver).nexusQueries.selectAllProfiles().executeAsList().single()
        assertEquals("a", row.name)
        assertEquals(1L, row.favorite)
        assertContentEquals(byteArrayOf(1, 2, 3), row.configEncrypted)
        assertEquals("sing-box", row.engineType)
        assertEquals(1L, row.configVersion)
        assertNull(row.preferredEngine)
        driver.close()
    }
}
