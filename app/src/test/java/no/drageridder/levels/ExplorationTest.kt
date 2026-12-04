package no.drageridder.levels

import no.drageridder.levels.generator.LevelGenerator
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Defaults
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.Explorer
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorationTest {
    private val defs = Defaults.contentDefs.associateBy { it.id }

    private fun level(seed: Long, hidden: Int = 30, trapped: Int = 30): Level =
        LevelGenerator(
            Defaults.cardTypes,
            GeneratorSettings(targetCards = 15, trapCount = 4, hiddenDoorChance = hidden, trappedDoorChance = trapped, seed = seed),
        ).generate("p", Defaults.contentDefs).level

    @Test
    fun startShowsOnlyTheEntranceAndItsVisibleDoors() {
        val l = level(3)
        val ex = Explorer.start(l)
        assertEquals(setOf(l.entrance!!.id), ex.revealedCards)
        for (i in Explorer.visibleDoors(l, ex)) {
            val d = l.doors[i]
            assertTrue(d.connects(l.entrance!!.id))
            assertTrue(d.type != DoorType.HIDDEN)
        }
        assertTrue(l.contents.filter { Explorer.isContentVisible(ex, it, defs[it.defId]?.kind) }
            .all { it.cardId == l.entrance!!.id && defs[it.defId]!!.kind != ContentKind.TRAP })
    }

    @Test
    fun openingADoorRevealsTheNextCard() {
        val l = level(5, hidden = 0, trapped = 0)
        val ex = Explorer.start(l)
        val i = Explorer.visibleDoors(l, ex).first()
        val r = Explorer.setDoorOpen(l, ex, i, true)
        assertFalse(r.trapTriggered)
        assertEquals(l.doors[i].other(l.entrance!!.id), r.revealedCard)
        assertTrue(i in r.exploration.openDoors)
        // Closing keeps the room on the map.
        val closed = Explorer.setDoorOpen(l, r.exploration, i, false).exploration
        assertFalse(i in closed.openDoors)
        assertTrue(r.revealedCard!! in closed.revealedCards)
    }

    @Test
    fun trappedDoorTriggersOnce() {
        val l = level(5, hidden = 0, trapped = 100).let { it.copy(doors = it.doors.map { d -> d.copy(trapped = true) }) }
        val ex = Explorer.start(l)
        val i = Explorer.visibleDoors(l, ex).first()
        val r = Explorer.setDoorOpen(l, ex, i, true)
        assertTrue(r.trapTriggered)
        val closed = Explorer.setDoorOpen(l, r.exploration, i, false).exploration
        assertFalse(Explorer.setDoorOpen(l, closed, i, true).trapTriggered)
    }

    @Test
    fun disarmedTrapDoesNotTrigger() {
        val l = level(5).let { it.copy(doors = it.doors.map { d -> d.copy(type = DoorType.NORMAL, trapped = true) }) }
        val ex = Explorer.start(l)
        val i = Explorer.visibleDoors(l, ex).first()
        val d = l.doors[i]
        val s = Explorer.search(l, ex, d.x, d.y, 100, 1, defs)
        assertTrue(i in s.exploration.knownDoorTraps)
        val disarmed = Explorer.disarmDoorTrap(s.exploration, i)
        assertFalse(Explorer.setDoorOpen(l, disarmed, i, true).trapTriggered)
    }

    @Test
    fun searchRevealsHiddenDoorsNearbyOnlyOnSuccess() {
        val l = level(9).let { it.copy(doors = it.doors.map { d -> d.copy(type = DoorType.HIDDEN) }) }
        val ex = Explorer.start(l)
        assertTrue(Explorer.visibleDoors(l, ex).isEmpty())
        val d = l.doors.first { it.connects(l.entrance!!.id) }
        val i = l.doors.indexOf(d)
        val fail = Explorer.search(l, ex, d.x, d.y, 40, 41, defs)
        assertFalse(fail.success)
        assertEquals(ex, fail.exploration)
        val ok = Explorer.search(l, ex, d.x, d.y, 40, 40, defs)
        assertTrue(ok.success)
        assertTrue(i in ok.exploration.foundDoors)
        assertTrue(Explorer.isDoorVisible(l, ok.exploration, i))
        assertNotNull(Explorer.doorNear(l, ok.exploration, Explorer.doorCenter(d).first, Explorer.doorCenter(d).second))
        // Doors far away from the searched square stay hidden.
        for (j in ok.exploration.foundDoors) {
            val o = l.doors[j]
            val near = (o.x in d.x - 1..d.x + 1 && o.y in d.y - 1..d.y + 1) ||
                (o.x + o.dir.dx in d.x - 1..d.x + 1 && o.y + o.dir.dy in d.y - 1..d.y + 1)
            assertTrue(near)
        }
    }

    @Test
    fun searchFindsTrapTokens() {
        for (seed in 1L..200L) {
            val l = level(seed)
            val trap = l.contents.firstOrNull { defs[it.defId]!!.kind == ContentKind.TRAP } ?: continue
            val ex = Explorer.start(l).let { it.copy(revealedCards = it.revealedCards + trap.cardId) }
            assertFalse(Explorer.isContentVisible(ex, trap, ContentKind.TRAP))
            val r = Explorer.search(l, ex, trap.x, trap.y, 100, 100, defs)
            assertTrue(Explorer.isContentVisible(r.exploration, trap, ContentKind.TRAP))
            return
        }
        error("no level with a trap token")
    }

    @Test
    fun cannotOpenAnUnseenDoor() {
        val l = level(11, hidden = 0)
        val ex = Explorer.start(l)
        val far = l.doors.indices.firstOrNull { !Explorer.isDoorVisible(l, ex, it) } ?: return
        val r = Explorer.setDoorOpen(l, ex, far, true)
        assertEquals(ex, r.exploration)
        assertNull(r.revealedCard)
    }
}
