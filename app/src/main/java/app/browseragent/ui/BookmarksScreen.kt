package app.browseragent.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.browseragent.browser.Bookmark
import app.browseragent.browser.Bookmarks
import app.browseragent.browser.BrowserController

/** The bookmarks: search, folders, open, open in a new tab, move, change, copy the link, delete. */
@Composable
internal fun BookmarksScreen(browser: BrowserController, onOpen: () -> Unit) {
    val ctx: Context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = remember { Bookmarks.get(ctx) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var moving by remember { mutableStateOf<Bookmark?>(null) }
    // null: all bookmarks. "": bookmarks outside any folder. Otherwise a folder id.
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var addingFolder by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<String?>(null) }
    var deletingFolder by remember { mutableStateOf<String?>(null) }

    val folders = store.folders
    val activeFolder = folders.firstOrNull { it.id == selectedFolder }
    LaunchedEffect(selectedFolder, folders.map { it.id }) {
        if (selectedFolder != null && selectedFolder != "" && activeFolder == null) {
            selectedFolder = null
        }
    }
    val shown = store.items.filter { b ->
        val inFolder = when (selectedFolder) {
            null -> true
            "" -> b.folderId == null
            else -> b.folderId == selectedFolder
        }
        inFolder && (
            query.isBlank() ||
                b.title.contains(query, ignoreCase = true) ||
                b.url.contains(query, ignoreCase = true)
            )
    }
    // Nothing from a private tab is bookmarked.
    val here = if (browser.isHome || browser.pageError != null || browser.current.isPrivate) "" else browser.url
    val hereMarked = here.isNotBlank() && store.isBookmarked(here)

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Search bookmarks") },
            leadingIcon = { AppIcon("search", size = 20.dp) },
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (here.isNotBlank() && !hereMarked) {
                OutlinedButton(
                    onClick = {
                        store.add(browser.current.title, here, activeFolder?.id)
                        val where = activeFolder?.let { " in " + it.name } ?: ""
                        Toast.makeText(ctx, "Bookmarked$where", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    AppIcon("star", size = 16.dp, fallback = "\u2606")
                    Spacer(Modifier.width(4.dp))
                    Text("Bookmark page", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            OutlinedButton(
                onClick = { addingFolder = true },
                modifier = if (here.isNotBlank() && !hereMarked) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                AppIcon("folder", size = 16.dp, fallback = "\ud83d\udcc1")
                Spacer(Modifier.width(4.dp))
                Text("New folder", maxLines = 1)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderChip("All", store.items.size, selectedFolder == null) { selectedFolder = null }
            if (store.items.any { it.folderId == null } && folders.isNotEmpty()) {
                FolderChip(
                    "No folder",
                    store.items.count { it.folderId == null },
                    selectedFolder == "",
                ) { selectedFolder = "" }
            }
            for (f in folders) {
                FolderChip(
                    f.name,
                    store.items.count { it.folderId == f.id },
                    selectedFolder == f.id,
                ) { selectedFolder = f.id }
            }
        }

        if (activeFolder != null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon("folder", size = 16.dp, fallback = "\ud83d\udcc1", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    activeFolder.name,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { renamingFolder = activeFolder.id }) { Text("Rename") }
                TextButton(onClick = { deletingFolder = activeFolder.id }) { Text("Delete") }
            }
        }

        if (query.isBlank() && selectedFolder == "") {
            Text(
                "Bookmarks outside any folder are shown here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        if (browser.current.isPrivate) {
            Text(
                "Bookmarks are off in private tabs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (shown.isEmpty()) {
            when {
                store.items.isEmpty() -> EmptyState(
                    icon = "bookmark",
                    title = "No bookmarks yet",
                    message = "Open a page and choose Bookmark this page in the menu, or use the button above. Group them into folders any time.",
                )
                query.isNotBlank() -> EmptyState(
                    icon = "search",
                    title = "No bookmark matches",
                    message = "Try a different title or address.",
                )
                selectedFolder == "" -> EmptyState(
                    icon = "bookmark",
                    title = "No bookmarks outside folders",
                    message = "Move a bookmark to No folder, or pick All to see every bookmark.",
                )
                activeFolder != null -> EmptyState(
                    icon = "bookmark",
                    title = "This folder is empty",
                    message = "Bookmark the page you are on or move a bookmark here from its menu.",
                )
            }
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(shown, key = { it.id }) { b ->
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            browser.load(b.url)
                            onOpen()
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Favicon(b.url, b.title, 36.dp, Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        val folderName = store.folderOf(b)?.name
                        Text(
                            hostOf(b.url) + if (folderName != null) " \u00b7 " + folderName else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box {
                        TextButton(onClick = { menu = true }) {
                            AppIcon("more-vertical", size = 20.dp, fallback = "\u22ee", contentDescription = "More options")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            MenuRow("Open in a new tab", icon = "new_tab", iconFallback = "+") {
                                menu = false
                                if (browser.newTab(b.url)) {
                                    onOpen()
                                } else {
                                    Toast.makeText(ctx, "Tab limit reached", Toast.LENGTH_SHORT).show()
                                }
                            }
                            MenuRow("Move to folder\u2026", icon = "folder", iconFallback = "\ud83d\udcc1") {
                                menu = false
                                moving = b
                            }
                            MenuRow("Change\u2026", icon = "edit", iconFallback = "\u270e") {
                                menu = false
                                editing = b
                            }
                            MenuRow("Copy link", icon = "copy") {
                                menu = false
                                clipboard.setText(AnnotatedString(b.url))
                                Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                            }
                            MenuRow("Delete", icon = "delete_bin", iconFallback = "\ud83d\uddd1") {
                                menu = false
                                store.remove(b.id)
                            }
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }

    val target = editing
    if (target != null) {
        var title by remember(target.id) { mutableStateOf(target.title) }
        var address by remember(target.id) { mutableStateOf(target.url) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Change bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val titleKb = formNext()
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        label = { Text("Name") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = titleKb.options,
                        keyboardActions = titleKb.actions,
                    )
                    val addressKb = formDone()
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        label = { Text("Address") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = addressKb.options,
                        keyboardActions = addressKb.actions,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.edit(target.id, title, address)
                        editing = null
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }

    val moveTarget = moving
    if (moveTarget != null) {
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text("Move to folder") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FolderOptionRow("No folder", moveTarget.folderId == null) {
                        store.move(moveTarget.id, null)
                        moving = null
                    }
                    for (f in folders) {
                        FolderOptionRow(f.name, moveTarget.folderId == f.id) {
                            store.move(moveTarget.id, f.id)
                            moving = null
                        }
                    }
                    if (folders.isEmpty()) {
                        Text(
                            "No folders yet. Close this and tap New folder to make one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moving = null }) { Text("Close") }
            },
        )
    }

    val newFolderOpen = addingFolder
    val renameId = renamingFolder
    if (newFolderOpen || renameId != null) {
        val folderToRename = folders.firstOrNull { it.id == renameId }
        var name by remember(newFolderOpen, renameId) {
            mutableStateOf(folderToRename?.name ?: "")
        }
        AlertDialog(
            onDismissRequest = {
                addingFolder = false
                renamingFolder = null
            },
            title = { Text(if (newFolderOpen) "New folder" else "Rename folder") },
            text = {
                val kb = formDone()
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Folder name") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = kb.options,
                    keyboardActions = kb.actions,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ok = if (newFolderOpen) {
                            store.addFolder(name) != null
                        } else {
                            folderToRename != null && store.renameFolder(folderToRename.id, name)
                        }
                        if (ok) {
                            addingFolder = false
                            renamingFolder = null
                        } else {
                            Toast.makeText(
                                ctx,
                                if (name.isBlank()) "Type a folder name" else "A folder with that name already exists",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        addingFolder = false
                        renamingFolder = null
                    },
                ) { Text("Cancel") }
            },
        )
    }

    val deleteId = deletingFolder
    val folderToDelete = folders.firstOrNull { it.id == deleteId }
    if (folderToDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingFolder = null },
            title = { Text("Delete folder?") },
            text = {
                Text(
                    "Delete \"" + folderToDelete.name + "\"? The bookmarks in it stay saved and are " +
                        "moved to No folder.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.deleteFolder(folderToDelete.id)
                        if (selectedFolder == folderToDelete.id) selectedFolder = null
                        deletingFolder = null
                        Toast.makeText(ctx, "Folder deleted; its bookmarks were kept", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletingFolder = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun FolderChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) cs.secondaryContainer else cs.surfaceContainerHighest,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) cs.onSecondaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FolderOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(4.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
