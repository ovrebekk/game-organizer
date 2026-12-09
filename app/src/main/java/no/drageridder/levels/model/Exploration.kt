package no.drageridder.levels.model

/**
 * State of a play-through, where the map is unveiled step by step as the players move.
 * Doors are referred to by their index in [Level.doors]; the level must not change while playing.
 */
data class Exploration(
    /** Cards the players have seen. */
    val revealedCards: Set<Int>,
    /** Hidden doors that a search has found. */
    val foundDoors: Set<Int> = emptySet(),
    /** Doors that are open right now. */
    val openDoors: Set<Int> = emptySet(),
    /** Trap tokens (content ids) that a search has found. */
    val foundTraps: Set<Int> = emptySet(),
    /** Trapped doors whose trap is known (found by a search, or triggered). */
    val knownDoorTraps: Set<Int> = emptySet(),
    /** Trapped doors whose trap has gone off or been disarmed, so it can't trigger again. */
    val spentDoorTraps: Set<Int> = emptySet(),
    /** Trap tokens (content ids) that someone has stepped on. They are known from then on. */
    val sprungTraps: Set<Int> = emptySet(),
    /** The square the party is on. Moves when they walk to a door, a search square, or are moved by hand. */
    val party: Pair<Int, Int>? = null,
)

/** The party walked to a square. [sprung] are the hidden trap tokens they stepped on, in walking order. */
data class WalkResult(
    val exploration: Exploration,
    val sprung: List<PlacedContent>,
)

data class SearchResult(
    val exploration: Exploration,
    val roll: Int,
    val chance: Int,
    val success: Boolean,
    val doorsFound: Int,
    val trapsFound: Int,
) {
    fun describe(): String {
        val head = "Rolled $roll against $chance %: "
        if (!success) return head + "the search failed."
        val found = listOfNotNull(
            if (doorsFound > 0) "$doorsFound hidden door" + (if (doorsFound > 1) "s" else "") else null,
            if (trapsFound > 0) "$trapsFound trap" + (if (trapsFound > 1) "s" else "") else null,
        )
        return head + if (found.isEmpty()) "success, but there is nothing here." else "found ${found.joinToString(" and ")}!"
    }
}

data class DoorResult(
    val exploration: Exploration,
    /** True when opening the door set off its trap. */
    val trapTriggered: Boolean,
    /** The card this opening revealed for the first time, if any. */
    val revealedCard: Int?,
)

object Explorer {
    /** Start a play-through: only the entrance card (or the first card, if none is marked) is shown. */
    fun start(level: Level): Exploration {
        val first = level.entrance ?: level.cards.firstOrNull()
        return Exploration(
            revealedCards = setOfNotNull(first?.id),
            party = first?.let { (it.x + (it.w - 1) / 2) to (it.y + (it.h - 1) / 2) },
        )
    }

    /** A trap token the players know about: found by a search, or stepped on. */
    fun isTrapKnown(ex: Exploration, contentId: Int) = contentId in ex.foundTraps || contentId in ex.sprungTraps

    private fun walkable(level: Level, ex: Exploration, x: Int, y: Int): Boolean =
        level.cardAt(x, y)?.let { it.id in ex.revealedCards } == true

    /** Can the party step from (x, y) one square in [dir]? Inside a card always; between cards only through an open door. */
    private fun canStep(level: Level, ex: Exploration, x: Int, y: Int, dir: Dir): Boolean {
        val nx = x + dir.dx
        val ny = y + dir.dy
        if (!walkable(level, ex, nx, ny)) return false
        val from = level.cardAt(x, y) ?: return false
        if (from.contains(nx, ny)) return true
        return ex.openDoors.any { i ->
            val d = level.doors[i]
            (d.x == x && d.y == y && d.dir == dir) || (d.x == nx && d.y == ny && d.dir == dir.opposite)
        }
    }

    /**
     * The squares the party walks over from [from] to [to] (excluding [from], including [to]), or null if
     * there is no way there. They take the shortest way, going around traps they know about when they can.
     */
    fun path(level: Level, ex: Exploration, from: Pair<Int, Int>, to: Pair<Int, Int>, defs: Map<String, ContentDef>): List<Pair<Int, Int>>? {
        if (from == to) return emptyList()
        if (!walkable(level, ex, to.first, to.second)) return null
        val knownTraps = level.contents
            .filter { defs[it.defId]?.kind == ContentKind.TRAP && isTrapKnown(ex, it.id) }
            .map { it.x to it.y }.toSet()
        val dist = HashMap<Pair<Int, Int>, Int>()
        val prev = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
        val queue = java.util.PriorityQueue<Pair<Int, Pair<Int, Int>>>(compareBy { it.first })
        dist[from] = 0
        queue.add(0 to from)
        while (queue.isNotEmpty()) {
            val (d, cur) = queue.poll()
            if (d > (dist[cur] ?: Int.MAX_VALUE)) continue
            if (cur == to) break
            for (dir in Dir.entries) {
                if (!canStep(level, ex, cur.first, cur.second, dir)) continue
                val next = (cur.first + dir.dx) to (cur.second + dir.dy)
                val cost = d + if (next in knownTraps && next != to) 100 else 1
                if (cost < (dist[next] ?: Int.MAX_VALUE)) {
                    dist[next] = cost
                    prev[next] = cur
                    queue.add(cost to next)
                }
            }
        }
        if (to !in dist) return null
        val out = ArrayList<Pair<Int, Int>>()
        var c = to
        while (c != from) {
            out.add(c)
            c = prev.getValue(c)
        }
        return out.reversed()
    }

    /**
     * Move the party to [to]. Any hidden trap token (pit, spikes, ...) on the way is sprung and becomes known.
     * If there is no way there through open doors, the party is simply placed there and nothing is sprung.
     */
    fun walk(level: Level, ex: Exploration, to: Pair<Int, Int>, defs: Map<String, ContentDef>): WalkResult {
        if (!walkable(level, ex, to.first, to.second)) return WalkResult(ex, emptyList())
        val from = ex.party ?: return WalkResult(ex.copy(party = to), emptyList())
        val route = path(level, ex, from, to, defs) ?: return WalkResult(ex.copy(party = to), emptyList())
        val sprung = route.mapNotNull { (x, y) ->
            level.contentAt(x, y)?.takeIf { defs[it.defId]?.kind == ContentKind.TRAP && !isTrapKnown(ex, it.id) }
        }
        return WalkResult(ex.copy(party = to, sprungTraps = ex.sprungTraps + sprung.map { it.id }), sprung)
    }

    /** The square in front of a door that the party walks to: the revealed side nearest the party. */
    fun doorApproach(level: Level, ex: Exploration, index: Int, defs: Map<String, ContentDef>): Pair<Int, Int>? {
        val d = level.doors.getOrNull(index) ?: return null
        val sides = listOf(d.x to d.y, (d.x + d.dir.dx) to (d.y + d.dir.dy))
            .filter { walkable(level, ex, it.first, it.second) }
        val from = ex.party ?: return sides.firstOrNull()
        return sides.minByOrNull { path(level, ex, from, it, defs)?.size ?: Int.MAX_VALUE }
    }

    fun isDoorVisible(level: Level, ex: Exploration, index: Int): Boolean {
        val d = level.doors.getOrNull(index) ?: return false
        if (d.a !in ex.revealedCards && d.b !in ex.revealedCards) return false
        return d.type != DoorType.HIDDEN || index in ex.foundDoors
    }

    fun visibleDoors(level: Level, ex: Exploration): List<Int> =
        level.doors.indices.filter { isDoorVisible(level, ex, it) }

    /** Monsters and rewards on revealed cards are shown. Trap tokens stay hidden until found. */
    fun isContentVisible(ex: Exploration, p: PlacedContent, kind: ContentKind?): Boolean =
        p.cardId in ex.revealedCards && (kind != ContentKind.TRAP || isTrapKnown(ex, p.id))

    /** The screen position of a door's centre, in grid units. */
    fun doorCenter(d: Door): Pair<Float, Float> =
        (d.x + 0.5f + d.dir.dx * 0.5f) to (d.y + 0.5f + d.dir.dy * 0.5f)

    /** The visible door nearest to grid point (gx, gy), if one is within [radius] squares. */
    fun doorNear(level: Level, ex: Exploration, gx: Float, gy: Float, radius: Float = 0.3f): Int? =
        visibleDoors(level, ex)
            .map { i -> val (cx, cy) = doorCenter(level.doors[i]); i to ((cx - gx) * (cx - gx) + (cy - gy) * (cy - gy)) }
            .filter { it.second <= radius * radius }
            .minByOrNull { it.second }
            ?.first

    private fun inArea(x: Int, y: Int, cx: Int, cy: Int) = x in cx - 1..cx + 1 && y in cy - 1..cy + 1

    /**
     * Search the 3×3 squares centred on (cx, cy). [roll] is a d100 throw (1..100); the search
     * succeeds when roll ≤ [chance]. On success, hidden doors and traps (tokens and door traps)
     * in the area are revealed. Only the parts of the area the players can see are searched.
     */
    fun search(level: Level, ex: Exploration, cx: Int, cy: Int, chance: Int, roll: Int, defs: Map<String, ContentDef>): SearchResult {
        val pct = chance.coerceIn(0, 100)
        val success = roll <= pct
        if (!success) return SearchResult(ex, roll, pct, false, 0, 0)

        fun doorInArea(d: Door) = inArea(d.x, d.y, cx, cy) || inArea(d.x + d.dir.dx, d.y + d.dir.dy, cx, cy)
        val newDoors = level.doors.indices.filter { i ->
            val d = level.doors[i]
            d.type == DoorType.HIDDEN && i !in ex.foundDoors && doorInArea(d) &&
                (d.a in ex.revealedCards || d.b in ex.revealedCards)
        }.toSet()
        val found = ex.foundDoors + newDoors
        val newTokens = level.contents.filter { p ->
            defs[p.defId]?.kind == ContentKind.TRAP && !isTrapKnown(ex, p.id) &&
                p.cardId in ex.revealedCards && inArea(p.x, p.y, cx, cy)
        }.map { it.id }.toSet()
        val afterDoors = ex.copy(foundDoors = found)
        val newDoorTraps = level.doors.indices.filter { i ->
            val d = level.doors[i]
            d.trapped && i !in ex.knownDoorTraps && i !in ex.spentDoorTraps && doorInArea(d) &&
                isDoorVisible(level, afterDoors, i)
        }.toSet()
        val next = afterDoors.copy(
            foundTraps = ex.foundTraps + newTokens,
            knownDoorTraps = ex.knownDoorTraps + newDoorTraps,
        )
        return SearchResult(next, roll, pct, true, newDoors.size, newTokens.size + newDoorTraps.size)
    }

    /**
     * Mark a visible door as opened or closed. Opening it reveals the card on the other side and,
     * if the door is trapped and the trap hasn't gone off or been disarmed, triggers the trap.
     */
    fun setDoorOpen(level: Level, ex: Exploration, index: Int, open: Boolean): DoorResult {
        val d = level.doors.getOrNull(index) ?: return DoorResult(ex, false, null)
        if (!isDoorVisible(level, ex, index)) return DoorResult(ex, false, null)
        if (!open) return DoorResult(ex.copy(openDoors = ex.openDoors - index), false, null)
        if (index in ex.openDoors) return DoorResult(ex, false, null)
        val triggered = d.trapped && index !in ex.spentDoorTraps
        val newCard = listOf(d.a, d.b).firstOrNull { it !in ex.revealedCards }
        val next = ex.copy(
            openDoors = ex.openDoors + index,
            revealedCards = ex.revealedCards + listOf(d.a, d.b),
            knownDoorTraps = if (triggered) ex.knownDoorTraps + index else ex.knownDoorTraps,
            spentDoorTraps = if (triggered) ex.spentDoorTraps + index else ex.spentDoorTraps,
        )
        return DoorResult(next, triggered, newCard)
    }

    /** The players disarmed a known door trap, so opening the door won't trigger it. */
    fun disarmDoorTrap(ex: Exploration, index: Int): Exploration =
        if (index in ex.knownDoorTraps) ex.copy(spentDoorTraps = ex.spentDoorTraps + index) else ex
}
