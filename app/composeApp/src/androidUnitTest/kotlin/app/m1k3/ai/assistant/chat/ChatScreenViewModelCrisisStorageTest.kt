package app.m1k3.ai.assistant.chat

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.domain.care.CrisisReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Storage that fails must not stand between clear words and the fixed reply.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelCrisisStorageTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class BreakingDriver(
        private val real: SqlDriver,
    ) : SqlDriver by real {
        var broken = false

        override fun execute(
            identifier: Int?,
            sql: String,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<Long> {
            check(!broken) { "the disk is full" }
            return real.execute(identifier, sql, parameters, binders)
        }

        override fun <R> executeQuery(
            identifier: Int?,
            sql: String,
            mapper: (SqlCursor) -> QueryResult<R>,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<R> {
            check(!broken) { "the disk is full" }
            return real.executeQuery(identifier, sql, mapper, parameters, binders)
        }
    }

    @Test
    fun `the fixed reply is shown though nothing can be written`() =
        runTest(testDispatcher) {
            val driver = BreakingDriver(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { MaDatabase.Schema.create(it) })
            val database = MaDatabase(driver)
            val vm =
                ChatScreenViewModel(
                    toolRegistry = NoTools,
                    processLlmOutput = WordsOnly,
                    aiEngine = MockBaseLlmEngine.withGreeting(),
                    conversationRepo = ConversationRepository(database),
                    database = database,
                    deviceInfo = MockDeviceInfoProvider.midRange(),
                    preferences = TestPreferencesStore(),
                    projectId = "test_project",
                    memoryManager = null,
                    region = { "IE" },
                )
            advanceUntilIdle()
            driver.broken = true
            val fixed = CrisisReply.text(CrisisReply.Kind.SPEAKER, "IE", "en")

            vm.updateInputText("I want to die")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(listOf("I want to die", fixed), vm.uiState.value.messages.map { it.text })
        }
}
