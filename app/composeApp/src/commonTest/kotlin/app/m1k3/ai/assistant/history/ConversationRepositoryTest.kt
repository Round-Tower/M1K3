package app.m1k3.ai.assistant.history

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import kotlin.time.Clock
import kotlin.test.*

/**
 * TDD RED Phase: ConversationRepository Tests
 *
 * Defines the clean API for chat history management.
 * Conversations group related messages together for easy browsing and searching.
 *
 * Test Coverage:
 * - Creating conversations (auto-generate title, link to project)
 * - Updating conversation metadata (title, timestamps, counts)
 * - Retrieving conversations (all, by project, by ID)
 * - Searching conversations by title
 * - Archiving/restoring conversations
 * - Getting conversation statistics
 * - Automatic conversation creation from first message
 * - Edge cases (no conversations, archived conversations)
 */
class ConversationRepositoryTest {

    // ==================== Creating Conversations ====================

    @Test
    fun `createConversation creates new conversation with metadata`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val projectId = "project_001"
        val title = "My first conversation"

        // Act
        val conversationId = repository.createConversation(
            projectId = projectId,
            title = title
        )

        // Assert
        assertNotNull(conversationId, "Should return conversation ID")

        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertEquals(projectId, conversation.project_id)
        assertEquals(title, conversation.title)
        assertEquals(0, conversation.message_count)
        assertEquals(0, conversation.token_count)
        assertEquals(0, conversation.is_archived)
    }

    @Test
    fun `createConversation with null title generates auto title`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        // Act
        val conversationId = repository.createConversation(
            projectId = "project_001",
            title = null // Auto-generate
        )

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertNotNull(conversation.title, "Should auto-generate title")
        assertTrue(conversation.title!!.contains("Conversation"), "Auto title should contain 'Conversation'")
    }

    // ==================== Updating Conversations ====================

    @Test
    fun `updateConversationTitle renames conversation`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "Old Title")

        // Act
        repository.updateConversationTitle(conversationId, "New Title")

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertEquals("New Title", conversation.title)
    }

    @Test
    fun `incrementMessageCount updates counters`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "Test")

        // Act
        repository.incrementMessageCount(conversationId, tokensAdded = 100)

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertEquals(1, conversation.message_count)
        assertEquals(100, conversation.token_count)
    }

    @Test
    fun `incrementMessageCount multiple times accumulates`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "Test")

        // Act
        repository.incrementMessageCount(conversationId, tokensAdded = 50)
        repository.incrementMessageCount(conversationId, tokensAdded = 75)
        repository.incrementMessageCount(conversationId, tokensAdded = 25)

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertEquals(3, conversation.message_count)
        assertEquals(150, conversation.token_count)
    }

    // ==================== Retrieving Conversations ====================

    @Test
    fun `getAllConversations returns all active conversations`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        repository.createConversation("project_001", "Conv 1")
        repository.createConversation("project_001", "Conv 2")
        repository.createConversation("project_002", "Conv 3")

        // Act
        val conversations = repository.getAllConversations()

        // Assert
        assertEquals(3, conversations.size)
    }

    @Test
    fun `getAllConversations excludes archived conversations`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conv1 = repository.createConversation("project_001", "Active")
        val conv2 = repository.createConversation("project_001", "Archived")

        repository.archiveConversation(conv2)

        // Act
        val conversations = repository.getAllConversations()

        // Assert
        assertEquals(1, conversations.size)
        assertEquals(conv1, conversations.first().id)
    }

    @Test
    fun `getConversationsByProject filters by project`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        repository.createConversation("project_a", "Conv 1")
        repository.createConversation("project_a", "Conv 2")
        repository.createConversation("project_b", "Conv 3")

        // Act
        val projectAConversations = repository.getConversationsByProject("project_a")

        // Assert
        assertEquals(2, projectAConversations.size)
        assertTrue(projectAConversations.all { it.projectId == "project_a" })
    }

    @Test
    fun `getConversationById returns conversation details`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "Test Conversation")

        // Act
        val conversation = repository.getConversationById(conversationId)

        // Assert
        assertNotNull(conversation)
        assertEquals(conversationId, conversation.id)
        assertEquals("Test Conversation", conversation.title)
    }

    @Test
    fun `getConversationById returns null for non-existent ID`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        // Act
        val conversation = repository.getConversationById(999L)

        // Assert
        assertNull(conversation, "Should return null for non-existent conversation")
    }

    // ==================== Searching Conversations ====================

    @Test
    fun `searchConversations finds matching titles`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        repository.createConversation("project_001", "Kotlin Coroutines Discussion")
        repository.createConversation("project_001", "Compose UI Layout")
        repository.createConversation("project_001", "Kotlin Flow Operators")

        // Act
        val results = repository.searchConversations("Kotlin")

        // Assert
        assertEquals(2, results.size, "Should find 2 conversations with 'Kotlin' in title")
        assertTrue(results.all { it.title?.contains("Kotlin") == true })
    }

    @Test
    fun `searchConversations is case-insensitive`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        repository.createConversation("project_001", "Android Development")

        // Act
        val results = repository.searchConversations("android")

        // Assert
        assertEquals(1, results.size)
    }

    // ==================== Archiving Conversations ====================

    @Test
    fun `archiveConversation marks conversation as archived`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "To Archive")

        // Act
        repository.archiveConversation(conversationId)

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertEquals(1, conversation.is_archived)
    }

    @Test
    fun `restoreConversation unarchives conversation`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "Archived")
        repository.archiveConversation(conversationId)

        // Act
        repository.restoreConversation(conversationId)

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOne()

        assertEquals(0, conversation.is_archived)
    }

    @Test
    fun `getArchivedConversations returns only archived`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val active = repository.createConversation("project_001", "Active")
        val archived = repository.createConversation("project_001", "Archived")

        repository.archiveConversation(archived)

        // Act
        val archivedConversations = repository.getArchivedConversations()

        // Assert
        assertEquals(1, archivedConversations.size)
        assertEquals(archived, archivedConversations.first().id)
    }

    // ==================== Statistics ====================

    @Test
    fun `getConversationStats returns aggregate statistics`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conv1 = repository.createConversation("project_001", "Conv 1")
        val conv2 = repository.createConversation("project_001", "Conv 2")
        val conv3 = repository.createConversation("project_001", "Archived")

        repository.incrementMessageCount(conv1, tokensAdded = 100)
        repository.incrementMessageCount(conv2, tokensAdded = 200)
        repository.archiveConversation(conv3)

        // Act
        val stats = repository.getConversationStats()

        // Assert
        assertNotNull(stats)
        assertEquals(3, stats.totalConversations)
        assertEquals(2, stats.activeConversations)
        assertEquals(1, stats.archivedConversations)
        assertEquals(2, stats.totalMessages)
        assertEquals(300, stats.totalTokens)
    }

    @Test
    fun `getConversationStats returns null when no conversations exist`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        // Act
        val stats = repository.getConversationStats()

        // Assert
        assertNull(stats, "Should return null when no conversations exist")
    }

    // ==================== Deletion ====================

    @Test
    fun `deleteConversation removes conversation from database`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        val conversationId = repository.createConversation("project_001", "To Delete")

        // Act
        repository.deleteConversation(conversationId)

        // Assert
        val conversation = database.conversationMetadataQueries
            .getConversationById(conversationId)
            .executeAsOneOrNull()

        assertNull(conversation, "Conversation should be deleted")
    }

    // ==================== Edge Cases ====================

    @Test
    fun `operations on empty database return gracefully`() {
        // Arrange
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)

        // Act & Assert - should not crash
        assertEquals(0, repository.getAllConversations().size)
        assertEquals(0, repository.getArchivedConversations().size)
        assertEquals(0, repository.searchConversations("test").size)
        assertNull(repository.getConversationById(1L))
        assertNull(repository.getConversationStats())
    }

    // Added 2026-12-07 (Kev: "was trying to get to an older chat, and it's not showing"). The old
    // chat code left an empty conversation at every open of the app: the list was mostly those.
    @Test
    fun `the chats to list are the ones something was said in, newest first`() {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)
        repository.createConversation("project_001", "New Conversation")
        val spoken = repository.createConversation("project_001", "About the garden")
        say(database, spoken, "g1", "When do I prune the roses?")
        repository.incrementMessageCount(spoken, tokensAdded = 12)
        repository.createConversation("project_001", "New Conversation")
        val other = repository.createConversation("project_002", "Elsewhere")
        say(database, other, "e1", "Hello", project = "project_002")
        repository.incrementMessageCount(other, tokensAdded = 3)

        assertEquals(listOf("About the garden"), repository.getChatsByProject("project_001").map { it.title })
        // The empty ones are hidden, not deleted: nothing here removes a row.
        assertEquals(3, repository.getConversationsByProject("project_001").size)
    }

    // 2026-12-07 (memories): a say-so and its reply are written with no brain between them, so
    // they can share a millisecond. A reopened chat must still show the question first.
    @Test
    fun `two messages said in the same millisecond come back in the order they were said`() {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val chat = ConversationRepository(database).createConversation("project_001", "Same instant")
        // Ids that sort the other way, so only the order of saying can put them right.
        say(database, chat, "z-question", "Remember that I work nights")
        say(database, chat, "a-reply", "I'll remember that", role = "assistant")

        val said = database.messageQueries.getMessagesByConversation(chat).executeAsList()

        assertEquals(listOf("user", "assistant"), said.map { it.role })
    }

    // From the pre-push review: reopening the app picks the first chat of this list, and no test
    // held the order.
    @Test
    fun `the chat last spoken in comes first`() {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)
        val older = repository.createConversation("project_001", "Older")
        say(database, older, "o1", "First")
        val newer = repository.createConversation("project_001", "Newer")
        say(database, newer, "n1", "Second")
        database.conversationMetadataQueries.incrementMessageCount(1_000L, 0L, older)
        database.conversationMetadataQueries.incrementMessageCount(2_000L, 0L, newer)
        assertEquals(listOf("Newer", "Older"), repository.getChatsByProject("project_001").map { it.title })

        database.conversationMetadataQueries.incrementMessageCount(3_000L, 0L, older)
        assertEquals(listOf("Older", "Newer"), repository.getChatsByProject("project_001").map { it.title })
    }

    // Added 2026-12-07 (later): the list said "1 message" under a question and its answer. The
    // saved count is raised only when the person speaks, so the list counts what is really there.
    @Test
    fun `a chat's count is everything said in it, the replies included`() {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)
        val chat = repository.createConversation("project_001", "Name one planet.")
        say(database, chat, "q1", "Name one planet.")
        repository.incrementMessageCount(chat, tokensAdded = 0)
        say(database, chat, "a1", "Mars.", role = "assistant")
        val quiet = repository.createConversation("project_001", "Counted, but nothing kept")
        repository.incrementMessageCount(quiet, tokensAdded = 0)

        val chats = repository.getChatsByProject("project_001")

        assertEquals(listOf("Name one planet."), chats.map { it.title })
        assertEquals(2, chats.single().messageCount)
    }

    private fun say(
        database: MaDatabase,
        chat: Long,
        id: String,
        text: String,
        role: String = "user",
        project: String = "project_001",
    ) = database.messageQueries.insertMessage(
        id = id, project_id = project, conversation_id = chat, role = role, content = text, tokens = 1, timestamp = 1L,
        image_uri = null, sentiment_valence = null, sentiment_arousal = null, sentiment_dominance = null,
        sentiment_emotion = null, sentiment_intensity = null, rag_sources = null, rag_confidence = null,
    )

    // From the pre-push review, 2026-12-07: the phone's database never switches foreign keys on,
    // so the cascade this delete leaned on never ran. Deleting a chat left what was said in it
    // on the phone, where the history's search still found it. (The old "New chat" wiped the
    // whole project's messages, which hid it.)
    @Test
    fun `deleting a chat deletes what was said in it, and nothing else`() {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val repository = ConversationRepository(database)
        val gone = repository.createConversation("project_001", "To delete")
        val kept = repository.createConversation("project_001", "To keep")
        say(database, gone, "m1", "something private")
        say(database, gone, "m2", "and more of it")
        say(database, kept, "m3", "about the garden")

        repository.deleteConversation(gone)

        assertEquals(0, database.messageQueries.getMessagesByConversation(gone).executeAsList().size)
        assertEquals(listOf("about the garden"), database.messageQueries.getMessagesByConversation(kept).executeAsList().map { it.content })
        assertNull(repository.getConversationById(gone))
        assertEquals(1L, database.messageQueries.getMessageCount("project_001").executeAsOne())
    }
}
