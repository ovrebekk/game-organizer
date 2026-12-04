package no.drageridder.levels.generator

import no.drageridder.levels.model.Door
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.RoomRole
import kotlin.random.Random

/**
 * Decides which doors are hidden, locked and trapped, keeping the layout as it is.
 *
 * - Hidden doors are never put on the shortest way from the entrance to any exit, so a level
 *   can always be finished without finding a secret door. They are what make secret side rooms.
 * - Locked doors can go anywhere, since a break-door throw can always open them.
 * - Any door can be trapped, except the entrance card's doors when the entrance is kept safe.
 */
class DoorPlacer(
    private val settings: GeneratorSettings,
    private val rnd: Random,
) {
    fun place(level: Level): Level {
        val mustBeVisible = doorsOnWayToExits(level)
        val entranceId = level.entrance?.id
        val hiddenP = settings.hiddenDoorChance.coerceIn(0, 100)
        val lockedP = settings.lockedDoorChance.coerceIn(0, 100)
        val trapP = settings.trappedDoorChance.coerceIn(0, 100)

        val doors = level.doors.mapIndexed { i, d ->
            // Always draw the same number of random values per door, so one setting
            // doesn't reshuffle the others for a given seed.
            val rHidden = rnd.nextInt(100)
            val rLocked = rnd.nextInt(100)
            val rTrap = rnd.nextInt(100)
            val type = when {
                i !in mustBeVisible && rHidden < hiddenP -> DoorType.HIDDEN
                rLocked < lockedP -> DoorType.LOCKED
                else -> DoorType.NORMAL
            }
            val safe = settings.safeEntrance && entranceId != null && d.connects(entranceId)
            d.copy(type = type, trapped = !safe && rTrap < trapP)
        }
        return level.copy(doors = doors)
    }

    /** Indexes of the doors on a shortest path from the entrance to each exit. */
    private fun doorsOnWayToExits(level: Level): Set<Int> {
        val start = level.entrance?.id ?: return emptySet()
        // BFS that remembers which door led to each card.
        val via = HashMap<Int, Int>() // card id -> index of the door used to reach it
        val seen = hashSetOf(start)
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            level.doors.forEachIndexed { i, d ->
                if (d.connects(cur)) {
                    val n = d.other(cur)
                    if (seen.add(n)) { via[n] = i; queue.addLast(n) }
                }
            }
        }
        val result = HashSet<Int>()
        for (exit in level.cards.filter { it.role == RoomRole.EXIT }) {
            var cur = exit.id
            while (cur != start) {
                val i = via[cur] ?: break
                result += i
                cur = level.doors[i].other(cur)
            }
        }
        return result
    }
}

/** Plain-language name of a door, e.g. "locked, trapped". */
fun Door.describe(): String {
    val base = when (type) {
        DoorType.NORMAL -> "door"
        DoorType.HIDDEN -> "hidden door"
        DoorType.LOCKED -> "locked door"
    }
    return if (trapped) "trapped $base" else base
}
