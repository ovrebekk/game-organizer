package no.drageridder.levels.data

import android.content.Context
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.CardType
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Defaults
import no.drageridder.levels.model.Dir
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.GeneratorSettings
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.PlacedCard
import no.drageridder.levels.model.PlacedContent
import no.drageridder.levels.model.RoomRole
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The user's box contents and generator preferences. */
data class AppConfig(
    val cardTypes: List<CardType> = Defaults.cardTypes,
    val contentDefs: List<ContentDef> = Defaults.contentDefs,
    val settings: GeneratorSettings = GeneratorSettings(),
)

/** A saved level, with a snapshot of the card/content types it was made with. */
data class SavedLevel(
    val id: String,
    val savedAt: Long,
    val level: Level,
    val cardTypes: List<CardType>,
    val contentDefs: List<ContentDef>,
)

class Storage(context: Context) {
    private val dir = context.filesDir
    private val configFile = File(dir, "config.json")
    private val levelsDir = File(dir, "levels").apply { mkdirs() }

    fun loadConfig(): AppConfig = try {
        if (configFile.exists()) Json.config(JSONObject(configFile.readText())) else AppConfig()
    } catch (e: Exception) {
        AppConfig()
    }

    fun saveConfig(config: AppConfig) {
        configFile.writeText(Json.config(config).toString())
    }

    fun listLevels(): List<SavedLevel> =
        (levelsDir.listFiles { f -> f.extension == "json" } ?: emptyArray())
            .mapNotNull { f -> runCatching { Json.saved(JSONObject(f.readText())) }.getOrNull() }
            .sortedByDescending { it.savedAt }

    fun saveLevel(saved: SavedLevel) {
        File(levelsDir, "${saved.id}.json").writeText(Json.saved(saved).toString(2))
    }

    fun deleteLevel(id: String) {
        File(levelsDir, "$id.json").delete()
    }
}

/** Hand-written JSON mapping using Android's built-in org.json (no extra dependencies). */
object Json {
    // ---- card types
    fun cardType(t: CardType) = JSONObject()
        .put("id", t.id).put("name", t.name).put("w", t.width).put("h", t.height)
        .put("count", t.count).put("kind", t.kind.name)

    fun cardType(o: JSONObject) = CardType(
        o.getString("id"), o.getString("name"), o.getInt("w"), o.getInt("h"), o.getInt("count"),
        enumOr(o.optString("kind"), CardKind.ROOM),
    )

    // ---- content defs
    fun contentDef(d: ContentDef) = JSONObject()
        .put("id", d.id).put("name", d.name).put("kind", d.kind.name)
        .put("strength", d.strength).put("count", d.count).put("effect", d.effect)

    fun contentDef(o: JSONObject) = ContentDef(
        o.getString("id"), o.getString("name"), enumOr(o.optString("kind"), ContentKind.ENEMY),
        o.getInt("strength"), o.getInt("count"), o.optString("effect", ""),
    )

    // ---- settings
    fun settings(s: GeneratorSettings) = JSONObject()
        .put("targetCards", s.targetCards).put("exitCount", s.exitCount)
        .put("extraConnections", s.extraConnections).put("branching", s.branching)
        .put("enemyCount", s.enemyCount).put("rewardCount", s.rewardCount).put("trapCount", s.trapCount)
        .put("difficulty", s.difficulty).put("guardExit", s.guardExit).put("safeEntrance", s.safeEntrance)
        .put("hiddenDoorChance", s.hiddenDoorChance).put("lockedDoorChance", s.lockedDoorChance)
        .put("trappedDoorChance", s.trappedDoorChance)
        .apply { s.seed?.let { put("seed", it) } }

    fun settings(o: JSONObject): GeneratorSettings {
        val d = GeneratorSettings()
        return GeneratorSettings(
            targetCards = o.optInt("targetCards", d.targetCards),
            exitCount = o.optInt("exitCount", d.exitCount),
            extraConnections = o.optInt("extraConnections", d.extraConnections),
            branching = o.optInt("branching", d.branching),
            enemyCount = o.optInt("enemyCount", d.enemyCount),
            rewardCount = o.optInt("rewardCount", d.rewardCount),
            trapCount = o.optInt("trapCount", d.trapCount),
            difficulty = o.optInt("difficulty", d.difficulty),
            guardExit = o.optBoolean("guardExit", d.guardExit),
            safeEntrance = o.optBoolean("safeEntrance", d.safeEntrance),
            hiddenDoorChance = o.optInt("hiddenDoorChance", d.hiddenDoorChance),
            lockedDoorChance = o.optInt("lockedDoorChance", d.lockedDoorChance),
            trappedDoorChance = o.optInt("trappedDoorChance", d.trappedDoorChance),
            seed = if (o.has("seed")) o.getLong("seed") else null,
        )
    }

    // ---- config
    fun config(c: AppConfig) = JSONObject()
        .put("cardTypes", JSONArray(c.cardTypes.map { cardType(it) }))
        .put("contentDefs", JSONArray(c.contentDefs.map { contentDef(it) }))
        .put("settings", settings(c.settings))

    fun config(o: JSONObject) = AppConfig(
        cardTypes = o.optJSONArray("cardTypes")?.objects()?.map { cardType(it) }?.distinctBy { it.id } ?: Defaults.cardTypes,
        contentDefs = o.optJSONArray("contentDefs")?.objects()?.map { contentDef(it) }?.distinctBy { it.id } ?: Defaults.contentDefs,
        settings = o.optJSONObject("settings")?.let { settings(it) } ?: GeneratorSettings(),
    )

    // ---- level
    fun level(l: Level) = JSONObject()
        .put("name", l.name).put("seed", l.seed)
        .put("cards", JSONArray(l.cards.map {
            JSONObject().put("id", it.id).put("type", it.typeId).put("x", it.x).put("y", it.y)
                .put("w", it.w).put("h", it.h).put("rotated", it.rotated)
                .put("kind", it.kind.name).put("role", it.role.name)
        }))
        .put("doors", JSONArray(l.doors.map {
            JSONObject().put("a", it.a).put("b", it.b).put("x", it.x).put("y", it.y).put("dir", it.dir.name)
                .put("type", it.type.name).put("trapped", it.trapped)
        }))
        .put("contents", JSONArray(l.contents.map {
            JSONObject().put("id", it.id).put("def", it.defId).put("card", it.cardId).put("x", it.x).put("y", it.y)
        }))

    fun level(o: JSONObject) = Level(
        name = o.optString("name", "Level"),
        seed = o.optLong("seed", 0L),
        cards = o.getJSONArray("cards").objects().map {
            PlacedCard(
                it.getInt("id"), it.getString("type"), it.getInt("x"), it.getInt("y"),
                it.getInt("w"), it.getInt("h"), it.optBoolean("rotated"),
                enumOr(it.optString("kind"), CardKind.ROOM), enumOr(it.optString("role"), RoomRole.NORMAL),
            )
        },
        doors = o.getJSONArray("doors").objects().map {
            // Levels saved before door types existed have only normal, untrapped doors.
            Door(
                it.getInt("a"), it.getInt("b"), it.getInt("x"), it.getInt("y"), enumOr(it.optString("dir"), Dir.N),
                enumOr(it.optString("type"), DoorType.NORMAL), it.optBoolean("trapped", false),
            )
        },
        contents = o.getJSONArray("contents").objects().map {
            PlacedContent(it.getInt("id"), it.getString("def"), it.getInt("card"), it.getInt("x"), it.getInt("y"))
        },
    )

    fun saved(s: SavedLevel) = JSONObject()
        .put("version", 1)
        .put("id", s.id).put("savedAt", s.savedAt)
        .put("level", level(s.level))
        .put("cardTypes", JSONArray(s.cardTypes.map { cardType(it) }))
        .put("contentDefs", JSONArray(s.contentDefs.map { contentDef(it) }))

    fun saved(o: JSONObject) = SavedLevel(
        id = o.getString("id"),
        savedAt = o.optLong("savedAt", 0L),
        level = level(o.getJSONObject("level")),
        cardTypes = o.optJSONArray("cardTypes")?.objects()?.map { cardType(it) } ?: emptyList(),
        contentDefs = o.optJSONArray("contentDefs")?.objects()?.map { contentDef(it) } ?: emptyList(),
    )

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
