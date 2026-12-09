@file:OptIn(ExperimentalMaterial3Api::class)

package no.drageridder.levels.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import no.drageridder.levels.data.SavedLevel
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.CardType
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.ContentKind

// ---------------------------------------------------------------- shared bits

@Composable
fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange((value - 1).coerceIn(range)) }, enabled = value > range.first) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text("$value", modifier = Modifier.width(28.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { onChange((value + 1).coerceIn(range)) }, enabled = value < range.last) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun LabeledStepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(72.dp))
        Stepper(value, range, onChange)
    }
}

@Composable
private fun ResetMenu(label: String, onReset: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(label) }, onClick = { open = false; confirm = true })
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            confirmButton = { TextButton(onClick = { onReset(); confirm = false }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
            title = { Text("$label?") },
            text = { Text("This replaces your current list.") },
        )
    }
}

// ---------------------------------------------------------------- cards

@Composable
fun CardsScreen(vm: AppViewModel, bottomBar: @Composable () -> Unit) {
    val types = vm.config.cardTypes
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Room cards (${types.sumOf { it.count }})") },
                actions = { ResetMenu("Reset to default cards", vm::resetCardsToDefaults) },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = vm::addCardType) { Icon(Icons.Default.Add, "Add card type") }
        },
        bottomBar = bottomBar,
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(padding),
        ) {
            item {
                Text(
                    "Describe the room cards in your box. Sizes are in grid squares; the generator never uses " +
                        "more copies of a card than you own. Corridors only get doors on their short ends.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            items(types, key = { it.id }) { t -> CardTypeEditor(t, vm::updateCardType) { vm.deleteCardType(t.id) } }
        }
    }
}

@Composable
private fun CardTypeEditor(t: CardType, onChange: (CardType) -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CardPreview(t, Modifier.size(56.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                OutlinedTextField(
                    value = t.name,
                    onValueChange = { onChange(t.copy(name = it)) },
                    singleLine = true,
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    FilterChip(t.kind == CardKind.ROOM, { onChange(t.copy(kind = CardKind.ROOM)) }, { Text("Room") })
                    FilterChip(t.kind == CardKind.HALLWAY, { onChange(t.copy(kind = CardKind.HALLWAY)) }, { Text("Corridor") })
                }
                LabeledStepper("Width", t.width, 1..8) { onChange(t.copy(width = it)) }
                LabeledStepper("Height", t.height, 1..8) { onChange(t.copy(height = it)) }
                LabeledStepper("In box", t.count, 0..99) { onChange(t.copy(count = it)) }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete") }
        }
    }
}

@Composable
private fun CardPreview(t: CardType, modifier: Modifier) {
    Canvas(modifier) {
        val n = maxOf(t.width, t.height).toFloat()
        val cell = size.minDimension / n
        val w = t.width * cell
        val h = t.height * cell
        val tl = Offset((size.width - w) / 2, (size.height - h) / 2)
        val fill = if (t.kind == CardKind.HALLWAY) MapColors.hallway else MapColors.room
        drawRoundRect(fill, tl, Size(w, h), CornerRadius(cell * 0.12f))
        for (i in 1 until t.width) drawLine(MapColors.cellLine, Offset(tl.x + i * cell, tl.y), Offset(tl.x + i * cell, tl.y + h))
        for (j in 1 until t.height) drawLine(MapColors.cellLine, Offset(tl.x, tl.y + j * cell), Offset(tl.x + w, tl.y + j * cell))
        drawRoundRect(MapColors.border, tl, Size(w, h), CornerRadius(cell * 0.12f), style = Stroke(2f))
    }
}

// ---------------------------------------------------------------- monsters, rewards, traps

@Composable
fun ContentScreen(vm: AppViewModel, bottomBar: @Composable () -> Unit) {
    val defs = vm.config.contentDefs
    var addMenu by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Monsters & loot") },
                actions = { ResetMenu("Reset to default tokens", vm::resetContentToDefaults) },
            )
        },
        floatingActionButton = {
            Box {
                FloatingActionButton(onClick = { addMenu = true }) { Icon(Icons.Default.Add, "Add") }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    ContentKind.entries.forEach { k ->
                        DropdownMenuItem(text = { Text("Add to ${kindLabel(k).lowercase()}") },
                            onClick = { vm.addContentDef(k); addMenu = false })
                    }
                }
            }
        },
        bottomBar = bottomBar,
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(padding),
        ) {
            item {
                Text(
                    "Strength decides where things go: weak monsters near the entrance, strong ones deep in the " +
                        "level. \"In box\" limits how many tokens of each kind can be placed.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            ContentKind.entries.forEach { kind ->
                val ofKind = defs.filter { it.kind == kind }.sortedBy { it.strength }
                item(key = "header-$kind") {
                    Text(
                        "${kindLabel(kind)} (${ofKind.sumOf { it.count }})",
                        style = MaterialTheme.typography.titleMedium,
                        color = kindColor(kind),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(ofKind, key = { it.id }) { d -> ContentDefEditor(d, vm::updateContentDef) { vm.deleteContentDef(d.id) } }
            }
        }
    }
}

@Composable
private fun ContentDefEditor(d: ContentDef, onChange: (ContentDef) -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                OutlinedTextField(
                    value = d.name,
                    onValueChange = { onChange(d.copy(name = it)) },
                    singleLine = true,
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    ContentKind.entries.forEach { k ->
                        FilterChip(d.kind == k, { onChange(d.copy(kind = k)) }, { Text(kindLabel(k).dropLast(1)) })
                    }
                }
                LabeledStepper("Strength", d.strength, 1..10) { onChange(d.copy(strength = it)) }
                LabeledStepper("In box", d.count, 0..99) { onChange(d.copy(count = it)) }
                if (d.kind == ContentKind.TRAP) {
                    OutlinedTextField(
                        value = d.effect,
                        onValueChange = { onChange(d.copy(effect = it)) },
                        label = { Text("What happens when someone steps on it") },
                        placeholder = { Text("Shown in play mode when the trap is sprung") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete") }
        }
    }
}

// ---------------------------------------------------------------- saved levels

@Composable
fun SavedScreen(vm: AppViewModel, onOpen: () -> Unit, bottomBar: @Composable () -> Unit) {
    var toDelete by remember { mutableStateOf<SavedLevel?>(null) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Saved levels") }) },
        bottomBar = bottomBar,
    ) { padding ->
        if (vm.savedLevels.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No saved levels yet. Generate one and tap Save.", textAlign = TextAlign.Center)
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(padding),
        ) {
            items(vm.savedLevels, key = { it.id }) { s ->
                Card(Modifier.fillMaxWidth().clickable { vm.open(s); onOpen() }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.level.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${s.level.cards.size} cards · ${s.level.contents.size} tokens · " +
                                    fmt.format(Date(s.savedAt)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = { toDelete = s }) { Icon(Icons.Default.Delete, "Delete") }
                    }
                }
            }
        }
    }
    toDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            confirmButton = { TextButton(onClick = { vm.deleteSaved(s.id); toDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
            title = { Text("Delete \"${s.level.name}\"?") },
        )
    }
}
