package no.drageridder.levels.model

/** Kind of physical card. Hallways only get doors on their short ends. */
enum class CardKind { ROOM, HALLWAY }

/** A type of room card in the physical box: size in grid squares and how many copies exist. */
data class CardType(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val count: Int,
    val kind: CardKind = CardKind.ROOM,
) {
    val area: Int get() = width * height
}

enum class Dir(val dx: Int, val dy: Int) {
    N(0, -1), E(1, 0), S(0, 1), W(-1, 0);

    val opposite: Dir
        get() = when (this) { N -> S; S -> N; E -> W; W -> E }
}

enum class RoomRole { NORMAL, ENTRANCE, EXIT }

/** A card placed on the level grid. (x, y) is the top-left cell; w/h are after rotation. */
data class PlacedCard(
    val id: Int,
    val typeId: String,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val rotated: Boolean,
    val kind: CardKind,
    val role: RoomRole = RoomRole.NORMAL,
) {
    val area: Int get() = w * h
    fun contains(cx: Int, cy: Int) = cx >= x && cx < x + w && cy >= y && cy < y + h
    fun cells(): List<Pair<Int, Int>> =
        (y until y + h).flatMap { cy -> (x until x + w).map { cx -> cx to cy } }
}

/** How a door behaves at the table. */
enum class DoorType {
    /** An ordinary door that anyone can open. */
    NORMAL,
    /** A secret door. It is not on the table until a player succeeds at a search throw nearby. */
    HIDDEN,
    /** Can only be opened with a successful break-door throw. */
    LOCKED,
}

/**
 * A door between card [a] and card [b]. It sits on the [dir] side of cell (x, y),
 * where (x, y) belongs to card [a] and (x+dir.dx, y+dir.dy) belongs to card [b].
 * Any type of door can also be [trapped]: the trap may hurt whoever tries to open it.
 */
data class Door(
    val a: Int,
    val b: Int,
    val x: Int,
    val y: Int,
    val dir: Dir,
    val type: DoorType = DoorType.NORMAL,
    val trapped: Boolean = false,
) {
    fun connects(id: Int) = a == id || b == id
    fun other(id: Int) = if (a == id) b else a
    /** Same wall position, regardless of type and trap. */
    fun samePlace(o: Door) = a == o.a && b == o.b && x == o.x && y == o.y && dir == o.dir
}

enum class ContentKind { ENEMY, REWARD, TRAP }

/** A monster/reward/trap type available for levels, e.g. "Goblin", strength 1, 4 tokens in the box. */
data class ContentDef(
    val id: String,
    val name: String,
    val kind: ContentKind,
    val strength: Int,
    val count: Int,
    /** For traps: what happens to whoever sets it off, shown in play mode. Blank = a generic message. */
    val effect: String = "",
)

/** A piece of content placed on a specific cell of the level. */
data class PlacedContent(
    val id: Int,
    val defId: String,
    val cardId: Int,
    val x: Int,
    val y: Int,
)

/** Knobs for the generator. */
data class GeneratorSettings(
    val targetCards: Int = 10,
    val exitCount: Int = 1,
    val extraConnections: Int = 1,
    /** 0 = long winding paths, 100 = very bushy with many side branches. */
    val branching: Int = 40,
    val enemyCount: Int = 6,
    val rewardCount: Int = 3,
    val trapCount: Int = 2,
    /** 1..5. Shifts how strong enemies are, relative to depth. */
    val difficulty: Int = 3,
    /** Put the strongest enemy on (or next to) the main exit. */
    val guardExit: Boolean = true,
    /** Keep the entrance card free of enemies and traps. */
    val safeEntrance: Boolean = true,
    /** Chance (0..100 %) that a door is hidden. Never used on the way from the entrance to the main exit. */
    val hiddenDoorChance: Int = 15,
    /** Chance (0..100 %) that a door is locked and must be broken open. */
    val lockedDoorChance: Int = 20,
    /** Chance (0..100 %) that a door, of any type, is trapped. */
    val trappedDoorChance: Int = 15,
    /** null = random. */
    val seed: Long? = null,
)

data class Level(
    val name: String,
    val seed: Long,
    val cards: List<PlacedCard>,
    val doors: List<Door>,
    val contents: List<PlacedContent>,
) {
    fun card(id: Int): PlacedCard? = cards.firstOrNull { it.id == id }
    fun cardAt(cx: Int, cy: Int): PlacedCard? = cards.firstOrNull { it.contains(cx, cy) }
    fun contentAt(cx: Int, cy: Int): PlacedContent? = contents.firstOrNull { it.x == cx && it.y == cy }
    fun neighbors(id: Int): List<Int> = doors.filter { it.connects(id) }.map { it.other(id) }
    fun doorsOf(id: Int): List<Door> = doors.filter { it.connects(id) }
    val entrance: PlacedCard? get() = cards.firstOrNull { it.role == RoomRole.ENTRANCE }
    val exits: List<PlacedCard> get() = cards.filter { it.role == RoomRole.EXIT }

    /** Breadth-first distance (in doors) from the entrance to every reachable card. */
    fun depths(): Map<Int, Int> {
        val start = entrance ?: return emptyMap()
        val dist = mutableMapOf(start.id to 0)
        val queue = ArrayDeque(listOf(start.id))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (n in neighbors(cur)) if (n !in dist) {
                dist[n] = dist.getValue(cur) + 1
                queue.addLast(n)
            }
        }
        return dist
    }

    /** How many cards of each type the level uses (typeId -> count). */
    fun cardUsage(): Map<String, Int> = cards.groupingBy { it.typeId }.eachCount()

    fun contentUsage(): Map<String, Int> = contents.groupingBy { it.defId }.eachCount()

    /** Bounding box (minX, minY, maxX exclusive, maxY exclusive). */
    fun bounds(): IntArray {
        if (cards.isEmpty()) return intArrayOf(0, 0, 1, 1)
        return intArrayOf(
            cards.minOf { it.x }, cards.minOf { it.y },
            cards.maxOf { it.x + it.w }, cards.maxOf { it.y + it.h },
        )
    }
}

object Defaults {
    val cardTypes = listOf(
        CardType("r1x1", "Small room 1x1", 1, 1, 4),
        CardType("r2x2", "Room 2x2", 2, 2, 6),
        CardType("r2x3", "Room 2x3", 2, 3, 3),
        CardType("r3x3", "Hall 3x3", 3, 3, 2),
        CardType("h1x2", "Corridor 1x2", 1, 2, 6, CardKind.HALLWAY),
        CardType("h1x3", "Corridor 1x3", 1, 3, 4, CardKind.HALLWAY),
    )

    val contentDefs = listOf(
        ContentDef("goblin", "Goblin", ContentKind.ENEMY, 1, 6),
        ContentDef("orc", "Orc", ContentKind.ENEMY, 2, 4),
        ContentDef("troll", "Troll", ContentKind.ENEMY, 3, 3),
        ContentDef("wraith", "Wraith", ContentKind.ENEMY, 4, 2),
        ContentDef("dragon", "Dragon", ContentKind.ENEMY, 5, 1),
        ContentDef("potion", "Potion", ContentKind.REWARD, 1, 4),
        ContentDef("chest", "Treasure chest", ContentKind.REWARD, 2, 3),
        ContentDef("artifact", "Artifact", ContentKind.REWARD, 4, 1),
        ContentDef("pit", "Pit trap", ContentKind.TRAP, 1, 3),
        ContentDef("spikes", "Spike trap", ContentKind.TRAP, 2, 2),
    )
}
