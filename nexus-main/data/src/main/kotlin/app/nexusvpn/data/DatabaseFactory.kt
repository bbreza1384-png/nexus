package app.nexusvpn.data

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.nexusvpn.data.db.NexusDatabase

object DatabaseFactory {
    fun create(context: Context): NexusDatabase {
        val driver = AndroidSqliteDriver(NexusDatabase.Schema, context.applicationContext, "nexus.db")
        return NexusDatabase(driver)
    }
}
