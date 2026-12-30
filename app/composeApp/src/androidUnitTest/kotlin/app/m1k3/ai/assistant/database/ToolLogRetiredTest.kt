package app.m1k3.ai.assistant.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Deleting a chat has to delete what was asked in it. The tool log kept every question and result
 * with no link to its chat, so they outlived it, and nothing in the app ever read them.
 *
 * Signed: Kev + claude-opus-5.6, 2026-12-30
 * Confidence: 0.85. The upgrade is run on a database that has the old table and a row in it; a real
 * phone's SQLCipher database was not tried.
 */
class ToolLogRetiredTest {
    @Test
    fun `a new install has no tool log`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        MaDatabase.Schema.create(driver)

        assertEquals(0L, driver.toolLogTables())
    }

    @Test
    fun `an upgrade wipes the log a phone already has`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "CREATE TABLE ToolExecution (id TEXT NOT NULL PRIMARY KEY, query TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO ToolExecution VALUES ('1', 'something private')", 0)

        MaDatabase.Schema.migrate(driver, VERSION_WITH_THE_LOG, MaDatabase.Schema.version)

        assertEquals(0L, driver.toolLogTables())
    }

    private fun SqlDriver.toolLogTables(): Long? =
        executeQuery(
            identifier = null,
            sql = "SELECT COUNT(*) FROM sqlite_master WHERE tbl_name = 'ToolExecution'",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0))
            },
            parameters = 0,
        ).value

    private companion object {
        const val VERSION_WITH_THE_LOG = 11L
    }
}
