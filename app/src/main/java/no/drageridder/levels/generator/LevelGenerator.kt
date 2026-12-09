package no.drageridder.levels.generator

import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.CardType
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.Dir
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.PlacedCard
import no.drageridder.levels.model.RoomRole
import kotlin.random.Random

data class GenerationResult(val level: Level, val warnings: List<String>)

/**
 * Builds a level by growing a tree of cards on a square grid, starting from the entrance.
 *
 * - Only cards that exist in the inventory are used, and never more copies than the box holds.
 * - Each new card is attached through a door to an existing card, without overlapping anything.
 * - Cards keep one empty square to every card they have no door to, so borders are easy to see on
 *   the table. Only when the level can't reach its size that way may cards touch.
 * - Hallway cards only get doors on their short ends.
 * - Optional extra doors turn the tree into a graph with loops. With cards kept apart,
 *   a loop is usually closed by placing a card in a gap, with a door on each side.
 * - Exits are chosen among the cards furthest (in doors) from the entrance, spread apart.
 * - Finally [DoorPlacer] makes some doors hidden, locked or trapped.
 */
class LevelGenerator(
    private val cardTypes: List<CardType>,
    private val settings: GeneratorSettings,
) {
    private val seed: Long = settings.seed ?: Random.nextLong()
    private val rnd = Random(seed)
    private val warnings = mutableListOf<String>()

    private val cards = mutableListOf<PlacedCard>()
    private val doors = mutableListOf<Door>()
    private val occupied = HashMap<Long, Int>()
    private val remaining = cardTypes.filter { it.count > 0 && it.width > 0 && it.height > 0 }
        .associate { it.id to it.count }.toMutableMap()
    private val typeById = cardTypes.associateBy { it.id }
    /** Extra connections made so far, i.e. doors beyond those of the tree. */
    private var loopsMade = 0

    fun generate(name: String = "Level", contentDefs: List<ContentDef> = emptyList()): GenerationResult {
        val available = remaining.values.sum()
        if (available == 0) {
            return GenerationResult(Level(name, seed, emptyList(), emptyList(), emptyList()),
                listOf("No room cards available. Add cards in the Cards tab."))
        }
        var target = settings.targetCards.coerceAtLeast(1)
        if (target > available) {
            warnings += "Only $available cards in the inventory; asked for $target."
            target = available
        }

        placeEntrance()
        // Leave a few cards for the extra connections: with cards kept apart, a loop is
        // usually closed by placing a card in a gap. Whatever is left over is grown afterwards.
        val loopCards = settings.extraConnections.coerceIn(0, (target - 1) / 3)
        grow(target - loopCards)
        addLoops(target)
        grow(target)
        // Only if the cards don't fit with gaps, let them touch to reach the target.
        grow(target, allowTouching = true)
        if (cards.size < target) {
            warnings += "Could only fit ${cards.size} of $target cards with the available shapes."
        }
        val wantedLoops = settings.extraConnections.coerceAtLeast(0)
        if (loopsMade < wantedLoops) {
            warnings += "Added $loopsMade of $wantedLoops extra connections (no more suitable walls)."
        }
        assignExits(settings.exitCount)

        var level = Level(name, seed, cards.toList(), doors.toList(), emptyList())
        if (contentDefs.isNotEmpty()) {
            val placed = ContentPlacer(contentDefs, settings, Random(seed xor 0x5DEECE66DL)).place(level)
            level = placed.level
            warnings += placed.warnings
        }
        level = DoorPlacer(settings, Random(seed xor 0x2545F4914F6CDD1DL)).place(level)
        return GenerationResult(level, warnings.toList())
    }

    // ---------------------------------------------------------------- layout

    private fun key(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xffffffffL)

    private fun isFree(x: Int, y: Int, w: Int, h: Int): Boolean {
        for (cy in y until y + h) for (cx in x until x + w) if (occupied.containsKey(key(cx, cy))) return false
        return true
    }

    private fun place(type: CardType, x: Int, y: Int, rotated: Boolean, role: RoomRole = RoomRole.NORMAL): PlacedCard {
        val w = if (rotated) type.height else type.width
        val h = if (rotated) type.width else type.height
        val card = PlacedCard(cards.size, type.id, x, y, w, h, rotated, type.kind, role)
        cards += card
        for ((cx, cy) in card.cells()) occupied[key(cx, cy)] = card.id
        remaining[type.id] = remaining.getValue(type.id) - 1
        return card
    }

    private fun placeEntrance() {
        // Prefer a modest room as the entrance; fall back to anything.
        val rooms = remaining.filter { it.value > 0 && typeById.getValue(it.key).kind == CardKind.ROOM }
        val pool = rooms.ifEmpty { remaining.filter { it.value > 0 } }
        val type = weightedPick(pool.keys.toList()) { id ->
            val t = typeById.getValue(id)
            pool.getValue(id).toDouble() / (1.0 + kotlin.math.abs(t.area - 4))
        }!!.let { typeById.getValue(it) }
        place(type, 0, 0, rotated = false, role = RoomRole.ENTRANCE)
    }

    private fun doorCount(id: Int) = doors.count { it.connects(id) }

    private fun maxDoors(c: PlacedCard): Int = when {
        c.kind == CardKind.HALLWAY -> 2
        c.area == 1 -> 3
        c.area <= 4 -> 4
        else -> 5
    }

    /** Sides on which a card may have doors. Hallways: short ends only. */
    private fun allowedSides(c: PlacedCard): List<Dir> = when {
        c.kind != CardKind.HALLWAY || c.w == c.h -> Dir.entries
        c.w < c.h -> listOf(Dir.N, Dir.S)
        else -> listOf(Dir.E, Dir.W)
    }

    /** Cells of [c] lying along side [dir]. */
    private fun sideCells(c: PlacedCard, dir: Dir): List<Pair<Int, Int>> = when (dir) {
        Dir.N -> (c.x until c.x + c.w).map { it to c.y }
        Dir.S -> (c.x until c.x + c.w).map { it to c.y + c.h - 1 }
        Dir.W -> (c.y until c.y + c.h).map { c.x to it }
        Dir.E -> (c.y until c.y + c.h).map { c.x + c.w - 1 to it }
    }

    private fun pickParent(): PlacedCard? {
        val open = cards.filter { doorCount(it.id) < maxDoors(it) }
        if (open.isEmpty()) return null
        val bushy = rnd.nextInt(100) < settings.branching
        return if (bushy) {
            open[rnd.nextInt(open.size)]
        } else {
            // Continue from one of the newest cards -> long winding paths.
            val newest = open.sortedByDescending { it.id }.take(2)
            newest[rnd.nextInt(newest.size)]
        }
    }

    private fun grow(target: Int, allowTouching: Boolean = false) {
        var attempts = 0
        val maxAttempts = target * 80
        while (cards.size < target && attempts < maxAttempts && remaining.values.any { it > 0 }) {
            attempts++
            val parent = pickParent() ?: break
            tryAttach(parent, allowTouching)
        }
    }

    private fun tryAttach(parent: PlacedCard, allowTouching: Boolean): Boolean {
        val dir = allowedSides(parent).random(rnd)
        val (px, py) = sideCells(parent, dir).random(rnd)
        val nx = px + dir.dx
        val ny = py + dir.dy
        if (occupied.containsKey(key(nx, ny))) return false

        val typeIds = remaining.filter { it.value > 0 }.keys.toList()
        val typeId = weightedPick(typeIds) { id ->
            val t = typeById.getValue(id)
            var w = remaining.getValue(id).toDouble()
            // Alternate rooms and corridors a little, it reads better as a dungeon.
            if (parent.kind == CardKind.ROOM && t.kind == CardKind.HALLWAY) w *= 1.8
            if (parent.kind == CardKind.HALLWAY && t.kind == CardKind.ROOM) w *= 1.8
            w
        } ?: return false
        val type = typeById.getValue(typeId)

        val options = attachOptions(parent, dir, px, py, type, wantLoop = loopsMade < settings.extraConnections)
        if (options.isEmpty()) return false
        // Keep a gap of one empty square to every card except the one we attach to, so the
        // borders between pieces are easy to see on the table. A card may only touch a second
        // card when a door joins them too (that makes a loop), or when [allowTouching] says the
        // level can't reach its size otherwise.
        val clear = options.filter { !it.touches }
        val loops = options.filter { it.loopDoor != null }
        val pick = when {
            loops.isNotEmpty() -> loops.random(rnd)
            clear.isNotEmpty() -> clear.random(rnd)
            allowTouching -> options.random(rnd)
            else -> return false
        }
        val c = pick.card
        val child = place(type, c.x, c.y, c.rotated)
        doors += Door(parent.id, child.id, px, py, dir)
        pick.loopDoor?.let { doors += it; loopsMade++ }
        return true
    }

    /**
     * Every free spot for a card of [type] joined to [parent] by a door on side [dir] of cell (px, py).
     * With [wantLoop], a spot touching exactly one other card also gets a door to it when possible.
     */
    private fun attachOptions(parent: PlacedCard, dir: Dir, px: Int, py: Int, type: CardType, wantLoop: Boolean): List<Option> {
        val nx = px + dir.dx
        val ny = py + dir.dy
        val options = mutableListOf<Option>()
        val dist by lazy { distancesFrom(parent.id) }
        val orientations = if (type.width == type.height) listOf(false) else listOf(false, true)
        for (rotated in orientations) {
            val w = if (rotated) type.height else type.width
            val h = if (rotated) type.width else type.height
            if (type.kind == CardKind.HALLWAY && w != h) {
                // The side facing the parent must be a short end.
                val facingLen = if (dir == Dir.N || dir == Dir.S) w else h
                if (facingLen != minOf(w, h)) continue
            }
            val positions: List<Pair<Int, Int>> = when (dir) {
                Dir.E -> (ny - h + 1..ny).map { nx to it }
                Dir.W -> (ny - h + 1..ny).map { nx - w + 1 to it }
                Dir.N -> (nx - w + 1..nx).map { it to ny - h + 1 }
                Dir.S -> (nx - w + 1..nx).map { it to ny }
            }
            for ((x, y) in positions) {
                if (!isFree(x, y, w, h)) continue
                val touched = touchedCards(x, y, w, h, parent.id)
                val candidate = PlacedCard(cards.size, type.id, x, y, w, h, rotated, type.kind)
                val loop = if (wantLoop && touched.size == 1) loopDoor(candidate, cards[touched.single()], dist) else null
                options += Option(candidate, touched.isNotEmpty(), loop)
            }
        }
        return options
    }

    /** A spot for a new card. [loopDoor] is set when it touches one other card and can get a door to it. */
    private class Option(val card: PlacedCard, val touches: Boolean, val loopDoor: Door?)

    /**
     * Cards other than [exceptId] that the rectangle would touch, along a side or at a corner,
     * i.e. with no empty square between them.
     */
    private fun touchedCards(x: Int, y: Int, w: Int, h: Int, exceptId: Int): Set<Int> {
        val result = HashSet<Int>()
        for (cy in y - 1..y + h) for (cx in x - 1..x + w) {
            if (cx in x until x + w && cy in y until y + h) continue
            val id = occupied[key(cx, cy)] ?: continue
            if (id != exceptId) result += id
        }
        return result
    }

    /**
     * A door from the (not yet placed) card [c] to [other], when they share a wall where a door
     * is allowed and the loop it closes is long enough to be interesting. Otherwise null.
     * [distFromParent] are door distances from the card that c will be attached to.
     */
    private fun loopDoor(c: PlacedCard, other: PlacedCard, distFromParent: Map<Int, Int>): Door? {
        if (doorCount(other.id) >= maxDoors(other)) return null
        // c will hang off its parent, so the loop is parent -> ... -> other -> c -> parent.
        val d = distFromParent[other.id] ?: return null
        if (d < 2) return null
        val spots = mutableListOf<Door>()
        for (dir in allowedSides(c)) {
            if (dir.opposite !in allowedSides(other)) continue
            for ((cx, cy) in sideCells(c, dir)) {
                if (other.contains(cx + dir.dx, cy + dir.dy)) spots += Door(c.id, other.id, cx, cy, dir)
            }
        }
        return if (spots.isEmpty()) null else spots.random(rnd)
    }

    // ----------------------------------------------------------------- loops

    private fun neighbors(id: Int) = doors.filter { it.connects(id) }.map { it.other(id) }

    private fun distancesFrom(start: Int): Map<Int, Int> {
        val dist = mutableMapOf(start to 0)
        val q = ArrayDeque(listOf(start))
        while (q.isNotEmpty()) {
            val c = q.removeFirst()
            for (n in neighbors(c)) if (n !in dist) { dist[n] = dist.getValue(c) + 1; q.addLast(n) }
        }
        return dist
    }

    /** Adds doors (and, if needed, cards up to [maxCards]) until the wanted extra connections exist. */
    private fun addLoops(maxCards: Int) {
        repeat(settings.extraConnections - loopsMade) {
            val candidates = mutableListOf<Pair<Door, Int>>()
            for (a in cards) {
                if (doorCount(a.id) >= maxDoors(a)) continue
                val dist = distancesFrom(a.id)
                for (dir in allowedSides(a)) for ((cx, cy) in sideCells(a, dir)) {
                    val bId = occupied[key(cx + dir.dx, cy + dir.dy)] ?: continue
                    if (bId <= a.id) continue // consider each pair once
                    val b = cards[bId]
                    if (doorCount(b.id) >= maxDoors(b)) continue
                    if (dir.opposite !in allowedSides(b)) continue
                    if (doors.any { it.connects(a.id) && it.connects(b.id) }) continue
                    val d = dist[b.id] ?: continue
                    if (d >= 2) candidates += Door(a.id, b.id, cx, cy, dir) to d
                }
            }
            if (candidates.isEmpty()) {
                // Cards are kept apart, so there are few shared walls: bridge a gap with a corridor.
                if (cards.size < maxCards && addBridge()) loopsMade++
                return@repeat
            }
            // Short loops (triangles) only when nothing longer exists.
            if (candidates.any { it.second >= 3 }) candidates.removeAll { it.second < 3 }
            // Prefer long loops, but keep some randomness.
            val best = weightedPick(candidates) { (it.second * it.second).toDouble() }!!
            doors += best.first
            loopsMade++
        }
    }

    private class Bridge(val parent: PlacedCard, val door: Door, val option: Option, val dist: Int)

    /**
     * Closes a loop by placing a new card in the gap between two cards that are not yet close
     * in the door graph, with a door to each. It touches no other card.
     */
    private fun addBridge(): Boolean {
        val types = remaining.filter { it.value > 0 }.keys.map { typeById.getValue(it) }
        if (types.isEmpty()) return false
        val candidates = mutableListOf<Bridge>()
        for (a in cards) {
            if (doorCount(a.id) >= maxDoors(a)) continue
            val dist by lazy { distancesFrom(a.id) }
            for (dir in allowedSides(a)) for ((cx, cy) in sideCells(a, dir)) {
                if (occupied.containsKey(key(cx + dir.dx, cy + dir.dy))) continue
                for (type in types) for (o in attachOptions(a, dir, cx, cy, type, wantLoop = true)) {
                    val loop = o.loopDoor ?: continue
                    val d = dist[loop.b] ?: continue
                    candidates += Bridge(a, Door(a.id, o.card.id, cx, cy, dir), o, d)
                }
            }
        }
        if (candidates.isEmpty()) return false
        if (candidates.any { it.dist >= 3 }) candidates.removeAll { it.dist < 3 }
        val best = weightedPick(candidates) { (it.dist * it.dist).toDouble() }!!
        val c = best.option.card
        place(typeById.getValue(c.typeId), c.x, c.y, c.rotated)
        doors += best.door
        doors += best.option.loopDoor!!
        return true
    }

    // ----------------------------------------------------------------- exits

    private fun assignExits(count: Int) {
        val entrance = cards.first { it.role == RoomRole.ENTRANCE }
        val wanted = count.coerceAtLeast(0)
        if (wanted == 0 || cards.size < 2) {
            if (wanted > 0) warnings += "Level too small to have a separate exit."
            return
        }
        val fromEntrance = distancesFrom(entrance.id)
        val chosen = mutableListOf<Int>()
        val distCache = HashMap<Int, Map<Int, Int>>()
        while (chosen.size < wanted) {
            val candidates = cards.filter { it.id != entrance.id && it.id !in chosen }
            if (candidates.isEmpty()) break
            val best = candidates.maxByOrNull { c ->
                val depth = fromEntrance[c.id] ?: 0
                val spread = if (chosen.isEmpty()) 0 else chosen.minOf { e ->
                    distCache.getOrPut(e) { distancesFrom(e) }[c.id] ?: 0
                }
                var score = depth * 2.0 + spread * 1.5
                if (c.kind == CardKind.ROOM) score += 1.5
                if (doorCount(c.id) == 1) score += 1.0
                score + rnd.nextDouble() * 0.5
            }!!
            chosen += best.id
        }
        if (chosen.size < wanted) warnings += "Only room for ${chosen.size} exits."
        for (id in chosen) cards[id] = cards[id].copy(role = RoomRole.EXIT)
    }

    // ----------------------------------------------------------------- utils

    private fun <T> weightedPick(items: List<T>, weight: (T) -> Double): T? = rnd.weightedPick(items, weight)
}

internal fun <T> Random.weightedPick(items: List<T>, weight: (T) -> Double): T? {
    if (items.isEmpty()) return null
    val weights = items.map { weight(it).coerceAtLeast(0.0) }
    val total = weights.sum()
    if (total <= 0.0) return items[nextInt(items.size)]
    var r = nextDouble() * total
    for (i in items.indices) {
        r -= weights[i]
        if (r <= 0) return items[i]
    }
    return items.last()
}
