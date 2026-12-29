package oolong.client.data.search

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import oolong.client.data.history.HistoryOwner
import oolong.client.database.AppDatabase
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class SearchHistoryTest {
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val repository = SearchRepository(
        mockk(),
        database.searchHistoryDao(),
        object : HistoryOwner {
            override val uid = MutableStateFlow("1")
        },
        Dispatchers.Unconfined,
    )

    @After
    fun tearDown() = database.close()

    private suspend fun keywords() = repository.history.first().map { it.keyword }

    @Test
    fun `what was deleted is put back where it was`() = runBlocking {
        for (keyword in listOf("a", "b", "c")) {
            repository.remember(keyword)
            // Told apart by the millisecond
            Thread.sleep(2)
        }

        val restore = repository.forget(repository.history.first().single { it.keyword == "b" })
        assertEquals(listOf("c", "a"), keywords())
        restore()
        assertEquals(listOf("c", "b", "a"), keywords())

        val restoreAll = repository.clearHistory()
        assertEquals(emptyList(), keywords())
        restoreAll()
        assertEquals(listOf("c", "b", "a"), keywords())
    }

    @Test
    fun `clearing a forum's keywords leaves the others, and can be undone`() = runBlocking {
        repository.remember("a")
        repository.remember("b", "测试")

        val restore = repository.clearForumHistory("测试")
        assertEquals(emptyList(), repository.forumHistory("测试").first().map { it.keyword })
        assertEquals(listOf("a"), keywords())
        restore()

        assertEquals(listOf("b"), repository.forumHistory("测试").first().map { it.keyword })
    }
}
