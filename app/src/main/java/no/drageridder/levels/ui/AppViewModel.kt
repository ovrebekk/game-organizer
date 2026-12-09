package no.drageridder.levels.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import no.drageridder.levels.data.AppConfig
import no.drageridder.levels.data.SavedLevel
import no.drageridder.levels.data.Storage
import no.drageridder.levels.generator.LevelEditor
import no.drageridder.levels.generator.LevelGenerator
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.CardType
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Defaults
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.ActionCost
import no.drageridder.levels.model.Exploration
import no.drageridder.levels.model.Explorer
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.RoomRole
import java.util.UUID
import kotlin.random.Random

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = Storage(app)

    var config by mutableStateOf(storage.loadConfig())
        private set

    var level by mutableStateOf<Level?>(null)
        private set

    /** Id of the saved file the current level came from / was saved to. */
    var levelId by mutableStateOf<String?>(null)
        private set

    var unsaved by mutableStateOf(false)
        private set

    /** Types the current level was made with (from a saved file); merged with the live config for lookups. */
    private var snapshotTypes: List<CardType> = emptyList()
    private var snapshotDefs: List<ContentDef> = emptyList()

    var selectedCardId by mutableStateOf<Int?>(null)
        private set
    var selectedContentId by mutableStateOf<Int?>(null)
        private set

    var savedLevels by mutableStateOf(storage.listLevels())
        private set

    /** One-shot message for the snackbar. */
    var message by mutableStateOf<String?>(null)

    private val undoStack = ArrayDeque<Level>()
    var canUndo by mutableStateOf(false)
        private set

    val cardTypeLookup: Map<String, CardType>
        get() = (snapshotTypes + config.cardTypes).associateBy { it.id }

    val contentLookup: Map<String, ContentDef>
        get() = (snapshotDefs + config.contentDefs).associateBy { it.id }

    // ------------------------------------------------------------ config

    private fun updateConfig(c: AppConfig) {
        config = c
        storage.saveConfig(c)
    }

    fun updateSettings(s: GeneratorSettings) = updateConfig(config.copy(settings = s))

    fun updateCardType(t: CardType) =
        updateConfig(config.copy(cardTypes = config.cardTypes.map { if (it.id == t.id) t else it }))

    fun addCardType() {
        val t = CardType("card-" + UUID.randomUUID().toString().take(8), "New room 2x2", 2, 2, 1, CardKind.ROOM)
        updateConfig(config.copy(cardTypes = config.cardTypes + t))
    }

    fun deleteCardType(id: String) =
        updateConfig(config.copy(cardTypes = config.cardTypes.filterNot { it.id == id }))

    fun updateContentDef(d: ContentDef) =
        updateConfig(config.copy(contentDefs = config.contentDefs.map { if (it.id == d.id) d else it }))

    fun addContentDef(kind: ContentKind) {
        val name = when (kind) {
            ContentKind.ENEMY -> "New monster"
            ContentKind.REWARD -> "New reward"
            ContentKind.TRAP -> "New trap"
        }
        val d = ContentDef("def-" + UUID.randomUUID().toString().take(8), name, kind, 1, 1)
        updateConfig(config.copy(contentDefs = config.contentDefs + d))
    }

    fun deleteContentDef(id: String) =
        updateConfig(config.copy(contentDefs = config.contentDefs.filterNot { it.id == id }))

    fun resetCardsToDefaults() = updateConfig(config.copy(cardTypes = Defaults.cardTypes))
    fun resetContentToDefaults() = updateConfig(config.copy(contentDefs = Defaults.contentDefs))

    // ------------------------------------------------------------ generation

    fun generate() {
        val name = level?.name?.takeIf { levelId == null } ?: "Level ${savedLevels.size + 1}"
        val result = LevelGenerator(config.cardTypes, config.settings).generate(name, config.contentDefs)
        snapshotTypes = emptyList()
        snapshotDefs = emptyList()
        levelId = null
        setLevel(result.level, recordUndo = level != null)
        clearSelection()
        message = result.warnings.firstOrNull()?.let {
            if (result.warnings.size > 1) "$it (+${result.warnings.size - 1} more)" else it
        }
    }

    fun rerollContent() {
        val l = level ?: return
        val result = LevelEditor.rerollContent(l, config.contentDefs, config.settings, Random.nextLong())
        setLevel(result.level)
        clearSelection()
        message = result.warnings.firstOrNull()
    }

    private fun setLevel(l: Level, recordUndo: Boolean = true) {
        stopPlay()
        val old = level
        if (recordUndo && old != null) {
            undoStack.addLast(old)
            if (undoStack.size > 50) undoStack.removeFirst()
        }
        canUndo = undoStack.isNotEmpty()
        level = l
        unsaved = true
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        stopPlay()
        level = prev
        canUndo = undoStack.isNotEmpty()
        unsaved = true
        clearSelection()
    }

    // ------------------------------------------------------------ selection + manual edits

    fun clearSelection() {
        selectedCardId = null
        selectedContentId = null
    }

    /** Tap on grid cell (x, y). */
    fun tapCell(x: Int, y: Int) {
        val l = level ?: return
        val content = l.contentAt(x, y)
        val card = l.cardAt(x, y)
        val moving = selectedContentId
        when {
            // A content is selected and we tap an empty square of a card: move it there.
            moving != null && content == null && card != null -> {
                setLevel(LevelEditor.moveContent(l, moving, x, y))
                selectedContentId = null
                selectedCardId = card.id
            }
            content != null -> {
                selectedContentId = if (selectedContentId == content.id) null else content.id
                selectedCardId = content.cardId
            }
            card != null -> {
                selectedContentId = null
                selectedCardId = card.id
            }
            else -> clearSelection()
        }
    }

    fun addContentToSelectedCard(defId: String) {
        val l = level ?: return
        val cardId = selectedCardId ?: return
        val next = LevelEditor.addContentToCard(l, defId, cardId)
        if (next === l) message = "No free square on this card" else setLevel(next)
    }

    fun deleteContent(id: Int) {
        val l = level ?: return
        setLevel(LevelEditor.removeContent(l, id))
        if (selectedContentId == id) selectedContentId = null
    }

    fun changeContentType(id: Int, defId: String) {
        val l = level ?: return
        setLevel(LevelEditor.changeContentType(l, id, defId))
    }

    fun setRole(cardId: Int, role: RoomRole) {
        val l = level ?: return
        setLevel(LevelEditor.setRole(l, cardId, role))
    }

    fun setDoor(door: Door, type: DoorType = door.type, trapped: Boolean = door.trapped) {
        val l = level ?: return
        setLevel(LevelEditor.setDoor(l, door, type, trapped))
    }

    fun rename(name: String) {
        val l = level ?: return
        setLevel(l.copy(name = name.ifBlank { l.name }))
    }

    // ------------------------------------------------------------ play mode (step-by-step exploration)

    /** Non-null while playing: the map is unveiled step by step. */
    var exploration by mutableStateOf<Exploration?>(null)
        private set

    /** Selected door (index into level.doors) in play mode. */
    var playDoor by mutableStateOf<Int?>(null)
        private set

    /** Centre of the 3×3 search area in play mode. */
    var playSearchCell by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** Success chance for searches, in percent. Kept between searches. */
    var searchChance by mutableStateOf(50)

    /** Result of the last search, shown in the play panel. */
    var lastSearch by mutableStateOf<String?>(null)
        private set

    /** Square the last search was centred on, so its result can be shown in that square's popup. */
    var lastSearchCell by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** One-shot "trap triggered" alert. */
    var trapAlert by mutableStateOf<String?>(null)

    val playing: Boolean get() = exploration != null

    /** Number of players for the next game (2–6). Kept between games. */
    var playerCount by mutableStateOf(4)

    /** Action points each player gets per round in the next game. Kept between games. */
    var actionPoints by mutableStateOf(ActionCost.DEFAULT_POINTS)

    fun startPlay(players: Int = playerCount, points: Int = actionPoints) {
        val l = level ?: return
        playerCount = players.coerceIn(2, Explorer.MAX_PLAYERS)
        actionPoints = points.coerceIn(1, 20)
        clearSelection()
        exploration = Explorer.start(l, playerCount, actionPoints)
        playDoor = null
        playSearchCell = null
        lastSearch = null
        lastSearchCell = null
        trapAlert = null
    }

    fun stopPlay() {
        exploration = null
        playDoor = null
        playSearchCell = null
        lastSearch = null
        lastSearchCell = null
        trapAlert = null
    }

    /** Tap in play mode at grid point (gx, gy), in fractions of a square. */
    fun playTap(gx: Float, gy: Float) {
        val l = level ?: return
        val ex = exploration ?: return
        val door = Explorer.doorNear(l, ex, gx, gy)
        if (door != null) {
            playDoor = if (playDoor == door) null else door
            playSearchCell = null
            return
        }
        val cx = kotlin.math.floor(gx).toInt()
        val cy = kotlin.math.floor(gy).toInt()
        val card = l.cardAt(cx, cy)
        playDoor = null
        val cell = cx to cy
        val standing = ex.playerAt(cell)
        if (standing != null && standing.id != ex.activePlayer) {
            // Tapping another player makes them the one who acts.
            exploration = ex.copy(activePlayer = standing.id)
            playSearchCell = cell
            return
        }
        playSearchCell = if (card != null && card.id in ex.revealedCards && playSearchCell != cell) cell else null
    }

    fun selectPlayer(id: Int) {
        val ex = exploration ?: return
        if (ex.player(id) != null) exploration = ex.copy(activePlayer = id)
    }

    val activePlayerName: String get() = exploration?.active?.name ?: "The party"

    fun clearPlaySelection() {
        playDoor = null
        playSearchCell = null
    }

    /**
     * Let the active player do something that costs [cost] action points at [spot], walking there first
     * (one point per square). Returns the alerts for traps sprung on the way, or null if they can't do it,
     * in which case the reason is shown and nothing changes.
     */
    private fun act(spot: Pair<Int, Int>?, cost: Int, purpose: String): List<String>? {
        val l = level ?: return null
        val ex = exploration ?: return null
        val p = ex.active ?: return null
        if (spot != null && spot != p.pos) {
            val r = Explorer.walk(l, ex, p.id, spot, contentLookup, extraCost = cost)
            if (!r.moved) {
                message = r.reason
                return null
            }
            exploration = Explorer.spend(r.exploration, p.id, cost)
            return r.sprung.map { c -> trapText(c.defId, "$purpose, ${p.name} stepped on") }
        }
        if (p.points < cost) {
            message = Explorer.notEnough(p, cost)
            return null
        }
        exploration = Explorer.spend(ex, p.id, cost)
        return emptyList()
    }

    private fun showAlerts(alerts: List<String>) {
        if (alerts.isNotEmpty()) trapAlert = alerts.joinToString("\n\n")
    }

    /** Points the active player needs to do a [cost]-point action at [spot], walk included. Null if they can't get there. */
    fun costAt(spot: Pair<Int, Int>?, cost: Int): Int? {
        val l = level ?: return null
        val ex = exploration ?: return null
        val p = ex.active ?: return null
        if (spot == null || spot == p.pos) return cost
        return Explorer.moveCost(l, ex, p.id, spot, contentLookup)?.plus(cost)
    }

    fun moveCostTo(cell: Pair<Int, Int>): Int? = costAt(cell, 0)

    fun searchSpotFor(cell: Pair<Int, Int>): Pair<Int, Int>? {
        val l = level ?: return null
        val ex = exploration ?: return null
        return Explorer.searchSpot(l, ex, cell.first, cell.second, ex.activePlayer, contentLookup)
    }

    fun attackSpotFor(cell: Pair<Int, Int>): Pair<Int, Int>? {
        val l = level ?: return null
        val ex = exploration ?: return null
        return Explorer.attackSpot(l, ex, ex.activePlayer, cell, contentLookup)
    }

    /** Where the active player stands to use door [i]. Null if they can't get to it. */
    fun doorSpotFor(i: Int): Pair<Int, Int>? {
        val l = level ?: return null
        val ex = exploration ?: return null
        return Explorer.doorApproach(l, ex, i, ex.activePlayer, contentLookup)
    }

    private fun trapText(defId: String, lead: String): String {
        val def = contentLookup[defId]
        val name = def?.name ?: defId
        val effect = def?.effect?.trim().orEmpty().ifEmpty {
            "Resolve the ${name.lowercase()} (strength ${def?.strength ?: "?"}) by the game's rules."
        }
        return "$lead a hidden ${name.lowercase()}! $effect"
    }

    fun search() {
        val l = level ?: return
        val cell = playSearchCell ?: return
        val spot = searchSpotFor(cell) ?: run { message = "${activePlayerName} can't get to a free square there"; return }
        val alerts = act(spot, ActionCost.SEARCH, "On the way to search") ?: return
        val ex = exploration ?: return
        lastSearchCell = cell
        val roll = Random.nextInt(1, 101)
        val r = Explorer.search(l, ex, cell.first, cell.second, searchChance, roll, contentLookup)
        exploration = r.exploration
        lastSearch = "${activePlayerName} searched. " + r.describe()
        showAlerts(alerts)
    }

    /** Move the active player to the selected square by hand. */
    fun moveActiveHere() {
        val cell = playSearchCell ?: return
        val alerts = act(cell, 0, "Walking there") ?: return
        playSearchCell = null
        showAlerts(alerts)
    }

    /** The active player attacks the monster on the selected square. The fight itself happens at the table. */
    fun attack() {
        val l = level ?: return
        val cell = playSearchCell ?: return
        val target = l.contentAt(cell.first, cell.second) ?: return
        val spot = attackSpotFor(cell) ?: run { message = "${activePlayerName} can't get next to it"; return }
        val alerts = act(spot, ActionCost.ATTACK, "On the way to attack") ?: return
        val name = contentLookup[target.defId]?.name ?: "the monster"
        message = "${activePlayerName} attacks the $name. Resolve the fight at the table."
        showAlerts(alerts)
    }

    /** Take a monster off the map once the players have beaten it. Costs nothing. */
    fun markDefeated() {
        val l = level ?: return
        val ex = exploration ?: return
        val cell = playSearchCell ?: return
        val target = l.contentAt(cell.first, cell.second) ?: return
        exploration = Explorer.markDefeated(ex, target.id)
    }

    /** Hit points are tracked at the table; this just records them on the player's card. */
    fun setPlayerHp(id: Int, hp: Int) {
        val ex = exploration ?: return
        exploration = Explorer.setHp(ex, id, hp)
    }

    fun nextRound() {
        val ex = exploration ?: return
        exploration = Explorer.nextRound(ex)
        message = "Round ${ex.round + 1}: everyone has their action points back"
    }

    /** Open or close the selected door. A locked door must first be forced with [tryUnlock]. */
    fun setPlayDoorOpen(open: Boolean) = useDoor(open, null)

    /** The active player tried to open the selected locked door with a break-door throw. */
    fun tryUnlock(succeeded: Boolean) = useDoor(open = true, unlockSucceeded = succeeded)

    private fun useDoor(open: Boolean, unlockSucceeded: Boolean?) {
        val l = level ?: return
        val i = playDoor ?: return
        val ex0 = exploration ?: return
        if (open == (i in ex0.openDoors)) return
        if (open && unlockSucceeded == null && isLockedForPlay(i)) {
            message = "The door is locked. It takes a break-door throw to open it."
            return
        }
        val spot = doorSpotFor(i) ?: run {
            val blocker = Explorer.doorSides(l, ex0, i).firstNotNullOfOrNull { ex0.playerAt(it) }
            message = if (blocker != null) "${blocker.name} is at the door. Pick them to use it."
            else "${activePlayerName} can't get to that door"
            return
        }
        val cost = when {
            unlockSucceeded != null -> ActionCost.UNLOCK
            open -> ActionCost.OPEN_DOOR
            else -> ActionCost.CLOSE_DOOR
        }
        val opener = activePlayerName
        val alerts = ArrayList(act(spot, cost, "On the way to the door") ?: return)
        if (unlockSucceeded == false) {
            message = "The lock held. $opener used ${ActionCost.UNLOCK} action points."
            showAlerts(alerts)
            return
        }
        val ex = exploration?.let { if (unlockSucceeded == true) it.copy(unlockedDoors = it.unlockedDoors + i) else it } ?: return
        val r = Explorer.setDoorOpen(l, ex, i, open)
        exploration = r.exploration
        playDoor = null
        if (r.trapTriggered) {
            val d = l.doors[i]
            alerts += "$opener opened the door between #${d.a} and #${d.b}. It was trapped, and the trap is triggered!"
        }
        showAlerts(alerts)
    }

    /** A locked door that hasn't been forced open yet. */
    fun isLockedForPlay(i: Int): Boolean {
        val l = level ?: return false
        val ex = exploration ?: return false
        return l.doors.getOrNull(i)?.type == DoorType.LOCKED && i !in ex.unlockedDoors
    }

    /** The active player disarms the known trap on the selected door (after a successful throw at the table). */
    fun disarmPlayDoorTrap() {
        val i = playDoor ?: return
        val spot = doorSpotFor(i) ?: run { message = "${activePlayerName} can't get to that door"; return }
        val alerts = act(spot, ActionCost.UNLOCK, "On the way to the door") ?: return
        val ex = exploration ?: return
        exploration = Explorer.disarmDoorTrap(ex, i)
        message = "Trap disarmed"
        showAlerts(alerts)
    }

    /**
     * What the players can see: revealed cards, visible doors (trap marks only where known),
     * and monsters/rewards plus any traps that have been found.
     */
    fun playView(): Level? {
        val l = level ?: return null
        val ex = exploration ?: return null
        val defs = contentLookup
        return l.copy(
            cards = l.cards.filter { it.id in ex.revealedCards },
            doors = Explorer.visibleDoors(l, ex).map { i -> playDoorView(l, ex, i) },
            contents = l.contents.filter { Explorer.isContentVisible(ex, it, defs[it.defId]?.kind) },
        )
    }

    /** The door as drawn in play mode: its trap mark only shows while the trap is known and still armed. */
    fun playDoorView(l: Level, ex: Exploration, i: Int): Door {
        val d = l.doors[i]
        return d.copy(trapped = d.trapped && i in ex.knownDoorTraps && i !in ex.spentDoorTraps)
    }

    fun playOpenDoors(): Set<Door> {
        val l = level ?: return emptySet()
        val ex = exploration ?: return emptySet()
        return ex.openDoors.map { playDoorView(l, ex, it) }.toSet()
    }

    // ------------------------------------------------------------ persistence

    fun save() {
        val l = level ?: return
        val id = levelId ?: UUID.randomUUID().toString()
        val usedTypes = l.cards.map { it.typeId }.toSet()
        val usedDefs = l.contents.map { it.defId }.toSet()
        storage.saveLevel(
            SavedLevel(
                id, System.currentTimeMillis(), l,
                cardTypeLookup.values.filter { it.id in usedTypes },
                contentLookup.values.filter { it.id in usedDefs },
            )
        )
        levelId = id
        unsaved = false
        savedLevels = storage.listLevels()
        message = "Saved \"${l.name}\""
    }

    fun open(saved: SavedLevel) {
        snapshotTypes = saved.cardTypes
        snapshotDefs = saved.contentDefs
        undoStack.clear()
        canUndo = false
        stopPlay()
        level = saved.level
        levelId = saved.id
        unsaved = false
        clearSelection()
    }

    fun deleteSaved(id: String) {
        storage.deleteLevel(id)
        if (levelId == id) levelId = null
        savedLevels = storage.listLevels()
    }

    // ------------------------------------------------------------ setup list

    /** A plain-text list of what to take out of the box, for sharing or reading at the table. */
    fun setupText(): String {
        val l = level ?: return ""
        val types = cardTypeLookup
        val defs = contentLookup
        val depth = l.depths()
        return buildString {
            appendLine(l.name)
            appendLine("Seed ${l.seed}")
            appendLine()
            appendLine("Cards (${l.cards.size}):")
            for ((typeId, n) in l.cardUsage().entries.sortedByDescending { it.value }) {
                val t = types[typeId]
                val owned = config.cardTypes.firstOrNull { it.id == typeId }?.count
                appendLine("  ${n}× ${t?.name ?: typeId}" + (owned?.let { " (of $it)" } ?: ""))
            }
            appendLine()
            appendLine("Tokens (${l.contents.size}):")
            for ((defId, n) in l.contentUsage().entries.sortedBy { defs[it.key]?.kind?.ordinal ?: 9 }) {
                appendLine("  ${n}× ${defs[defId]?.name ?: defId}")
            }
            appendLine()
            val hidden = l.doors.count { it.type == DoorType.HIDDEN }
            val locked = l.doors.count { it.type == DoorType.LOCKED }
            val trapped = l.doors.count { it.trapped }
            appendLine("Doors (${l.doors.size}): ${l.doors.size - hidden - locked} normal, $hidden hidden, " +
                "$locked locked, $trapped trapped")
            appendLine("  Hidden doors stay off the table until someone searches nearby and succeeds.")
            appendLine()
            appendLine("Rooms:")
            for (c in l.cards.sortedBy { depth[it.id] ?: 99 }) {
                val role = when (c.role) {
                    RoomRole.ENTRANCE -> " [ENTRANCE]"
                    RoomRole.EXIT -> " [EXIT]"
                    RoomRole.NORMAL -> ""
                }
                val stuff = l.contents.filter { it.cardId == c.id }.joinToString { defs[it.defId]?.name ?: it.defId }
                val links = l.doorsOf(c.id).sortedBy { it.other(c.id) }.joinToString { d ->
                    val tags = listOfNotNull(
                        when (d.type) {
                            DoorType.NORMAL -> null
                            DoorType.HIDDEN -> "hidden"
                            DoorType.LOCKED -> "locked"
                        },
                        if (d.trapped) "trapped" else null,
                    )
                    "#${d.other(c.id)}" + if (tags.isEmpty()) "" else " (${tags.joinToString(", ")})"
                }
                appendLine("  #${c.id} ${types[c.typeId]?.name ?: c.typeId}$role → $links" +
                    if (stuff.isNotEmpty()) "  ($stuff)" else "")
            }
        }
    }
}
