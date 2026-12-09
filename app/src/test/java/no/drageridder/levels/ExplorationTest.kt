package no.drageridder.levels

import no.drageridder.levels.generator.LevelGenerator
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Defaults
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.Explorer
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.ActionCost
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.Dir
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.PlacedCard
import no.drageridder.levels.model.PlacedContent
import no.drageridder.levels.model.RoomRole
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
    /** Entrance 3x1 at (0,0)-(2,0), door east to a 1x3 corridor at (3,0)-(3,2). A pit in the corridor at (3,1). */
    private fun pitLevel(pitAt: Pair<Int, Int> = 3 to 1): Level = Level(
        name = "pit", seed = 1,
        cards = listOf(
            PlacedCard(1, "r", 0, 0, 3, 1, false, CardKind.ROOM, RoomRole.ENTRANCE),
            PlacedCard(2, "h", 3, 0, 1, 3, false, CardKind.HALLWAY),
        ),
        doors = listOf(Door(1, 2, 2, 0, Dir.E)),
        contents = listOf(PlacedContent(1, "pit", if (pitAt.first < 3) 1 else 2, pitAt.first, pitAt.second)),
    )

    /** Exploration with a single player standing on [at]. */
    private fun solo(l: Level, at: Pair<Int, Int>) =
        Explorer.start(l, 1).let { it.withPlayer(it.players.single().copy(pos = at)) }

    @Test
    fun playersStartOnSeparateEntranceSquares() {
        val l = pitLevel()
        val ex = Explorer.start(l, 2)
        assertEquals(listOf(1 to 0, 0 to 0), ex.players.map { it.pos })
        // Entrance has 3 squares: with 5 players, 2 wait outside.
        val five = Explorer.start(l, 5)
        assertEquals(3, five.players.count { it.pos != null })
        assertEquals(5, five.players.map { it.color }.toSet().size)
        assertEquals(1, five.activePlayer)
    }

    @Test
    fun playersCannotShareASquareButCanJumpOverEachOther() {
        val l = pitLevel(3 to 2)
        // Players on (0,0), (1,0), (2,0); open the door so the corridor can be reached.
        var ex = Explorer.setDoorOpen(l, Explorer.start(l, 3), 0, true).exploration
        val p1 = ex.player(1)!!.pos!!
        val p2 = ex.player(2)!!.pos!!
        assertFalse(Explorer.walk(l, ex, 1, p2, defs).moved)
        // Player 1 is in the middle; player 2 goes past to the corridor, over whoever is in the way.
        val far = ex.players.first { it.pos != p1 && it.pos!!.first == 0 }
        val r = Explorer.walk(l, ex, far.id, 3 to 0, defs)
        assertTrue(r.moved)
        assertEquals(3 to 0, r.exploration.player(far.id)!!.pos)
        ex = r.exploration
        assertEquals(3, ex.players.mapNotNull { it.pos }.toSet().size)
    }

    @Test
    fun walkingOverAHiddenPitSpringsIt() {
        val l = pitLevel()
        var ex = Explorer.setDoorOpen(l, Explorer.start(l, 1), 0, true).exploration
        val pit = l.contents.single()
        assertFalse(Explorer.isContentVisible(ex, pit, ContentKind.TRAP))
        val r = Explorer.walk(l, ex, 1, 3 to 2, defs)
        assertEquals(listOf(pit), r.sprung)
        assertEquals(3 to 2, r.exploration.active!!.pos)
        assertTrue(Explorer.isContentVisible(r.exploration, pit, ContentKind.TRAP))
        // Known now: walking back over it doesn't spring it again.
        ex = r.exploration
        assertTrue(Explorer.walk(l, ex, 1, 3 to 0, defs).sprung.isEmpty())
    }

    @Test
    fun jumpingOverAPlayerOnAHiddenPitDoesNotSpringIt() {
        val l = pitLevel(1 to 0)
        // Player 2 stands on the (still hidden) pit; player 1 jumps over it.
        val ex0 = Explorer.start(l, 2)
        val ex = ex0.withPlayer(ex0.player(1)!!.copy(pos = 0 to 0)).withPlayer(ex0.player(2)!!.copy(pos = 1 to 0))
        assertTrue(Explorer.walk(l, ex, 1, 2 to 0, defs).sprung.isEmpty())
    }

    @Test
    fun walkingToTheDoorSpringsAPitInTheRoom() {
        val l = pitLevel(2 to 0)
        val ex = solo(l, 0 to 0)
        val approach = Explorer.doorApproach(l, ex, 0, 1, defs)
        assertEquals(2 to 0, approach)
        val r = Explorer.walk(l, ex, 1, approach!!, defs)
        assertEquals(1, r.sprung.size)
    }

    @Test
    fun doorApproachSkipsASideWhereAnotherPlayerStands() {
        val l = pitLevel()
        val ex0 = Explorer.start(l, 2)
        val ex = ex0.withPlayer(ex0.player(1)!!.copy(pos = 0 to 0)).withPlayer(ex0.player(2)!!.copy(pos = 2 to 0))
        assertNull(Explorer.doorApproach(l, ex, 0, 1, defs))
    }

    @Test
    fun searchSpotIsInTheAreaAndFree() {
        val l = Level(
            "x", 1,
            listOf(PlacedCard(1, "r", 0, 0, 5, 1, false, CardKind.ROOM, RoomRole.ENTRANCE)),
            emptyList(), emptyList(),
        )
        val ex = solo(l, 0 to 0)
        assertEquals(3 to 0, Explorer.searchSpot(l, ex, 4, 0, 1, defs))
        assertEquals(0 to 0, Explorer.searchSpot(l, ex, 1, 0, 1, defs))
    }

    @Test
    fun foundPitIsNotSprungAndIsWalkedAroundWhenPossible() {
        val l = Level(
            "x", 1,
            listOf(PlacedCard(1, "r", 0, 0, 3, 3, false, CardKind.ROOM, RoomRole.ENTRANCE)),
            emptyList(),
            listOf(PlacedContent(1, "pit", 1, 1, 1)),
        )
        val ex = solo(l, 0 to 1)
        // Unknown: the straight way goes over it.
        assertEquals(1, Explorer.walk(l, ex, 1, 2 to 1, defs).sprung.size)
        // Found by a search: the player goes around it.
        val found = Explorer.search(l, ex, 1, 1, 100, 1, defs).exploration
        val route = Explorer.path(l, found, 0 to 1, 2 to 1, defs)!!
        assertFalse((1 to 1) in route)
        assertTrue(Explorer.walk(l, found, 1, 2 to 1, defs).sprung.isEmpty())
    }

    @Test
    fun cannotWalkThroughAClosedDoor() {
        val l = pitLevel()
        val ex = solo(l, 1 to 0).copy(revealedCards = setOf(1, 2))
        assertNull(Explorer.path(l, ex, 1 to 0, 3 to 2, defs))
        // No way there: the player stays put.
        val r = Explorer.walk(l, ex, 1, 3 to 2, defs)
        assertFalse(r.moved)
        assertEquals(ex, r.exploration)
    }

    @Test
    fun walkingCostsOnePointPerSquare() {
        val l = pitLevel(3 to 2)
        val ex = Explorer.setDoorOpen(l, solo(l, 0 to 0), 0, true).exploration
        assertEquals(6, ex.active!!.points)
        assertEquals(4, Explorer.moveCost(l, ex, 1, 3 to 1, defs))
        val r = Explorer.walk(l, ex, 1, 3 to 1, defs)
        assertEquals(4, r.cost)
        assertEquals(2, r.exploration.active!!.points)
        // 1 more square is fine, but not with a 3-point search on top.
        assertFalse(Explorer.walk(l, r.exploration, 1, 3 to 2, defs, extraCost = ActionCost.SEARCH).moved)
        assertTrue(Explorer.walk(l, r.exploration, 1, 3 to 0, defs).moved)
    }

    @Test
    fun notEnoughPointsMeansNoMove() {
        val l = pitLevel()
        val ex0 = Explorer.setDoorOpen(l, Explorer.start(l, 1, points = 2), 0, true).exploration
        val ex = ex0.withPlayer(ex0.active!!.copy(pos = 0 to 0))
        val r = Explorer.walk(l, ex, 1, 3 to 0, defs)
        assertFalse(r.moved)
        assertNotNull(r.reason)
        assertEquals(0 to 0, r.exploration.active!!.pos)
    }

    @Test
    fun nextRoundRefillsEveryone() {
        val l = pitLevel()
        var ex = Explorer.start(l, 3)
        ex = Explorer.spend(ex, 1, 5)
        ex = Explorer.spend(ex, 2, 3)
        assertEquals(listOf(1, 3, 6), ex.players.map { it.points })
        ex = Explorer.nextRound(ex)
        assertEquals(2, ex.round)
        assertEquals(listOf(6, 6, 6), ex.players.map { it.points })
    }

    @Test
    fun outsidePlayerPaysToComeIn() {
        val l = pitLevel()
        val ex = Explorer.start(l, 4)
        val outside = ex.players.single { it.pos == null }
        // Entry is (1,0), taken; coming in costs 1 and walking to... all 3 entrance squares are taken.
        assertNull(Explorer.moveCost(l, ex, outside.id, 1 to 0, defs))
        val opened = Explorer.setDoorOpen(l, ex, 0, true).exploration
        assertEquals(1 + 2, Explorer.moveCost(l, opened, outside.id, 3 to 0, defs))
    }

    @Test
    fun hitPointsStartAtEightAndStayInRange() {
        val l = pitLevel()
        var ex = Explorer.start(l, 2)
        assertEquals(listOf(8, 8), ex.players.map { it.hp })
        ex = Explorer.setHp(ex, 2, 3)
        assertEquals(3, ex.player(2)!!.hp)
        assertEquals(0, Explorer.setHp(ex, 2, -4).player(2)!!.hp)
        assertEquals(8, Explorer.setHp(ex, 2, 20).player(2)!!.hp)
    }

    @Test
    fun attackSpotIsNextToTheMonster() {
        val l = Level(
            "x", 1,
            listOf(PlacedCard(1, "r", 0, 0, 4, 1, false, CardKind.ROOM, RoomRole.ENTRANCE)),
            emptyList(),
            listOf(PlacedContent(1, "goblin", 1, 3, 0)),
        )
        val ex = solo(l, 0 to 0)
        assertEquals(2 to 0, Explorer.attackSpot(l, ex, 1, 3 to 0, defs))
        val beaten = Explorer.markDefeated(ex, 1)
        assertFalse(Explorer.isContentVisible(beaten, l.contents.single(), ContentKind.ENEMY))
    }
}
