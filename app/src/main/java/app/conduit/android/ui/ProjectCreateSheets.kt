package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.proto.WorkspaceEntry
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.launch

/**
 * New Project (`ProjectCreateSheet`, SidebarView.swift:2178-2352): a name and
 * the Hermes host folders the project covers. The Idea section is left out:
 * the protocol doc has no route for writing `IDEA.md`, so no field is shown
 * that couldn't be saved. Plan 2 task 2.7 slice B.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectCreateSheet(
    viewModel: ProjectsViewModel,
    onDismiss: () -> Unit,
    onCreated: (app.conduit.android.proto.ProjectSummary) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf<List<String>>(emptyList()) }
    var folderPickerOpen by remember { mutableStateOf(false) }
    var isCreating by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val clash = viewModel.creationProblem(name, folders)
    val canCreate = name.trim().isNotEmpty() && folders.isNotEmpty() && !isCreating && clash == null

    // The picker starts at Home's folder, else the host's home folder
    // (iOS `projectFolderPickerRoot`, AppState+Projects.swift:535-542).
    val pickerRoot = viewModel.state.value.projects
        .firstOrNull { it.isHome }
        ?.primaryPath
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: "~"

    fun create() {
        if (!canCreate) return
        isCreating = true
        message = null
        scope.launch {
            when (val outcome = viewModel.createProject(name, folders)) {
                is ProjectCreateOutcome.Created -> onCreated(outcome.project)
                is ProjectCreateOutcome.Failed -> {
                    isCreating = false
                    message = outcome.message ?: tr("Hermes could not create this project.")
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isCreating) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ConduitColors.Background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = tr("New Project"),
                color = ConduitColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )

            SheetSection(tr("Name")) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; message = null },
                    placeholder = { Text(tr("e.g. Skunkworks")) },
                    singleLine = true,
                    enabled = !isCreating,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    colors = sheetFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = tr("Name a workspace and add one or more folders."),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Profile"), color = ConduitColors.TextSecondary, fontSize = 15.sp)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = profileDisplayName(viewModel.currentProfile),
                        color = ConduitColors.TextPrimary,
                        fontSize = 15.sp,
                    )
                }
                Text(
                    text = tr("New projects go to the profile in use. To make one in another profile, switch to it first."),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }

            SheetSection(tr("Folders")) {
                if (folders.isEmpty()) {
                    Text(tr("No folders added yet."), color = ConduitColors.TextSecondary, fontSize = 15.sp)
                }
                folders.forEach { folder ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            ConduitIcons.Folder,
                            contentDescription = null,
                            tint = Color(0xFF5E9BFF),
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = folder,
                            color = ConduitColors.TextPrimary,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        if (!isCreating) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clickable { folders = folders.filterNot { it == folder } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    ConduitIcons.Xmark,
                                    contentDescription = trf("Remove %s", folder),
                                    tint = ConduitColors.TextSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { message = null; folderPickerOpen = true },
                    enabled = !isCreating,
                ) {
                    Icon(ConduitIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Add folder"))
                }
            }

            (clash ?: message)?.let { text ->
                Text(
                    text = text,
                    color = ConduitColors.Attention,
                    fontSize = 14.sp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !isCreating,
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Cancel")) }
                Button(
                    onClick = { create() },
                    enabled = canCreate,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isCreating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = ConduitColors.TextPrimary,
                            strokeWidth = 1.5.dp,
                        )
                    } else {
                        Text(tr("Create"))
                    }
                }
            }
        }
    }

    if (folderPickerOpen) {
        ProjectFolderPickerSheet(
            viewModel = viewModel,
            rootPath = pickerRoot,
            onChoose = { folder ->
                if (!folders.contains(folder)) folders = folders + folder
                folderPickerOpen = false
            },
            onDismiss = { folderPickerOpen = false },
        )
    }
}

@Composable
internal fun SheetSection(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = tr(title),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun sheetFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedTextColor = ConduitColors.TextPrimary,
    unfocusedTextColor = ConduitColors.TextPrimary,
    focusedIndicatorColor = ConduitColors.Accent,
    unfocusedIndicatorColor = ConduitColors.overlay(0.18f),
    focusedPlaceholderColor = ConduitColors.TextSecondary,
    unfocusedPlaceholderColor = ConduitColors.TextSecondary,
)

/**
 * Hermes' folders from where the chat works (or Home's), into a folder, out
 * to the one holding it, and a new folder (`ProjectFolderPickerSheet`,
 * SidebarView.swift:2359-2576). The folders are the Hermes host's, so it
 * browses them rather than the device's own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectFolderPickerSheet(
    viewModel: ProjectsViewModel,
    rootPath: String,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<WorkspaceEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var asksFolderName by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    /** Whether the shown folder can be chosen or made a folder in (iOS `isSettledPickerFolder`). */
    val settled = currentPath.isNotEmpty() && currentPath != "~"
    val parent = parentWorkspacePath(currentPath)
    val homeListsEmpty = currentPath == "~" && !isLoading && errorMessage == null && entries.isEmpty()

    fun open(path: String) {
        scope.launch {
            isLoading = true
            errorMessage = null
            val listing = viewModel.folders(path)
            if (listing.error != null) {
                errorMessage = listing.error
                if (currentPath.isEmpty()) entries = emptyList()
            } else {
                entries = listing.entries
                currentPath = listedFolder(path, listing.entries)
            }
            isLoading = false
        }
    }

    LaunchedEffect(rootPath) { open(rootPath) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ConduitColors.Background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = tr("Choose Folder"),
                color = ConduitColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Text(
                text = currentPath,
                color = ConduitColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )

            when {
                isLoading -> Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = ConduitColors.TextSecondary,
                        strokeWidth = 1.5.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Loading folders…"), color = ConduitColors.TextSecondary)
                }
                errorMessage != null -> {
                    if (currentPath.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = tr("Folder unavailable"),
                                color = ConduitColors.TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = errorMessage.orEmpty(),
                                color = ConduitColors.TextSecondary,
                                fontSize = 14.sp,
                            )
                        }
                    } else {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = ConduitColors.Attention,
                            fontSize = 14.sp,
                        )
                    }
                }
                else -> {
                    parent?.let { enclosing ->
                        FolderPickerRow(
                            label = tr("Enclosing Folder"),
                            icon = ConduitIcons.ChevronBack,
                            onClick = { open(enclosing) },
                        )
                    }
                    entries.filter { it.isDirectory }.forEach { entry ->
                        FolderPickerRow(
                            label = entry.name,
                            icon = ConduitIcons.Folder,
                            onClick = { open(entry.path) },
                        )
                    }
                    if (settled) {
                        FolderPickerRow(
                            label = tr("New Folder"),
                            icon = ConduitIcons.Add,
                            onClick = {
                                newFolderName = ""
                                asksFolderName = true
                            },
                        )
                    }
                    if (homeListsEmpty) {
                        Text(
                            text = tr("Your Hermes host's home folder has no folders. Type a folder's path instead."),
                            color = ConduitColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(tr("Cancel")) }
                Button(
                    onClick = { onChoose(currentPath) },
                    enabled = settled && !isLoading,
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Choose")) }
            }
        }
    }

    if (asksFolderName) {
        AlertDialog(
            onDismissRequest = { asksFolderName = false },
            title = { Text(tr("New Folder")) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    placeholder = { Text(tr("Name")) },
                    singleLine = true,
                    colors = sheetFieldColors(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val folder = currentPath
                        val name = newFolderName.trim()
                        asksFolderName = false
                        if (name.isNotEmpty()) {
                            scope.launch {
                                val made = viewModel.makeFolder(folder, name)
                                if (made != null) open(made) else open(folder)
                            }
                        }
                    },
                    enabled = newFolderName.trim().isNotEmpty(),
                ) { Text(tr("Create")) }
            },
            dismissButton = {
                TextButton(onClick = { asksFolderName = false }) { Text(tr("Cancel")) }
            },
        )
    }
}

@Composable
private fun FolderPickerRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ConduitColors.TextSecondary, modifier = Modifier.size(16.dp))
        Text(
            text = tr(label),
            color = ConduitColors.TextPrimary,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The folder above [path] (iOS `AppState.parentWorkspacePath`). */
internal fun parentWorkspacePath(path: String): String? {
    val trimmed = path.trim().trimEnd('/')
    if (trimmed.isEmpty() || trimmed == "~") return null
    val index = trimmed.lastIndexOf('/')
    return when {
        index == 0 -> "/"
        index < 0 -> "~"
        else -> trimmed.substring(0, index)
    }
}

/**
 * The folder a listing of [asked] showed: for the host's home folder, its
 * own path once Hermes names an entry in it, so a project keeps a real path
 * (iOS `AppState.listedFolder`, AppState+Projects.swift:575-583).
 */
internal fun listedFolder(asked: String, entries: List<WorkspaceEntry>): String {
    if (asked != "~") return asked
    val first = entries.firstOrNull() ?: return asked
    return parentWorkspacePath(first.path) ?: asked
}
