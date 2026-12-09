package no.drageridder.levels

import no.drageridder.levels.generator.LevelEditor
import no.drageridder.levels.generator.LevelGenerator
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.CardType
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.Defaults
import no.drageridder.levels.model.Dir
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.RoomRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelGeneratorTest {

    private fun problems(level: Level, types: List<CardType>, defs: List<ContentDef>): List<String> {
        val errs = mutableListOf<String>()
        val owner = HashMap<Pair<Int, Int>, Int>()
        for (c in level.cards) for (cell in c.cells()) {
            if (cell in owner) errs += "overlap at $cell"
            owner[cell] = c.id
        }
        for ((t, n) in level.cardUsage()) if (n > types.first { it.id == t }.count) errs += "too many $t"
        for ((d, n) in level.contentUsage()) if (n > defs.first { it.id == d }.count) errs += "too many $d"
        for (d in level.doors) {
            if (owner[d.x to d.y] != d.a) errs += "door start not in card ${d.a}"
            if (owner[d.x + d.dir.dx to d.y + d.dir.dy] != d.b) errs += "door end not in card ${d.b}"
            for (id in listOf(d.a, d.b)) {
                val c = level.card(id)!!
                if (c.kind == CardKind.HALLWAY && c.w != c.h) {
                    val side = if (id == d.a) d.dir else d.dir.opposite
                    val shortEnd = if (c.w < c.h) side == Dir.N || side == Dir.S else side == Dir.E || side == Dir.W
                    if (!shortEnd) errs += "corridor door on long side"
                }
            }
        }
        if (level.depths().size != level.cards.size) errs += "not all cards reachable"
        if (level.cards.count { it.role == RoomRole.ENTRANCE } != 1) errs += "must have exactly one entrance"
        val used = HashSet<Pair<Int, Int>>()
        for (p in level.contents) {
            if (!level.card(p.cardId)!!.contains(p.x, p.y)) errs += "token outside its card"
            if (!used.add(p.x to p.y)) errs += "two tokens on one square"
        }
        return errs
    }

    @Test
    fun manySeedsProduceValidLevels() {
        for (seed in 1L..500L) {
            val s = GeneratorSettings(
                targetCards = (seed % 25 + 1).toInt(), exitCount = (seed % 3 + 1).toInt(),
                extraConnections = (seed % 4).toInt(), branching = ((seed * 7) % 101).toInt(),
                enemyCount = (seed % 10).toInt(), rewardCount = (seed % 5).toInt(),
                trapCount = (seed % 4).toInt(), difficulty = (seed % 5 + 1).toInt(), seed = seed,
            )
            val level = LevelGenerator(Defaults.cardTypes, s).generate("t", Defaults.contentDefs).level
            assertEquals("seed $seed", emptyList<String>(), problems(level, Defaults.cardTypes, Defaults.contentDefs))
        }
    }

    @Test
    fun sameSeedSameLevel() {
        val s = GeneratorSettings(targetCards = 15, seed = 1234)
        val a = LevelGenerator(Defaults.cardTypes, s).generate("x", Defaults.contentDefs).level
        val b = LevelGenerator(Defaults.cardTypes, s).generate("x", Defaults.contentDefs).level
        assertEquals(a, b)
    }

    @Test
    fun respectsSmallInventory() {
        val types = listOf(CardType("a", "A", 2, 2, 2), CardType("h", "H", 1, 3, 1, CardKind.HALLWAY))
        val r = LevelGenerator(types, GeneratorSettings(targetCards = 10, seed = 5)).generate("s")
        assertEquals(3, r.level.cards.size)
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test
    fun guardExitPutsStrongestEnemyOnExit() {
        val s = GeneratorSettings(targetCards = 12, exitCount = 1, guardExit = true, seed = 99)
        val level = LevelGenerator(Defaults.cardTypes, s).generate("g", Defaults.contentDefs).level
        val exit = level.exits.single()
        val dragonCard = level.contents.first { it.defId == "dragon" }.cardId
        assertTrue(dragonCard == exit.id || dragonCard in level.neighbors(exit.id))
    }

    @Test
    fun entranceIsSafe() {
        for (seed in 1L..100L) {
            val s = GeneratorSettings(targetCards = 8, enemyCount = 12, trapCount = 4, safeEntrance = true, seed = seed)
            val level = LevelGenerator(Defaults.cardTypes, s).generate("e", Defaults.contentDefs).level
            val entrance = level.entrance!!.id
            val defs = Defaults.contentDefs.associateBy { it.id }
            assertTrue(level.contents.none { it.cardId == entrance && defs.getValue(it.defId).kind != no.drageridder.levels.model.ContentKind.REWARD })
        }
    }

    @Test
    fun editorMovesAndRoles() {
        val level = LevelGenerator(Defaults.cardTypes, GeneratorSettings(targetCards = 6, seed = 7))
            .generate("e", Defaults.contentDefs).level
        val other = level.cards.last()
        val moved = LevelEditor.setRole(level, other.id, RoomRole.ENTRANCE)
        assertEquals(1, moved.cards.count { it.role == RoomRole.ENTRANCE })
        assertEquals(other.id, moved.entrance!!.id)

        val token = level.contents.first()
        val free = level.cards.flatMap { it.cells() }.first { (x, y) -> level.contentAt(x, y) == null }
        val after = LevelEditor.moveContent(level, token.id, free.first, free.second)
        assertEquals(free, after.contents.first { it.id == token.id }.let { it.x to it.y })
    }

    private fun doorSettings(seed: Long, hidden: Int, locked: Int, trapped: Int) = GeneratorSettings(
        targetCards = (seed % 25 + 2).toInt(), exitCount = (seed % 3 + 1).toInt(),
        extraConnections = (seed % 4).toInt(), branching = ((seed * 7) % 101).toInt(),
        hiddenDoorChance = hidden, lockedDoorChance = locked, trappedDoorChance = trapped, seed = seed,
    )

    @Test
    fun hiddenDoorsNeverCutOffAnExit() {
        for (seed in 1L..300L) {
            val level = LevelGenerator(Defaults.cardTypes, doorSettings(seed, 100, 30, 30))
                .generate("t", Defaults.contentDefs).level
            val visible = level.copy(doors = level.doors.filter { it.type != DoorType.HIDDEN })
            val reach = visible.depths()
            for (exit in level.exits) assertTrue("seed $seed exit #${exit.id}", exit.id in reach)
        }
    }

    @Test
    fun doorChancesAreRespected() {
        for (seed in 1L..100L) {
            val none = LevelGenerator(Defaults.cardTypes, doorSettings(seed, 0, 0, 0)).generate("t").level
            assertTrue(none.doors.all { it.type == DoorType.NORMAL && !it.trapped })

            val allLocked = LevelGenerator(Defaults.cardTypes, doorSettings(seed, 0, 100, 0)).generate("t").level
            assertTrue(allLocked.doors.all { it.type == DoorType.LOCKED })

            val traps = LevelGenerator(Defaults.cardTypes, doorSettings(seed, 0, 0, 100)).generate("t").level
            val entrance = traps.entrance!!.id
            // Safe entrance is on by default: every door except the entrance's is trapped.
            assertTrue(traps.doors.all { it.trapped == !it.connects(entrance) })
        }
    }

    @Test
    fun doorTypesDontChangeTheLayout() {
        val a = LevelGenerator(Defaults.cardTypes, doorSettings(42, 0, 0, 0)).generate("x", Defaults.contentDefs).level
        val b = LevelGenerator(Defaults.cardTypes, doorSettings(42, 50, 50, 50)).generate("x", Defaults.contentDefs).level
        assertEquals(a.cards, b.cards)
        assertEquals(a.contents, b.contents)
        assertEquals(a.doors.map { it.copy(type = DoorType.NORMAL, trapped = false) }, b.doors.map { it.copy(type = DoorType.NORMAL, trapped = false) })
    }

    @Test
    fun editDoor() {
        val level = LevelGenerator(Defaults.cardTypes, doorSettings(7, 0, 0, 0)).generate("x").level
        val d = level.doors.first()
        val after = LevelEditor.setDoor(level, d, type = DoorType.LOCKED, trapped = true)
        assertEquals(DoorType.LOCKED, after.doors.first().type)
        assertTrue(after.doors.first().trapped)
        assertEquals(level.doors.drop(1), after.doors.drop(1))
    }

    // ------------------------------------------------------------ spacing

    /** Pairs of cards with no empty square between them (side or corner) and no door joining them. */
    private fun touchingWithoutDoor(level: Level): List<Pair<Int, Int>> {
        val owner = HashMap<Pair<Int, Int>, Int>()
        for (c in level.cards) for (cell in c.cells()) owner[cell] = c.id
        val joined = level.doors.map { minOf(it.a, it.b) to maxOf(it.a, it.b) }.toSet()
        val result = HashSet<Pair<Int, Int>>()
        for (c in level.cards) for (y in c.y - 1..c.y + c.h) for (x in c.x - 1..c.x + c.w) {
            val o = owner[x to y] ?: continue
            if (o == c.id) continue
            val pair = minOf(o, c.id) to maxOf(o, c.id)
            if (pair !in joined) result += pair
        }
        return result.sortedWith(compareBy({ it.first }, { it.second }))
    }

    @Test
    fun cardsWithoutADoorKeepAGap() {
        for (seed in 1L..500L) {
            val s = GeneratorSettings(
                targetCards = (seed % 25 + 1).toInt(), exitCount = (seed % 3 + 1).toInt(),
                extraConnections = (seed % 4).toInt(), branching = ((seed * 7) % 101).toInt(), seed = seed,
            )
            val level = LevelGenerator(Defaults.cardTypes, s).generate("t").level
            assertEquals("seed $seed", emptyList<Pair<Int, Int>>(), touchingWithoutDoor(level))
        }
    }

    @Test
    fun extraConnectionsStillMakeLoops() {
        var withLoop = 0
        for (seed in 1L..100L) {
            val s = GeneratorSettings(targetCards = 15, extraConnections = 2, seed = seed)
            val level = LevelGenerator(Defaults.cardTypes, s).generate("t").level
            assertEquals(15, level.cards.size)
            if (level.doors.size > level.cards.size - 1) withLoop++
        }
        assertTrue("only $withLoop of 100 levels have a loop", withLoop >= 40)
    }

    @Test
    fun bigPiecesKeepGapsAndReachTheirSize() {
        // Only big halls and long corridors.
        val types = listOf(CardType("big", "Hall 3x3", 3, 3, 12), CardType("c", "Corridor 1x4", 1, 4, 12, CardKind.HALLWAY))
        for (seed in 1L..50L) {
            val s = GeneratorSettings(targetCards = 24, extraConnections = 3, seed = seed)
            val r = LevelGenerator(types, s).generate("t", Defaults.contentDefs)
            assertEquals("seed $seed", 24, r.level.cards.size)
            assertEquals("seed $seed", emptyList<String>(), problems(r.level, types, Defaults.contentDefs))
            assertEquals("seed $seed", emptyList<Pair<Int, Int>>(), touchingWithoutDoor(r.level))
        }
    }
}
