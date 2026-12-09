package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.CapabilitiesParse
import app.conduit.android.data.CapabilitySkill
import app.conduit.android.data.CapabilityToolset
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class CapabilityTab(private val titleEn: String) { SKILLS("Skills"), TOOLS("Tools");
    val title: String get() = tr(titleEn)
}

/**
 * Settings > Skills & tools, after iOS `CapabilitiesView`
 * (Views/CapabilitiesView.swift, Capabilities/CapabilitySkillsTab.swift,
 * CapabilityToolsTab.swift): a search field over Skills and Tools tabs, each
 * row with its switch. Changes apply to new sessions. Ported: the installed
 * skills (category filter, sort, Learned / Hub / Locked marks, switches) and
 * the toolsets' switches. Not built: the Skill Hub and updates, a skill's or
 * toolset's own page, bulk Turn All On/Off, Connectors and Plugins.
 */
@Composable
fun CapabilitiesScreen(connection: ConduitConnection, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(CapabilityTab.SKILLS) }
    var query by remember { mutableStateOf("") }
    var skills by remember { mutableStateOf<List<CapabilitySkill>?>(null) }
    var toolsets by remember { mutableStateOf<List<CapabilityToolset>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var mostUsedFirst by remember { mutableStateOf(true) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loadError = null
        try {
            skills = connection.skills()
            toolsets = connection.toolsets()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = "Could not load skills and tools: ${e.message.orEmpty()}".trim().trimEnd(':')
        }
    }

    /** Flips a switch at once, sends it, and puts back what Hermes last confirmed if it refuses. */
    fun flipSkill(name: String, enabled: Boolean) {
        val before = skills
        skills = before?.map { if (it.name == name) it.copy(enabled = enabled) else it }
        actionError = null
        scope.launch {
            try {
                connection.setSkillEnabled(name, enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                skills = skills?.map { if (it.name == name) it.copy(enabled = !enabled) else it }
                actionError = trf("Could not update skill: %s", e.message.orEmpty())
            }
        }
    }

    fun flipToolset(name: String, enabled: Boolean) {
        toolsets = toolsets?.map { if (it.name == name) it.copy(enabled = enabled) else it }
        actionError = null
        scope.launch {
            try {
                connection.setToolsetEnabled(name, enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toolsets = toolsets?.map { if (it.name == name) it.copy(enabled = !enabled) else it }
                actionError = "Could not update tool: ${e.message.orEmpty()}"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(ConduitIcons.ChevronBack, tr("Back"), tint = ConduitColors.TextPrimary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text(tr("Skills & tools"), color = ConduitColors.TextPrimary, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
        }
        SearchBar(query) { query = it }
        Segmented(
            options = CapabilityTab.entries.map { it.title },
            selected = tab.ordinal,
            onSelect = { tab = CapabilityTab.entries[it] },
        )
        actionError?.let { Text(it, color = ConduitColors.Attention, fontSize = 13.sp) }

        when {
            loadError != null -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(loadError.orEmpty(), color = ConduitColors.Attention, fontSize = 13.sp)
                ActionButton(tr("Try Again"), ConduitColors.Accent) { reload += 1 }
            }
            skills == null || toolsets == null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ConduitColors.Accent, strokeWidth = 2.dp)
            }
            tab == CapabilityTab.SKILLS -> SkillsList(
                skills = skills.orEmpty(),
                query = query.trim(),
                category = category,
                onCategory = { category = it },
                mostUsedFirst = mostUsedFirst,
                onSort = { mostUsedFirst = it },
                onToggle = ::flipSkill,
            )
            else -> ToolsList(toolsets.orEmpty(), query.trim(), ::flipToolset)
        }
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(ConduitColors.overlay(0.06f), RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search skills, tools", color = ConduitColors.TextSecondary, fontSize = 15.sp)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp),
                cursorBrush = SolidColor(ConduitColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Text(
                "✕",
                color = ConduitColors.TextSecondary,
                fontSize = 15.sp,
                modifier = Modifier.clickable { onQuery("") }.padding(8.dp),
            )
        }
    }
}

@Composable
private fun SkillsList(
    skills: List<CapabilitySkill>,
    query: String,
    category: String?,
    onCategory: (String?) -> Unit,
    mostUsedFirst: Boolean,
    onSort: (Boolean) -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    val shown = CapabilitiesParse.sorted(
        skills.filter { CapabilitiesParse.matches(it, query) && (category == null || it.category.orEmpty() == category) },
        mostUsedFirst,
    )
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val categories = CapabilitiesParse.categories(skills)
                Chip(
                    title = category?.let { CapabilitiesParse.prettyCategory(it) } ?: tr("All Categories"),
                    choices = listOf<Pair<String?, String>>(null to tr("All Categories")) +
                        categories.map { it to CapabilitiesParse.prettyCategory(it) },
                    onPick = onCategory,
                )
                Chip(
                    title = if (mostUsedFirst) tr("Most used first") else tr("Least used first"),
                    choices = listOf(true to tr("Most used first"), false to tr("Least used first")),
                    onPick = onSort,
                )
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (query.isEmpty()) tr("No skills yet") else tr("No matching skills"),
                    color = ConduitColors.TextSecondary,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        } else {
            items(shown, key = { it.name }) { skill ->
                CapabilityRow(
                    title = skill.name,
                    detail = skill.description,
                    pills = listOfNotNull(
                        when (skill.provenance) {
                            "agent" -> tr("Learned")
                            "hub" -> tr("Hub")
                            else -> null
                        },
                        if (skill.locked == true) tr("Locked") else null,
                    ),
                    enabled = skill.enabled,
                    onToggle = { onToggle(skill.name, it) },
                )
            }
            item { Footnote(tr("Changes apply to new sessions.")) }
        }
    }
}

@Composable
private fun ToolsList(toolsets: List<CapabilityToolset>, query: String, onToggle: (String, Boolean) -> Unit) {
    val shown = toolsets.filter { CapabilitiesParse.isVisible(it) && CapabilitiesParse.matches(it, query) }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        if (shown.isEmpty()) {
            item {
                Text(
                    if (query.isEmpty()) tr("No tools yet") else tr("No matching tools"),
                    color = ConduitColors.TextSecondary,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        } else {
            items(shown, key = { it.name }) { toolset ->
                CapabilityRow(
                    title = CapabilitiesParse.label(toolset),
                    detail = toolset.description,
                    pills = listOfNotNull(if (toolset.configured == false) tr("Needs setup") else null),
                    enabled = toolset.enabled,
                    onToggle = { onToggle(toolset.name, it) },
                )
            }
            item { Footnote(tr("Changes apply to new sessions.")) }
        }
    }
}

@Composable
private fun CapabilityRow(title: String, detail: String?, pills: List<String>, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    tr(title),
                    color = ConduitColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                pills.forEach { pill ->
                    Text(
                        pill,
                        color = ConduitColors.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .background(ConduitColors.overlay(0.08f), RoundedCornerShape(50))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            if (!detail.isNullOrBlank()) {
                Text(tr(detail), color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = enabled, onCheckedChange = onToggle, colors = accentSwitchColors())
    }
}

@Composable
private fun <T> Chip(title: String, choices: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            "$title ⌄",
            color = ConduitColors.TextPrimary,
            fontSize = 13.sp,
            modifier = Modifier
                .background(ConduitColors.overlay(0.08f), RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(tr(label)) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}
