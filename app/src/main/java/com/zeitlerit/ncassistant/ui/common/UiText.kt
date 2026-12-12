package com.zeitlerit.ncassistant.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Text produced by a ViewModel: either a server/exception message or a translatable resource. */
@Suppress("SpreadOperator") // tiny format-arg arrays
sealed interface UiText {
    data class Raw(
        val text: String,
    ) : UiText

    class Res(
        @param:StringRes val id: Int,
        vararg val args: Any,
    ) : UiText {
        override fun equals(other: Any?) = other is Res && other.id == id && other.args.contentEquals(args)

        override fun hashCode() = id * 31 + args.contentHashCode()
    }

    @Composable
    fun asString(): String =
        when (this) {
            is Raw -> text
            is Res -> stringResource(id, *args)
        }

    fun asString(context: android.content.Context): String =
        when (this) {
            is Raw -> text
            is Res -> context.getString(id, *args)
        }
}
