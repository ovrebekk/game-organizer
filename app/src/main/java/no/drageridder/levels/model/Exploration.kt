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
    /** The heroes, each on its own square. */
    val players: List<Player> = emptyList(),
    /** Id of the player who acts: walks to doors, searches, and is moved by "Move here". */
    val activePlayer: Int = 1,
    /** Round number, from 1. Every player's action points are refilled at the start of a round. */
    val round: Int = 1,
    /** Monsters (content ids) marked as defeated. They are taken off the map. */
    val defeated: Set<Int> = emptySet(),
    /** Locked doors that have been forced open. They open like normal doors from then on. */
    val unlockedDoors: Set<Int> = emptySet(),
) {
    fun player(id: Int): Player? = players.firstOrNull { it.id == id }
    val active: Player? get() = player(activePlayer)
    fun playerAt(cell: Pair<Int, Int>): Player? = players.firstOrNull { it.pos == cell }
    fun withPlayer(p: Player) = copy(players = players.map { if (it.id == p.id) p else it })
}

/**
 * One hero on the map. [color] is an index into the app's player colours.
 * [pos] is null while the player waits outside because the entrance is full.
 * Stats, equipment, face etc. will be added here later.
 */
data class Player(
    val id: Int,
    val name: String,
    val color: Int,
    val pos: Pair<Int, Int>?,
    /** Action points the player gets each round. */
    val maxPoints: Int = ActionCost.DEFAULT_POINTS,
    /** Action points left this round. */
    val points: Int = maxPoints,
    val maxHp: Int = DEFAULT_HP,
    val hp: Int = maxHp,
    /** Placeholder stats shown on the player card. Rules for them come later. */
    val attack: Int = 1,
    val armor: Int = 0,
    val xp: Int = 0,
    /** Picture for the player card, e.g. an image file name. Null = placeholder. */
    val portrait: String? = null,
) {
    companion object {
        const val DEFAULT_HP = 8
    }
}

/** What each action costs in action points. */
object ActionCost {
    const val DEFAULT_POINTS = 6
    /** One square straight across, up or down. */
    const val STEP = 1
    const val OPEN_DOOR = 1
    const val CLOSE_DOOR = 1
    const val SEARCH = 3
    const val ATTACK = 3
    /** Trying to open a locked door (break-door throw), whether it works or not. */
    const val UNLOCK = 3
}

/** A player walked to a square. [sprung] are the hidden trap tokens they stepped on, in walking order. */
data class WalkResult(
    val exploration: Exploration,
    val sprung: List<PlacedContent>,
    /** False if the player could not go there; [reason] says why. */
    val moved: Boolean = true,
    val reason: String? = null,
    /** Action points the walk cost. */
    val cost: Int = 0,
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
    const val MIN_PLAYERS = 1
    const val MAX_PLAYERS = 6

    /** The square players come in on: the middle of the entrance card. */
    fun entryCell(level: Level): Pair<Int, Int>? =
        (level.entrance ?: level.cards.firstOrNull())?.let { (it.x + (it.w - 1) / 2) to (it.y + (it.h - 1) / 2) }

    /**
     * Start a play-through: only the entrance card (or the first card, if none is marked) is shown.
     * The players stand on separate squares of it, nearest the middle first. If it is too small,
     * the rest wait outside until they are moved in.
     */
    fun start(level: Level, playerCount: Int = 1, points: Int = ActionCost.DEFAULT_POINTS): Exploration {
        val first = level.entrance ?: level.cards.firstOrNull()
        val n = playerCount.coerceIn(MIN_PLAYERS, MAX_PLAYERS)
        val entry = entryCell(level)
        val cells = first?.cells().orEmpty().sortedWith(
            compareBy({ c -> entry?.let { kotlin.math.abs(c.first - it.first) + kotlin.math.abs(c.second - it.second) } ?: 0 },
                { it.second }, { it.first }),
        )
        val players = (1..n).map { i -> Player(i, "Player $i", i - 1, cells.getOrNull(i - 1), maxPoints = points) }
        return Exploration(revealedCards = setOfNotNull(first?.id), players = players, activePlayer = 1)
    }

    /** Squares where a player stands, apart from player [exceptId]. */
    fun occupied(ex: Exploration, exceptId: Int? = null): Set<Pair<Int, Int>> =
        ex.players.filter { it.id != exceptId }.mapNotNull { it.pos }.toSet()

    fun isWalkable(level: Level, ex: Exploration, cell: Pair<Int, Int>) = walkable(level, ex, cell.first, cell.second)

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
     * The squares a player walks over from [from] to [to] (excluding [from], including [to]), or null if
     * there is no way there. They take the shortest way, going around traps they know about when they can.
     * Squares where other players stand can be jumped over, so they don't block the way.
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
     * Move player [playerId] to [to]. Two players can't share a square, but a player can jump over others
     * on the way. Any hidden trap token (pit, spikes, ...) the player lands on along the way is sprung and
     * becomes known. A player waiting outside comes in through the entrance. Each square costs one action
     * point. The player doesn't move if there is no way there through open doors, or not enough points
     * for the walk plus [extraCost].
     */
    fun walk(
        level: Level, ex: Exploration, playerId: Int, to: Pair<Int, Int>, defs: Map<String, ContentDef>,
        /** Points the player also needs for what they do when they get there, e.g. 3 to search. */
        extraCost: Int = 0,
    ): WalkResult {
        val p = ex.player(playerId) ?: return WalkResult(ex, emptyList(), moved = false, reason = "No such player")
        val cost = moveCost(level, ex, playerId, to, defs)
            ?: return WalkResult(ex, emptyList(), moved = false, reason = whyNot(level, ex, playerId, to))
        if (p.points < cost + extraCost) {
            return WalkResult(ex, emptyList(), moved = false, reason = notEnough(p, cost + extraCost))
        }
        if (cost == 0) return WalkResult(ex, emptyList())
        val others = occupied(ex, playerId)
        val from = p.pos ?: entryCell(level)!!
        // A player coming in from outside also steps on the entry square, unless someone stands there.
        val enter = if (p.pos == null) listOf(from) else emptyList()
        val route = path(level, ex, from, to, defs).orEmpty()
        val sprung = (enter + route).filter { it !in others }.distinct().mapNotNull { (x, y) ->
            level.contentAt(x, y)?.takeIf { defs[it.defId]?.kind == ContentKind.TRAP && !isTrapKnown(ex, it.id) }
        }
        val next = ex.withPlayer(p.copy(pos = to, points = p.points - cost))
        return WalkResult(next.copy(sprungTraps = ex.sprungTraps + sprung.map { it.id }), sprung, cost = cost)
    }

    /**
     * Action points it costs player [playerId] to walk to [to]: one per square, plus one to come in
     * if they wait outside. Null if they can't go there (no way through open doors, or someone stands there).
     */
    fun moveCost(level: Level, ex: Exploration, playerId: Int, to: Pair<Int, Int>, defs: Map<String, ContentDef>): Int? {
        val p = ex.player(playerId) ?: return null
        if (!walkable(level, ex, to.first, to.second)) return null
        if (to in occupied(ex, playerId)) return null
        if (p.pos == to) return 0
        val from = p.pos ?: entryCell(level) ?: return null
        val route = path(level, ex, from, to, defs) ?: return null
        return route.size + if (p.pos == null) 1 else 0
    }

    private fun whyNot(level: Level, ex: Exploration, playerId: Int, to: Pair<Int, Int>): String =
        when {
            !walkable(level, ex, to.first, to.second) -> "Can't go there"
            ex.playerAt(to)?.let { it.id != playerId } == true -> "${ex.playerAt(to)!!.name} is already standing there"
            else -> "No way there through open doors"
        }

    fun notEnough(p: Player, need: Int) = "${p.name} needs $need action points but has ${p.points} left this round"

    /** Take [n] action points from player [playerId]. */
    fun spend(ex: Exploration, playerId: Int, n: Int): Exploration =
        ex.player(playerId)?.let { ex.withPlayer(it.copy(points = (it.points - n).coerceAtLeast(0))) } ?: ex

    /** Set player [playerId]'s hit points, kept between 0 and their maximum. */
    fun setHp(ex: Exploration, playerId: Int, hp: Int): Exploration =
        ex.player(playerId)?.let { ex.withPlayer(it.copy(hp = hp.coerceIn(0, it.maxHp))) } ?: ex

    /** Start the next round: everyone gets their action points back. */
    fun nextRound(ex: Exploration): Exploration =
        ex.copy(round = ex.round + 1, players = ex.players.map { it.copy(points = it.maxPoints) })

    /**
     * Where player [playerId] stands to attack the monster on [target]: a free square next to it (straight
     * across, not through a closed door). Their own square if they are next to it already. Null if none.
     */
    fun attackSpot(level: Level, ex: Exploration, playerId: Int, target: Pair<Int, Int>, defs: Map<String, ContentDef>): Pair<Int, Int>? {
        val p = ex.player(playerId) ?: return null
        val spots = Dir.entries.mapNotNull { d ->
            val c = (target.first - d.dx) to (target.second - d.dy)
            c.takeIf { walkable(level, ex, it.first, it.second) && canStep(level, ex, it.first, it.second, d) }
        }
        if (p.pos in spots) return p.pos
        return spots.mapNotNull { c -> moveCost(level, ex, playerId, c, defs)?.let { c to it } }.minByOrNull { it.second }?.first
    }

    fun markDefeated(ex: Exploration, contentId: Int): Exploration = ex.copy(defeated = ex.defeated + contentId)

    /**
     * The square in front of a door that player [playerId] walks to: the free revealed side nearest them.
     * Null if there is no free side they can walk to (e.g. another player already stands there).
     */
    fun doorApproach(level: Level, ex: Exploration, index: Int, playerId: Int, defs: Map<String, ContentDef>): Pair<Int, Int>? {
        val others = occupied(ex, playerId)
        val sides = doorSides(level, ex, index).filter { it !in others }
        ex.player(playerId)?.pos?.let { if (it in sides) return it }
        return sides.mapNotNull { c -> moveCost(level, ex, playerId, c, defs)?.let { c to it } }.minByOrNull { it.second }?.first
    }

    /** The revealed squares on either side of a door. */
    fun doorSides(level: Level, ex: Exploration, index: Int): List<Pair<Int, Int>> {
        val d = level.doors.getOrNull(index) ?: return emptyList()
        return listOf(d.x to d.y, (d.x + d.dir.dx) to (d.y + d.dir.dy)).filter { walkable(level, ex, it.first, it.second) }
    }

    /**
     * Where player [playerId] stands to search the 3×3 area around (cx, cy): where they are if that is in
     * the area, otherwise the nearest free square in it they can walk to. Null if there is none.
     */
    fun searchSpot(level: Level, ex: Exploration, cx: Int, cy: Int, playerId: Int, defs: Map<String, ContentDef>): Pair<Int, Int>? {
        val p = ex.player(playerId) ?: return null
        p.pos?.let { if (inArea(it.first, it.second, cx, cy)) return it }
        val others = occupied(ex, playerId)
        val cells = (cy - 1..cy + 1).flatMap { y -> (cx - 1..cx + 1).map { x -> x to y } }
            .filter { walkable(level, ex, it.first, it.second) && it !in others }
        return cells.mapNotNull { c ->
            moveCost(level, ex, playerId, c, defs)?.let { c to it * 10 + kotlin.math.abs(c.first - cx) + kotlin.math.abs(c.second - cy) }
        }.minByOrNull { it.second }?.first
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
        p.cardId in ex.revealedCards && p.id !in ex.defeated && (kind != ContentKind.TRAP || isTrapKnown(ex, p.id))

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
