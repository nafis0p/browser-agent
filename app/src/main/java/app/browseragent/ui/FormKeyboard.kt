package app.browseragent.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction

/** Keyboard setup for a form field. */
internal class FormKeyboard(val options: KeyboardOptions, val actions: KeyboardActions)

/** Pressing Next on the keyboard moves focus to the next field. */
@Composable
internal fun formNext(): FormKeyboard {
    val focus = LocalFocusManager.current
    return FormKeyboard(
        KeyboardOptions(imeAction = ImeAction.Next),
        KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
    )
}

/** Pressing Done on the keyboard closes it. */
@Composable
internal fun formDone(): FormKeyboard {
    val focus = LocalFocusManager.current
    return FormKeyboard(
        KeyboardOptions(imeAction = ImeAction.Done),
        KeyboardActions(onDone = { focus.clearFocus() }),
    )
}
