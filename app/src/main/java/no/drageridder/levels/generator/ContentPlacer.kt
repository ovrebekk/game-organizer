package no.drageridder.levels.generator

import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.PlacedCard
import no.drageridder.levels.model.PlacedContent
import no.drageridder.levels.model.RoomRole
import kotlin.math.abs
import kotlin.random.Random

/**
 * Places enemies, rewards and traps on an existing layout.
 *
 * Difficulty rises with distance from the entrance: shallow cards get weak enemies,
 * deep cards strong ones, and (optionally) the strongest enemy guards the main exit.
 * Rewards favour dead ends and guarded rooms; traps favour corridors.
 * Never uses more tokens of a type than the box holds.
 */
class ContentPlacer(
    private val defs: List<ContentDef>,
    private val settings: GeneratorSettings,
    private val rnd: Random = Random(settings.seed ?: Random.nextLong()),
) {
    private val warnings = mutableListOf<String>()
    private val remaining = defs.filter { it.count > 0 }.associate { it.id to it.count }.toMutableMap()
    private val defById = defs.associateBy { it.id }
    private val placed = mutableListOf<PlacedContent>()
    private lateinit var level: Level
    private lateinit var depth: Map<Int, Int>
    private var maxDepth = 1

    fun place(input: Level): GenerationResult {
        level = input.copy(contents = emptyList())
        depth = level.depths()
        maxDepth = (depth.values.maxOrNull() ?: 1).coerceAtLeast(1)

        if (settings.guardExit && settings.enemyCount > 0) guardMainExit()
        val enemiesLeft = settings.enemyCount - placed.count { kindOf(it) == ContentKind.ENEMY }
        repeat(enemiesLeft.coerceAtLeast(0)) { placeOne(ContentKind.ENEMY) }
        repeat(settings.rewardCount.coerceAtLeast(0)) { placeOne(ContentKind.REWARD) }
        repeat(settings.trapCount.coerceAtLeast(0)) { placeOne(ContentKind.TRAP) }

        report(ContentKind.ENEMY, settings.enemyCount, "enemies")
        report(ContentKind.REWARD, settings.rewardCount, "rewards")
        report(ContentKind.TRAP, settings.trapCount, "traps")
        return GenerationResult(level.copy(contents = placed.toList()), warnings.toList())
    }

    private fun kindOf(c: PlacedContent) = defById[c.defId]?.kind

    private fun report(kind: ContentKind, wanted: Int, label: String) {
        val got = placed.count { kindOf(it) == kind }
        if (got < wanted) warnings += "Placed $got of $wanted $label (not enough tokens or free squares)."
    }

    private fun t(card: PlacedCard): Double = (depth[card.id] ?: 0).toDouble() / maxDepth

    private fun freeCells(card: PlacedCard): List<Pair<Int, Int>> =
        card.cells().filter { (x, y) -> placed.none { it.x == x && it.y == y } }

    private fun countIn(card: PlacedCard, kind: ContentKind) =
        placed.count { it.cardId == card.id && kindOf(it) == kind }

    private fun put(def: ContentDef, card: PlacedCard): Boolean {
        val free = freeCells(card)
        if (free.isEmpty()) return false
        val (x, y) = free.random(rnd)
        placed += PlacedContent(placed.size, def.id, card.id, x, y)
        remaining[def.id] = remaining.getValue(def.id) - 1
        return true
    }

    private fun available(kind: ContentKind) =
        defs.filter { it.kind == kind && (remaining[it.id] ?: 0) > 0 }

    private fun guardMainExit() {
        val exit = level.exits.maxByOrNull { depth[it.id] ?: 0 } ?: return
        val boss = available(ContentKind.ENEMY).maxByOrNull { it.strength } ?: return
        if (put(boss, exit)) return
        // Exit card full (e.g. 1x1 with something on it): guard the card in front of it.
        val before = level.neighbors(exit.id).mapNotNull { level.card(it) }
            .filter { it.role != RoomRole.ENTRANCE }
            .maxByOrNull { depth[it.id] ?: 0 } ?: return
        put(boss, before)
    }

    /** The strength we'd like to see at this depth, on the scale of the defs of this kind. */
    private fun desiredStrength(kind: ContentKind, card: PlacedCard): Double {
        val strengths = defs.filter { it.kind == kind }.map { it.strength }
        val lo = strengths.minOrNull() ?: 1
        val hi = strengths.maxOrNull() ?: 1
        val diff = (settings.difficulty.coerceIn(1, 5) - 3) / 4.0 // -0.5 .. +0.5
        val f = (t(card) * 0.85 + diff + (rnd.nextDouble() - 0.5) * 0.35).coerceIn(0.0, 1.0)
        return lo + f * (hi - lo)
    }

    private fun cardWeight(kind: ContentKind, card: PlacedCard): Double {
        if (freeCells(card).isEmpty()) return 0.0
        val isEntrance = card.role == RoomRole.ENTRANCE
        val deadEnd = level.neighbors(card.id).size == 1 && card.role == RoomRole.NORMAL
        val tc = t(card)
        return when (kind) {
            ContentKind.ENEMY -> {
                if (isEntrance && settings.safeEntrance) return 0.0
                var w = if (card.kind == CardKind.ROOM) 3.0 else 1.0
                w *= 0.4 + tc
                w *= card.area.coerceAtMost(6) / 2.0
                w / (1 + countIn(card, ContentKind.ENEMY) * 1.5)
            }
            ContentKind.REWARD -> {
                var w = 1.0
                if (deadEnd) w *= 3.0
                if (countIn(card, ContentKind.ENEMY) > 0) w *= 2.0
                if (card.kind == CardKind.HALLWAY) w *= 0.4
                if (isEntrance) w *= 0.2
                w *= 0.4 + tc
                w / (1 + countIn(card, ContentKind.REWARD) * 2.0)
            }
            ContentKind.TRAP -> {
                if (isEntrance && settings.safeEntrance) return 0.0
                var w = if (card.kind == CardKind.HALLWAY) 3.0 else 1.0
                if (card.role == RoomRole.EXIT) w *= 0.5
                w *= 0.5 + tc
                w / (1 + countIn(card, ContentKind.TRAP) * 3.0)
            }
        }
    }

    private fun placeOne(kind: ContentKind): Boolean {
        if (available(kind).isEmpty()) return false
        val card = rnd.weightedPick(level.cards) { cardWeight(kind, it) } ?: return false
        if (cardWeight(kind, card) <= 0.0) return false
        val want = desiredStrength(kind, card)
        val options = available(kind)
        val closest = options.minOf { abs(it.strength - want) }
        val def = options.filter { abs(it.strength - want) - closest < 0.51 }.random(rnd)
        return put(def, card)
    }
}

/** Manual edits used by the UI. All functions return a new Level (or the same if the edit is invalid). */
object LevelEditor {
    fun moveContent(level: Level, contentId: Int, x: Int, y: Int): Level {
        val card = level.cardAt(x, y) ?: return level
        if (level.contentAt(x, y) != null) return level
        return level.copy(contents = level.contents.map {
            if (it.id == contentId) it.copy(cardId = card.id, x = x, y = y) else it
        })
    }

    fun addContent(level: Level, defId: String, x: Int, y: Int): Level {
        val card = level.cardAt(x, y) ?: return level
        if (level.contentAt(x, y) != null) return level
        val id = (level.contents.maxOfOrNull { it.id } ?: -1) + 1
        return level.copy(contents = level.contents + PlacedContent(id, defId, card.id, x, y))
    }

    /** Adds to the first free square of [cardId]. */
    fun addContentToCard(level: Level, defId: String, cardId: Int): Level {
        val card = level.card(cardId) ?: return level
        val cell = card.cells().firstOrNull { (x, y) -> level.contentAt(x, y) == null } ?: return level
        return addContent(level, defId, cell.first, cell.second)
    }

    fun removeContent(level: Level, contentId: Int): Level =
        level.copy(contents = level.contents.filterNot { it.id == contentId })

    fun changeContentType(level: Level, contentId: Int, defId: String): Level =
        level.copy(contents = level.contents.map { if (it.id == contentId) it.copy(defId = defId) else it })

    /** Only one entrance: making a card the entrance turns the old one into a normal card. */
    fun setRole(level: Level, cardId: Int, role: RoomRole): Level =
        level.copy(cards = level.cards.map {
            when {
                it.id == cardId -> it.copy(role = role)
                role == RoomRole.ENTRANCE && it.role == RoomRole.ENTRANCE -> it.copy(role = RoomRole.NORMAL)
                else -> it
            }
        })

    /** Re-roll monsters/rewards/traps and door types, keeping the layout. */
    fun rerollContent(level: Level, defs: List<ContentDef>, settings: GeneratorSettings, seed: Long): GenerationResult {
        val r = ContentPlacer(defs, settings, Random(seed)).place(level)
        return r.copy(level = DoorPlacer(settings, Random(seed xor 0x2545F4914F6CDD1DL)).place(r.level))
    }

    /** Change the type and/or trap of the door at the same place as [door]. */
    fun setDoor(level: Level, door: Door, type: DoorType = door.type, trapped: Boolean = door.trapped): Level =
        level.copy(doors = level.doors.map { if (it.samePlace(door)) it.copy(type = type, trapped = trapped) else it })
}
