package oolong.client.data.error

import android.content.Context
import oolong.client.R
import oolong.client.data.error.Error
import oolong.core.network.TiebaException
import oolong.core.network.TiebaServerException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

fun Throwable.getErrorCode(): Int {
    return if (this is TiebaException) {
        code
    } else {
        Error.ERROR_UNKNOWN
    }
}

fun Throwable.getErrorMessage(context: Context): String =
    message?.takeIf { it.isNotEmpty() } ?: context.getString(R.string.error_unknown)

/**
 * The error's message as the user should read it: the server's own words where it gave some, and
 * what happened in the app's words otherwise, never a technical message.
 */
fun Throwable.userMessage(context: Context): String = when {
    isNetworkError() -> context.getString(R.string.error_network)
    this is TiebaNotLoggedInException -> context.getString(R.string.title_not_logged_in)
    this is TiebaServerException -> getErrorMessage(context)
    else -> context.getString(R.string.error_unknown)
}

/**
 * Whether the request got no answer: no network, the host out of reach, or the connection dropped
 * or timed out. The app's own errors are IO exceptions too, but they carry an answer, so only
 * [NoConnectivityException] among them counts.
 */
fun Throwable.isNetworkError(): Boolean = generateSequence(this) { it.cause.takeIf { cause -> cause !== it } }
    .firstOrNull { it is IOException }
    ?.let { it is NoConnectivityException || it !is TiebaException } == true

/** Whether the server turned the request away because the account's login ran out, which only logging in again mends. */
fun Throwable.isSignedOut(): Boolean = this is TiebaServerException && message?.contains("未登录") == true

/**
 * Whether the error is of no kind the app can explain: not a lost connection, not an error the
 * server named, not being signed out, and not a cancelled task. These are the ones the app shows
 * as 「发生了一个奇怪的错误」 and keeps a record of.
 */
fun Throwable.isUnexpectedError(): Boolean =
    this !is CancellationException && this !is TiebaServerException && this !is TiebaNotLoggedInException && !isNetworkError()
