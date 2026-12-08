package io.github.blindguesssenior.tasas.util

import android.content.Context
import androidx.annotation.StringRes

/**
 * Exception carrying a localized string resource ID so data-layer errors
 * can be displayed cleanly in the user's active locale.
 */
class LocalizedMessageException(
    @StringRes val resId: Int,
    vararg val args: Any
) : IllegalStateException() {
    fun resolve(context: Context): String = context.getString(resId, *args)
}
