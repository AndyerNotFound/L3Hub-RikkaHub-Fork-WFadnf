package me.rerere.rikkahub.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.rerere.ai.ui.ToolCallLocation
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.fts.MessageFtsManager
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.service.TaskDetails
import me.rerere.rikkahub.service.TaskNode
import me.rerere.rikkahub.service.assembleTaskTree
import me.rerere.rikkahub.service.taskNode
import me.rerere.rikkahub.service.toTaskSummary
import me.rerere.rikkahub.ui.pages.chat.rows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class TaskBranchPersistenceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = AppScope()
    private lateinit var directory: File
    private lateinit var database: AppDatabase
    private lateinit var repository: ConversationRepository

    @Before
    fun setUp() {
        directory = Files.createTempDirectory(context.cacheDir.toPath(), "task-branch-test-").toFile()
        openDatabase()
    }

    private fun openDatabase() {
        database = AppDatabaseFactory.create(context, File(directory, "db").path)
        repository = ConversationRepository(
            conversationDAO = database.conversationDao(),
            messageNodeDAO = database.messageNodeDao(),
            favoriteDAO = database.favoriteDao(),
            database = database,
            filesManager = FilesManager(context, FilesRepository(database.managedFileDao()), scope),
            messageFtsManager = MessageFtsManager(database),
            appScope = scope,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
        directory.deleteRecursively()
    }

    @Test
    fun reopenedBranchesAttachToTheSameDispatchBeforeAndAfterLoadingTools() = runBlocking {
        fun send(id: String) = UIMessagePart.Tool(
            id, "send_subagent", """{"message":"work","bypass":false}""",
            output = listOf(UIMessagePart.Text("done")),
        )
        val message = UIMessage.assistant("").copy(
            parts = listOf(send("a"), UIMessagePart.Text("between"), send("b")),
        )
        val root = Conversation.ofId(Uuid.random(), messages = listOf(MessageNode.of(message)))
        fun child(index: Int, toolName: String): Conversation {
            val tool = UIMessagePart.Tool("local", toolName, "{}")
            return Conversation(
                assistantId = root.assistantId,
                parentConversationId = root.id,
                createAt = root.createAt.plusMillis(index.toLong()),
                config = ConversationConfig(subAgentOrigin = ToolCallLocation(message.id, index)),
                messageNodes = listOf(MessageNode.of(UIMessage.assistant("").copy(parts = listOf(tool)))),
            )
        }
        val a = child(0, "workspace_read_file")
        val b = child(2, "workspace_grep")
        repository.insertConversation(root)
        repository.insertConversation(b)
        repository.insertConversation(a)
        database.close()
        openDatabase()

        val parent = requireNotNull(repository.getConversationById(root.id)).taskNode()
        val summaries = repository.observeTaskBranches(root.id).first().map { requireNotNull(it.toTaskSummary()) }
        assertEquals(listOf(a.id, b.id), summaries.map { it.id })
        val origins = listOf(ToolCallLocation(message.id, 0), ToolCallLocation(message.id, 2))
        assertEquals(origins, summaries.map { it.origin })
        summaries.forEach { assertEquals(TaskDetails.Loading, it.details) }

        fun rowsWith(branches: List<TaskNode>) =
            requireNotNull(assembleTaskTree(root.id, listOf(parent) + branches)).rows(emptySet())
        val initial = rowsWith(summaries)
        assertEquals(listOf(root.id, root.id, b.id, root.id, a.id), initial.map { it.agent.id })
        assertEquals(listOf(null, "b", null, "a", null), initial.map { it.tool?.toolCallId })
        assertEquals(listOf(0, 1, 2, 1, 2), initial.map { it.continues.size })

        val details = summaries.map { requireNotNull(repository.getConversationById(it.id)).taskNode() }
        assertEquals(origins, details.map { it.origin })
        val loaded = rowsWith(details)
        val existing = loaded.filter { it.agent.id == root.id || it.tool == null }
        assertEquals(initial.map { it.key to it.continues }, existing.map { it.key to it.continues })
        val tools = loaded.filter { it.agent.id != root.id && it.tool != null }
        assertEquals(listOf(b.id to "workspace_grep", a.id to "workspace_read_file"),
            tools.map { it.agent.id to it.tool?.toolName })
        assertEquals(listOf(3, 3), tools.map { it.continues.size })
    }

    @Test
    fun emptyAndMalformedConfigsKeepTheirParentWithoutInventingAnOrigin() = runBlocking {
        val root = Conversation.ofId(Uuid.random())
        repository.insertConversation(root)
        val children = listOf("", "bad metadata").map { raw ->
            val child = Conversation.ofId(Uuid.random()).copy(parentConversationId = root.id)
            database.conversationDao().insert(repository.conversationToConversationEntity(child).copy(config = raw))
            child.id
        }
        val summaries = repository.observeTaskBranches(root.id).first().map { requireNotNull(it.toTaskSummary()) }
        assertEquals(children.toSet(), summaries.map { it.id }.toSet())
        for (summary in summaries) {
            val detail = requireNotNull(repository.getConversationById(summary.id)).taskNode()
            assertEquals(root.id, summary.parentId)
            assertEquals(root.id, detail.parentId)
            assertNull(summary.origin)
            assertNull(detail.origin)
        }
    }
}
