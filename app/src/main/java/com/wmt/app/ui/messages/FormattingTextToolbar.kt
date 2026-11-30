package com.wmt.app.ui.messages

import android.graphics.Rect as AndroidRect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus

/** The formatting actions a selection toolbar offers, with the marker each one types. */
enum class FormatAction(val label: String, val marker: String) {
    BOLD("Bold", "*"),
    ITALIC("Italic", "_"),
    STRIKE("Strikethrough", "~"),
    CODE("Code", "`"),
}

/**
 * Gives the text fields inside [content] a selection toolbar with Bold, Italic,
 * Strikethrough and Code after the usual Cut, Copy, Paste and Select all.
 *
 * Compose's own toolbar takes no extra items, so this one runs the same floating
 * ActionMode the platform does and adds them. [onFormat] applies the marker to the
 * field's current selection (see `wrapSelection`).
 */
@Composable
fun FormattingToolbarProvider(onFormat: (FormatAction) -> Unit, content: @Composable () -> Unit) {
    val view = LocalView.current
    val currentOnFormat = rememberUpdatedState(onFormat)
    val toolbar = remember(view) { FormattingTextToolbar(view) { currentOnFormat.value(it) } }
    CompositionLocalProvider(LocalTextToolbar provides toolbar, content = content)
}

private class FormattingTextToolbar(
    private val view: View,
    private val onFormat: (FormatAction) -> Unit,
) : TextToolbar {

    private var actionMode: ActionMode? = null
    private var rect: Rect = Rect.Zero
    private var onCopy: (() -> Unit)? = null
    private var onPaste: (() -> Unit)? = null
    private var onCut: (() -> Unit)? = null
    private var onSelectAll: (() -> Unit)? = null

    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        this.rect = rect
        onCopy = onCopyRequested
        onPaste = onPasteRequested
        onCut = onCutRequested
        onSelectAll = onSelectAllRequested
        val mode = actionMode
        if (mode == null) {
            status = TextToolbarStatus.Shown
            actionMode = view.startActionMode(callback, ActionMode.TYPE_FLOATING)
        } else {
            mode.invalidate()
            mode.invalidateContentRect()
        }
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        actionMode?.finish()
        actionMode = null
    }

    private val callback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean = true

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            menu.clear()
            var order = 0
            onCut?.let { menu.add(Menu.NONE, ID_CUT, order++, android.R.string.cut) }
            onCopy?.let { menu.add(Menu.NONE, ID_COPY, order++, android.R.string.copy) }
            onPaste?.let { menu.add(Menu.NONE, ID_PASTE, order++, android.R.string.paste) }
            onSelectAll?.let { menu.add(Menu.NONE, ID_SELECT_ALL, order++, android.R.string.selectAll) }
            FormatAction.entries.forEach { action ->
                menu.add(Menu.NONE, ID_FORMAT_BASE + action.ordinal, order++, action.label)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            }
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (val id = item.itemId) {
                ID_CUT -> onCut?.invoke()
                ID_COPY -> onCopy?.invoke()
                ID_PASTE -> onPaste?.invoke()
                ID_SELECT_ALL -> onSelectAll?.invoke()
                else -> FormatAction.entries.getOrNull(id - ID_FORMAT_BASE)?.let(onFormat) ?: return false
            }
            if (item.itemId != ID_SELECT_ALL) mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            actionMode = null
            status = TextToolbarStatus.Hidden
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: AndroidRect) {
            outRect.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    private companion object {
        const val ID_CUT = 1
        const val ID_COPY = 2
        const val ID_PASTE = 3
        const val ID_SELECT_ALL = 4
        const val ID_FORMAT_BASE = 100
    }
}
