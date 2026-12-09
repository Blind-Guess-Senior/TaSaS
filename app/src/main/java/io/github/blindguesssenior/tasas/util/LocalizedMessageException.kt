package io.github.blindguesssenior.tasas.util

import android.content.Context
import androidx.annotation.StringRes
import io.github.blindguesssenior.tasas.R

/**
 * Exception carrying a localized string resource ID so data-layer errors
 * can be displayed cleanly in the user's active locale.
 */
class LocalizedMessageException(
    @StringRes val resId: Int,
    vararg val args: Any
) : IllegalStateException("LocalizedMessageException(resId=$resId, args=${args.toList()})") {
    fun resolve(context: Context): String = context.getString(resId, *args)
}

internal fun Throwable.localizedMessage(context: Context): String = when (this) {
    is LocalizedMessageException -> resolve(context)
    else -> message ?: context.getString(R.string.msg_operation_failed)
}
