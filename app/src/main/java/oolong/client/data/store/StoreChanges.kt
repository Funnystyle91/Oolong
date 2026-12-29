package oolong.client.data.store

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A thread stored or marked as read up to [markPostId], or taken out of the store when it is null. */
data class StoreChange(val threadId: Long, val markPostId: Long?)

/** What the thread pages change about the user's stored threads, for a list of them still open to follow. */
@Singleton
class StoreChanges @Inject constructor() {
    private val changes = MutableSharedFlow<StoreChange>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flow: Flow<StoreChange> = changes

    fun tell(change: StoreChange) {
        changes.tryEmit(change)
    }
}
