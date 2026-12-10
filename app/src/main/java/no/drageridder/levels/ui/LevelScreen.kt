@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package no.drageridder.levels.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import no.drageridder.levels.model.ActionCost
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.Exploration
import no.drageridder.levels.model.Explorer
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.Player
import no.drageridder.levels.model.RoomRole

@Composable
fun LevelScreen(vm: AppViewModel, snackbar: SnackbarHostState, bottomBar: @Composable () -> Unit) {
    var showGenerate by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showPlayStart by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val level = vm.level

    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (vm.playing) "Exploring: ${level?.name ?: ""}"
                        else (level?.name ?: "Drageridder levels") + if (vm.unsaved && level != null) " •" else "",
                        maxLines = 1,
                    )
                },
                actions = {
                    if (level != null && vm.playing) {
                        TextButton(onClick = { showPlayStart = true }) { Text("Restart") }
                        TextButton(onClick = vm::stopPlay) { Text("Stop") }
                    } else if (level != null) {
                        IconButton(onClick = { showPlayStart = true }) { Icon(Icons.Default.PlayArrow, "Play: explore step by step") }
                        if (vm.canUndo) TextButton(onClick = vm::undo) { Text("Undo") }
                        IconButton(onClick = { showRename = true }) { Icon(Icons.Default.Edit, "Rename") }
                        IconButton(onClick = { showSetup = true }) { Icon(Icons.Default.Info, "Setup list") }
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, level.name)
                                putExtra(Intent.EXTRA_TEXT, vm.setupText())
                            }
                            context.startActivity(Intent.createChooser(send, "Share level"))
                        }) { Icon(Icons.Default.Share, "Share") }
                        TextButton(onClick = vm::save) { Text("Save") }
                    }
                },
            )
        },
        floatingActionButton = {
            if (!vm.playing) ExtendedFloatingActionButton(
                onClick = { showGenerate = true },
                icon = { Icon(Icons.Default.Refresh, null) },
                text = { Text("Generate") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = bottomBar,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (level == null) {
                EmptyState(Modifier.weight(1f).fillMaxWidth())
            } else {
                val view = vm.playView()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (view != null) {
                        val ex = vm.exploration
                        MapCanvas(
                            level = view,
                            defs = vm.contentLookup,
                            selectedCardId = null,
                            selectedContentId = null,
                            onTapCell = { _, _ -> },
                            // Fit the revealed part only: starts zoomed in, zooms out as more is found.
                            minCells = 5,
                            openDoors = vm.playOpenDoors(),
                            selectedDoor = vm.playDoor?.let { i -> ex?.let { vm.playDoorView(level, it, i) } },
                            searchCell = vm.playSearchCell,
                            players = ex?.players.orEmpty().mapNotNull { p ->
                                p.pos?.let { PlayerMarker(it, p.color, p.id.toString(), p.id == ex?.activePlayer) }
                            },
                            onTapPoint = vm::playTap,
                            popupAt = vm.playDoor?.let { i -> level.doors.getOrNull(i)?.let { Explorer.doorCenter(it) } }
                                ?: vm.playSearchCell?.let { (x, y) -> (x + 0.5f) to (y + 0.5f) },
                            popup = { PlayPopup(vm, level) },
                        )
                    } else {
                        MapCanvas(
                            level = level,
                            defs = vm.contentLookup,
                            selectedCardId = vm.selectedCardId,
                            selectedContentId = vm.selectedContentId,
                            onTapCell = vm::tapCell,
                        )
                    }
                }
                if (view != null) PlayPanel(vm, level) else SelectionPanel(vm, level)
            }
        }
    }

    if (showGenerate) GenerateSheet(vm, onDismiss = { showGenerate = false })
    if (showPlayStart && level != null) {
        var count by remember { mutableStateOf(vm.playerCount) }
        var points by remember { mutableStateOf(vm.actionPoints) }
        AlertDialog(
            onDismissRequest = { showPlayStart = false },
            confirmButton = { TextButton(onClick = { vm.startPlay(count, points); showPlayStart = false }) { Text("Start") } },
            dismissButton = { TextButton(onClick = { showPlayStart = false }) { Text("Cancel") } },
            title = { Text(if (vm.playing) "Restart exploration" else "Explore step by step") },
            text = {
                Column {
                    Text("How many players?", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        (2..6).forEach { n ->
                            FilterChip(selected = count == n, onClick = { count = n }, label = { Text("$n") })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 12.dp)) {
                        (0 until count).forEach { PlayerDot(it, "${it + 1}") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        Text("Action points per round", modifier = Modifier.weight(1f))
                        Stepper(points, 1..20) { points = it }
                    }
                }
            },
        )
    }
    vm.trapAlert?.let { text ->
        AlertDialog(
            onDismissRequest = { vm.trapAlert = null },
            confirmButton = { TextButton(onClick = { vm.trapAlert = null }) { Text("OK") } },
            title = { Text("Trap triggered!") },
            text = { Text(text) },
        )
    }
    if (showSetup && level != null) {
        AlertDialog(
            onDismissRequest = { showSetup = false },
            confirmButton = { TextButton(onClick = { showSetup = false }) { Text("Close") } },
            title = { Text("Setup list") },
            text = {
                Text(
                    vm.setupText(),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
        )
    }
    if (showRename && level != null) {
        var name by remember { mutableStateOf(level.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            confirmButton = { TextButton(onClick = { vm.rename(name); showRename = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } },
            title = { Text("Level name") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        )
    }
}

@Composable
private fun EmptyState(modifier: Modifier) {
    Box(modifier.background(MapColors.background).padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            "Set up your room cards and monsters in the other tabs, then tap Generate.\n\n" +
                "Tap a card to select it. Tap a token, then an empty square, to move it. " +
                "Pinch to zoom and drag to pan.",
            color = MapColors.room,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SelectionPanel(vm: AppViewModel, level: Level) {
    val card = vm.selectedCardId?.let { level.card(it) }
    val defs = vm.contentLookup
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (card == null) {
                LegendRow(level)
                return@Column
            }
            val type = vm.cardTypeLookup[card.typeId]
            val depth = level.depths()[card.id]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "#${card.id} · ${type?.name ?: card.typeId}" + (depth?.let { " · $it doors in" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Default.Close, "Close") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoomRole.entries.forEach { role ->
                    FilterChip(
                        selected = card.role == role,
                        onClick = { vm.setRole(card.id, role) },
                        label = {
                            Text(when (role) {
                                RoomRole.NORMAL -> "Normal"
                                RoomRole.ENTRANCE -> "Entrance"
                                RoomRole.EXIT -> "Exit"
                            })
                        },
                    )
                }
            }
            val here = level.contents.filter { it.cardId == card.id }
            for (p in here) {
                val def = defs[p.defId]
                val isSel = p.id == vm.selectedContentId
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(kindColor(def?.kind), CircleShape))
                    Spacer(Modifier.width(8.dp))
                    var menu by remember(p.id) { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        TextButton(onClick = { menu = true }) {
                            Text(
                                (def?.name ?: p.defId) + (def?.let { " (${it.strength})" } ?: "") +
                                    if (isSel) "  ← tap a square to move" else "",
                            )
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            vm.config.contentDefs.filter { it.kind == def?.kind }.forEach { d ->
                                DropdownMenuItem(
                                    text = { Text("${d.name} (${d.strength})") },
                                    onClick = { vm.changeContentType(p.id, d.id); menu = false },
                                )
                            }
                        }
                    }
                    IconButton(onClick = { vm.deleteContent(p.id) }) { Icon(Icons.Default.Delete, "Remove") }
                }
            }
            AddContentButton(vm)
            val cardDoors = level.doorsOf(card.id).sortedBy { it.other(card.id) }
            if (cardDoors.isNotEmpty()) {
                Text("Doors", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                for (d in cardDoors) DoorRow(vm, d, card.id)
            }
        }
    }
}

@Composable
private fun PlayPanel(vm: AppViewModel, level: Level) {
    val ex = vm.exploration ?: return
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Round ${ex.round} · ${ex.revealedCards.size} of ${level.cards.size} cards found",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        vm.lastSearch ?: "Tap a card to pick who acts, then tap a door or square on the map.",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                    )
                }
                Button(onClick = vm::nextRound) { Text("Next round") }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                for (p in ex.players) {
                    PlayerCard(
                        p, active = p.id == ex.activePlayer,
                        onSelect = { vm.selectPlayer(p.id) },
                        onSetHp = { vm.setPlayerHp(p.id, it) },
                    )
                }
            }
        }
    }
}

/**
 * A player's card, laid out like a trading card: name on top, picture, action point tokens down the
 * left side, hit point tokens down the right, and a text box with stats at the bottom.
 * Tokens are used up from the top down. Tap the card to pick the player. Tap a hit point token to set
 * their hit points so it is the top full one (tap the top full one again to take one off).
 */
@Composable
private fun PlayerCard(p: Player, active: Boolean, onSelect: () -> Unit, onSetHp: (Int) -> Unit) {
    val color = MapColors.player(p.color)
    val frame = if (active) MapColors.selected else color
    val parchment = androidx.compose.ui.graphics.Color(0xFFF3E9D2)
    val ink = androidx.compose.ui.graphics.Color(0xFF2E2318)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Column(
        Modifier
            .width(150.dp)
            .height(214.dp)
            .background(frame, shape)
            .padding(if (active) 4.dp else 3.dp)
            .background(androidx.compose.ui.graphics.Color(0xFF2A241E), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clickable(onClick = onSelect)
            .padding(5.dp),
    ) {
        // Name bar.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(parchment, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            PlayerDot(p.color, p.id.toString(), sizeDp = 16)
            Spacer(Modifier.width(4.dp))
            Text(p.name, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.weight(1f))
            if (p.pos == null) Text("outside", color = ink, style = MaterialTheme.typography.labelSmall)
        }
        // Picture with action points on the left and hit points on the right.
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TokenColumn(total = p.maxPoints, filled = p.points, color = MapColors.selected, label = "AP")
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.35f))),
                        androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Placeholder until real pictures are added (Player.portrait).
                Icon(
                    Icons.Default.Person, contentDescription = "Picture of ${p.name}",
                    tint = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxSize(0.7f),
                )
            }
            TokenColumn(
                total = p.maxHp, filled = p.hp, color = MapColors.enemy, label = "HP",
                // Token i (from the top) is full when hp >= maxHp - i. Tapping it sets hp so it is the top full one;
                // tapping the top full one again empties it.
                onTap = { i -> onSetHp(if (p.hp == p.maxHp - i) p.maxHp - i - 1 else p.maxHp - i) },
            )
        }
        // Stats text box.
        Column(
            Modifier
                .fillMaxWidth()
                .background(parchment, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
        ) {
            Text("Attack ${p.attack} · Armor ${p.armor}", color = ink, style = MaterialTheme.typography.labelMedium)
            Text("XP ${p.xp} · AP ${p.points}/${p.maxPoints} · HP ${p.hp}/${p.maxHp}", color = ink, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** A column of round tokens: the bottom [filled] are full, the ones above are used up (hollow), so they go down from the top. */
@Composable
private fun TokenColumn(total: Int, filled: Int, color: androidx.compose.ui.graphics.Color, label: String, onTap: ((Int) -> Unit)? = null) {
    // Shrink the tokens when there are many, so the column still fits beside the picture.
    val size = when {
        total <= 8 -> 11.dp
        total <= 11 -> 8.dp
        else -> 6.dp
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelSmall)
        for (i in 0 until total) {
            val full = i >= total - filled
            var m = Modifier.size(size)
            if (onTap != null) m = m.clickable { onTap(i) }
            Box(
                if (full) m.background(color, CircleShape)
                else m.background(androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                    .border(1.dp, color.copy(alpha = 0.7f), CircleShape),
            )
        }
    }
}

/** Commands for the tapped door or square, shown in a small card next to it on the map. */
@Composable
private fun PlayPopup(vm: AppViewModel, level: Level) {
    val ex = vm.exploration ?: return
    val doorIndex = vm.playDoor
    val door = doorIndex?.let { level.doors.getOrNull(it) }
    val searchCell = vm.playSearchCell
    if (door == null && searchCell == null) return
    androidx.compose.material3.ElevatedCard(
        Modifier
            .width(280.dp)
            // Swallow taps on the card so they don't select something on the map underneath.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        Column(
            Modifier
                .heightIn(max = 340.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 4.dp, bottom = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (door != null) "Door" else "Square",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::clearPlaySelection) { Icon(Icons.Default.Close, "Close") }
            }
            Column(Modifier.padding(end = 8.dp)) {
                if (door != null && doorIndex != null) {
                    val isOpen = doorIndex in ex.openDoors
                    val trapKnown = door.trapped && doorIndex in ex.knownDoorTraps && doorIndex !in ex.spentDoorTraps
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DoorSymbol(door.type, trapKnown)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Between #${door.a} and #${door.b}" + when (door.type) {
                                DoorType.NORMAL -> ""
                                DoorType.HIDDEN -> " (secret door)"
                                DoorType.LOCKED -> " (locked)"
                            } + if (isOpen) " · open" else " · closed",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    val locked = vm.isLockedForPlay(doorIndex)
                    if (locked && !isOpen) {
                        Text(
                            "Locked. Make the break-door throw at the table, then tap the result.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (trapKnown) {
                        Text("This door is trapped.", style = MaterialTheme.typography.bodySmall, color = MapColors.doorTrap)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        val spot = vm.doorSpotFor(doorIndex)
                        fun ap(cost: Int) = vm.costAt(spot, cost)?.let { " · $it AP" } ?: ""
                        if (isOpen) {
                            OutlinedButton(onClick = { vm.setPlayDoorOpen(false) }) { Text("Close door${ap(ActionCost.CLOSE_DOOR)}") }
                        } else if (locked) {
                            Button(onClick = { vm.tryUnlock(true) }) { Text("Forced open${ap(ActionCost.UNLOCK)}") }
                            OutlinedButton(onClick = { vm.tryUnlock(false) }) { Text("Lock held${ap(ActionCost.UNLOCK)}") }
                        } else {
                            Button(onClick = { vm.setPlayDoorOpen(true) }) { Text("${vm.activePlayerName} opens${ap(ActionCost.OPEN_DOOR)}") }
                        }
                        if (trapKnown && !isOpen) {
                            OutlinedButton(onClick = vm::disarmPlayDoorTrap) { Text("Trap disarmed${ap(ActionCost.UNLOCK)}") }
                        }
                    }
                } else if (searchCell != null) {
                    TileDescription(vm, level, ex, searchCell)
                    var chanceText by remember { mutableStateOf(vm.searchChance.toString()) }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        OutlinedTextField(
                            value = chanceText,
                            onValueChange = { t ->
                                chanceText = t.filter { it.isDigit() }.take(3)
                                chanceText.toIntOrNull()?.let { vm.searchChance = it.coerceIn(0, 100) }
                            },
                            label = { Text("Success %") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(110.dp),
                        )
                        Button(onClick = vm::search, enabled = chanceText.toIntOrNull() != null) {
                            Icon(Icons.Default.Search, null)
                            Spacer(Modifier.width(4.dp))
                            Text("${vm.activePlayerName} searches" +
                                (vm.searchSpotFor(searchCell)?.let { vm.costAt(it, ActionCost.SEARCH) }?.let { " · $it AP" } ?: ""))
                        }
                    }
                    if (vm.lastSearchCell == searchCell) vm.lastSearch?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/** A player's coloured disc with their number, as on the map. */
@Composable
fun PlayerDot(color: Int, label: String, sizeDp: Int = 24) {
    Box(
        Modifier
            .size(sizeDp.dp)
            .background(androidx.compose.ui.graphics.Color.White, CircleShape)
            .padding(2.dp)
            .background(MapColors.player(color), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = MapColors.onPlayer(color),
            style = if (sizeDp >= 24) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
        )
    }
}

/** What the players can see on the selected square and in its room (hidden things stay hidden). */
@Composable
private fun TileDescription(vm: AppViewModel, level: Level, ex: Exploration, cell: Pair<Int, Int>) {
    val (x, y) = cell
    val card = level.cardAt(x, y) ?: return
    val defs = vm.contentLookup
    val type = vm.cardTypeLookup[card.typeId]
    val role = when (card.role) {
        RoomRole.ENTRANCE -> " · Entrance"
        RoomRole.EXIT -> " · Exit"
        RoomRole.NORMAL -> ""
    }
    val kind = if (card.kind == CardKind.HALLWAY) "Corridor" else "Room"
    Text(
        "#${card.id} · ${type?.name ?: kind} (${card.w}×${card.h})$role",
        style = MaterialTheme.typography.titleSmall,
    )
    val visible = level.contents.filter { it.cardId == card.id && Explorer.isContentVisible(ex, it, defs[it.defId]?.kind) }
    val here = visible.firstOrNull { it.x == x && it.y == y }
    if (here != null) {
        val def = defs[here.defId]
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(kindColor(def?.kind), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                "This square: ${def?.name ?: here.defId}" +
                    (def?.let { " (${kindName(it.kind)}, strength ${it.strength})" } ?: "") +
                    if (here.id in ex.sprungTraps) ", sprung" else "",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    } else {
        Text("This square: empty, as far as anyone can see.", style = MaterialTheme.typography.bodyMedium)
    }
    val standing = ex.playerAt(cell)
    val active = ex.active
    when {
        standing != null && standing.id == ex.activePlayer ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                PlayerDot(standing.color, standing.id.toString(), sizeDp = 18)
                Spacer(Modifier.width(6.dp))
                Text("${standing.name} is here and acts next.", style = MaterialTheme.typography.bodySmall)
            }
        standing != null ->
            Text("${standing.name} is standing here.", style = MaterialTheme.typography.bodySmall)
        active != null ->
            OutlinedButton(onClick = vm::moveActiveHere, modifier = Modifier.padding(top = 2.dp)) {
                PlayerDot(active.color, active.id.toString(), sizeDp = 18)
                Spacer(Modifier.width(6.dp))
                Text("Move ${active.name} here" + (vm.moveCostTo(cell)?.let { " · $it AP" } ?: ""))
            }
    }
    if (here != null && defs[here.defId]?.kind == ContentKind.ENEMY && active != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
            val cost = vm.attackSpotFor(cell)?.let { vm.costAt(it, ActionCost.ATTACK) }
            Button(onClick = vm::attack) { Text("${active.name} attacks" + (cost?.let { " · $it AP" } ?: "")) }
            OutlinedButton(onClick = vm::markDefeated) { Text("Defeated") }
        }
    }
    val others = visible.filter { it !== here }
    if (others.isNotEmpty()) {
        Text(
            "Also in this ${kind.lowercase()}: " + others.joinToString { p ->
                defs[p.defId]?.let { "${it.name} (${it.strength})" } ?: p.defId
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val doors = Explorer.visibleDoors(level, ex).filter { level.doors[it].connects(card.id) }
    if (doors.isNotEmpty()) {
        Text(
            "Doors: " + doors.joinToString { i ->
                val d = level.doors[i]
                val tags = listOfNotNull(
                    if (i in ex.openDoors) "open" else "closed",
                    if (d.type == DoorType.LOCKED) "locked" else null,
                    if (d.type == DoorType.HIDDEN) "secret" else null,
                    if (d.trapped && i in ex.knownDoorTraps && i !in ex.spentDoorTraps) "trapped" else null,
                )
                "to #${d.other(card.id)} (${tags.joinToString(", ")})"
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun kindName(kind: ContentKind) = when (kind) {
    ContentKind.ENEMY -> "monster"
    ContentKind.REWARD -> "reward"
    ContentKind.TRAP -> "trap"
}

@Composable
private fun DoorRow(vm: AppViewModel, door: Door, fromCardId: Int) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.CenterVertically)) {
            DoorSymbol(door.type, door.trapped)
            Spacer(Modifier.width(4.dp))
            Text("To #${door.other(fromCardId)}", style = MaterialTheme.typography.bodyMedium)
        }
        DoorType.entries.forEach { t ->
            FilterChip(
                selected = door.type == t,
                onClick = { vm.setDoor(door, type = t) },
                label = { Text(doorTypeLabel(t)) },
            )
        }
        FilterChip(
            selected = door.trapped,
            onClick = { vm.setDoor(door, trapped = !door.trapped) },
            label = { Text("Trap") },
        )
    }
}

fun doorTypeLabel(t: DoorType) = when (t) {
    DoorType.NORMAL -> "Normal"
    DoorType.HIDDEN -> "Hidden"
    DoorType.LOCKED -> "Locked"
}

/** The same door symbol as on the map, at legend size. */
@Composable
private fun DoorSymbol(type: DoorType, trapped: Boolean) {
    Canvas(Modifier.size(width = 28.dp, height = 14.dp)) {
        val cell = size.width
        // With a trap triangle the symbol is wider on the right, so shift it left to centre it.
        val shift = if (trapped) cell * 0.135f else 0f
        drawDoor(Offset(size.width / 2 - shift, size.height / 2), horizontalWall = true, cell = cell, type = type, trapped = trapped)
    }
}

@Composable
private fun AddContentButton(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(4.dp))
            Text("Add monster / reward / trap")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ContentKind.entries.forEach { kind ->
                val defs = vm.config.contentDefs.filter { it.kind == kind }
                if (defs.isNotEmpty()) {
                    Text(
                        kindLabel(kind),
                        style = MaterialTheme.typography.labelMedium,
                        color = kindColor(kind),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    defs.forEach { d ->
                        DropdownMenuItem(
                            text = { Text("${d.name} (${d.strength})") },
                            onClick = { vm.addContentToSelectedCard(d.id); open = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendRow(level: Level) {
    val rooms = level.cards.count { it.kind == CardKind.ROOM }
    val halls = level.cards.size - rooms
    Text(
        "${level.cards.size} cards ($rooms rooms, $halls corridors) · ${level.doors.size} doors " +
            "(${level.doors.count { it.type == DoorType.HIDDEN }} hidden, " +
            "${level.doors.count { it.type == DoorType.LOCKED }} locked, " +
            "${level.doors.count { it.trapped }} trapped) · " +
            "${level.exits.size} exit(s) · ${level.contents.size} tokens · seed ${level.seed}",
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
        LegendDot(MapColors.entrance, "Entrance")
        LegendDot(MapColors.exit, "Exit")
        LegendDot(MapColors.enemy, "Monster")
        LegendDot(MapColors.reward, "Reward")
        LegendDot(MapColors.trap, "Trap")
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
        LegendDoor(DoorType.NORMAL, false, "Door")
        LegendDoor(DoorType.HIDDEN, false, "Hidden (found by searching)")
        LegendDoor(DoorType.LOCKED, false, "Locked (break door)")
        LegendDoor(DoorType.NORMAL, true, "Trapped")
    }
}

@Composable
private fun LegendDoor(type: DoorType, trapped: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        DoorSymbol(type, trapped)
        Spacer(Modifier.width(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun LegendDot(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

fun kindLabel(kind: ContentKind) = when (kind) {
    ContentKind.ENEMY -> "Monsters"
    ContentKind.REWARD -> "Rewards"
    ContentKind.TRAP -> "Traps"
}

// ---------------------------------------------------------------- generate sheet

@Composable
private fun GenerateSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val s = vm.config.settings
    val totalCards = vm.config.cardTypes.sumOf { it.count }
    fun set(f: (GeneratorSettings) -> GeneratorSettings) = vm.updateSettings(f(s))

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text("Generate level", style = MaterialTheme.typography.titleLarge)
            Text(
                "$totalCards room cards in your box",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            SliderRow("Cards in level", s.targetCards, 1..totalCards.coerceAtLeast(1)) { v -> set { it.copy(targetCards = v) } }
            SliderRow("Exits", s.exitCount, 1..4) { v -> set { it.copy(exitCount = v) } }
            SliderRow("Extra connections (loops)", s.extraConnections, 0..6) { v -> set { it.copy(extraConnections = v) } }
            SliderRow("Branching", s.branching, 0..100, suffix = "%",
                hint = "Low = long winding path, high = many side rooms") { v -> set { it.copy(branching = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SliderRow("Monsters", s.enemyCount, 0..20) { v -> set { it.copy(enemyCount = v) } }
            SliderRow("Rewards", s.rewardCount, 0..12) { v -> set { it.copy(rewardCount = v) } }
            SliderRow("Traps", s.trapCount, 0..10) { v -> set { it.copy(trapCount = v) } }
            SliderRow("Difficulty", s.difficulty, 1..5) { v -> set { it.copy(difficulty = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SliderRow("Hidden doors", s.hiddenDoorChance, 0..100, suffix = "%",
                hint = "Chance per door. Never on the way to an exit") { v -> set { it.copy(hiddenDoorChance = v) } }
            SliderRow("Locked doors", s.lockedDoorChance, 0..100, suffix = "%",
                hint = "Chance per door. Opened with a break-door throw") { v -> set { it.copy(lockedDoorChance = v) } }
            SliderRow("Trapped doors", s.trappedDoorChance, 0..100, suffix = "%",
                hint = "Chance per door, any type. May hurt whoever opens it") { v -> set { it.copy(trappedDoorChance = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SwitchRow("Strongest monster guards the exit", s.guardExit) { v -> set { it.copy(guardExit = v) } }
            SwitchRow("Safe entrance (no monsters, traps or trapped doors)", s.safeEntrance) { v -> set { it.copy(safeEntrance = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            var seedText by remember { mutableStateOf(s.seed?.toString() ?: "") }
            OutlinedTextField(
                value = seedText,
                onValueChange = { t ->
                    seedText = t.filter { it.isDigit() || it == '-' }
                    set { it.copy(seed = seedText.toLongOrNull()) }
                },
                label = { Text("Seed (empty = random)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { vm.generate(); onDismiss() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text("New layout")
                }
                OutlinedButton(
                    onClick = { vm.rerollContent(); onDismiss() },
                    enabled = vm.level != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Star, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Re-roll tokens & doors")
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Int,
    range: IntRange,
    suffix: String = "",
    hint: String? = null,
    onChange: (Int) -> Unit,
) {
    val v = value.coerceIn(range.first, range.last)
    Column(Modifier.padding(vertical = 2.dp)) {
        Row {
            Text(label, modifier = Modifier.weight(1f))
            Text("$v$suffix", style = MaterialTheme.typography.labelLarge)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
        if (range.last > range.first) {
            androidx.compose.material3.Slider(
                value = v.toFloat(),
                onValueChange = { onChange(Math.round(it)) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = (range.last - range.first - 1).coerceIn(0, 100),
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
