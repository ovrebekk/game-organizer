package no.drageridder.levels.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.Layout
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import no.drageridder.levels.model.CardKind
import no.drageridder.levels.model.ContentDef
import no.drageridder.levels.model.ContentKind
import no.drageridder.levels.model.Dir
import no.drageridder.levels.model.Door
import no.drageridder.levels.model.DoorType
import no.drageridder.levels.model.Level
import no.drageridder.levels.model.RoomRole
import kotlin.math.floor
import kotlin.math.min

object MapColors {
    val background = Color(0xFF1E1B18)
    val gridDot = Color(0xFF3A342D)
    val room = Color(0xFFE8D9B5)
    val hallway = Color(0xFFBFAE8C)
    val entrance = Color(0xFFB9E0A5)
    val exit = Color(0xFFF2C46D)
    val border = Color(0xFF4A3B2A)
    val cellLine = Color(0x334A3B2A)
    val door = Color(0xFF8B5A2B)
    val lockedDoor = Color(0xFF55606B)
    val lockKeyhole = Color(0xFFF2C46D)
    val hiddenDoor = Color(0xFFB39DDB)
    val doorTrap = Color(0xFFE53935)
    val selected = Color(0xFF4FC3F7)
    val searchArea = Color(0x554FC3F7)
    val party = Color(0xFF1565C0)
    /** One colour per player, chosen to stand apart from each other and from monster/reward/trap tokens. */
    val players = listOf(
        Color(0xFF1E88E5), // blue
        Color(0xFF43A047), // green
        Color(0xFFFDD835), // yellow
        Color(0xFFD81B60), // pink
        Color(0xFF00ACC1), // cyan
        Color(0xFF8E24AA), // purple
    )
    fun player(index: Int) = players[((index % players.size) + players.size) % players.size]
    /** Text colour that reads well on a player colour. */
    fun onPlayer(index: Int) = if (player(index) == players[2]) Color.Black else Color.White
    val enemy = Color(0xFFC62828)
    val reward = Color(0xFFF9A825)
    val trap = Color(0xFF6A1B9A)
    val label = Color(0xFF4A3B2A)
}

/** A player drawn on the map in play mode. [color] indexes [MapColors.players]. */
data class PlayerMarker(val cell: Pair<Int, Int>, val color: Int, val label: String, val active: Boolean)

fun kindColor(kind: ContentKind?): Color = when (kind) {
    ContentKind.ENEMY -> MapColors.enemy
    ContentKind.REWARD -> MapColors.reward
    ContentKind.TRAP -> MapColors.trap
    null -> Color.Gray
}

/**
 * Draws the level as physical cards on a grid. Pinch to zoom, drag to pan, tap to select.
 * Taps are reported in grid coordinates.
 */
@Composable
fun MapCanvas(
    level: Level,
    defs: Map<String, ContentDef>,
    selectedCardId: Int?,
    selectedContentId: Int?,
    onTapCell: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Bounds to lay out the view by. In play mode this is the whole level, so the view doesn't jump as rooms appear. */
    fullBounds: IntArray? = null,
    /** Play mode: doors drawn as opened. */
    openDoors: Set<Door> = emptySet(),
    /** Play mode: door highlighted as selected. */
    selectedDoor: Door? = null,
    /** Play mode: centre of the highlighted 3×3 search area. */
    searchCell: Pair<Int, Int>? = null,
    /** The view always fits at least this many squares across and down, so a single small room isn't huge. */
    minCells: Int = 0,
    /** Play mode: the players on the map. */
    players: List<PlayerMarker> = emptyList(),
    /** Grid point (fractions of a square) to show [popup] next to. It follows pan and zoom. */
    popupAt: Pair<Float, Float>? = null,
    /** Content of a small card shown above (or below) [popupAt], kept on screen. */
    popup: (@Composable () -> Unit)? = null,
    /** If set, taps are reported as fractional grid coordinates here instead of to [onTapCell]. */
    onTapPoint: ((Float, Float) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val b = fullBounds ?: level.bounds()
        val cols = (b[2] - b[0]).coerceAtLeast(1)
        val rows = (b[3] - b[1]).coerceAtLeast(1)
        val margin = 0.6f
        val fitCell = min(
            widthPx / (cols.coerceAtLeast(minCells) + 2 * margin),
            heightPx / (rows.coerceAtLeast(minCells) + 2 * margin),
        )

        // View transform resets whenever a new layout (seed) is shown, or the area to fit changes (play mode).
        var zoom by remember(level.seed, b[0], b[1], cols, rows) { mutableFloatStateOf(1f) }
        var pan by remember(level.seed, b[0], b[1], cols, rows) { mutableStateOf(Offset.Zero) }

        val cell = fitCell * zoom
        val originX = (widthPx - cols * fitCell) / 2f
        val originY = (heightPx - rows * fitCell) / 2f
        // Screen position of grid point (gx, gy).
        val ox = originX + pan.x
        val oy = originY + pan.y

        val currentCell by rememberUpdatedState(cell)
        val currentOx by rememberUpdatedState(ox)
        val currentOy by rememberUpdatedState(oy)
        val currentBounds by rememberUpdatedState(b)
        val currentOnTap by rememberUpdatedState(onTapCell)
        val currentOnTapPoint by rememberUpdatedState(onTapPoint)

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(level.seed, cols, rows, widthPx, heightPx) {
                    detectTransformGestures { centroid, panChange, zoomChange, _ ->
                        val newZoom = (zoom * zoomChange).coerceIn(0.4f, 6f)
                        val actual = newZoom / zoom
                        // Keep the point under the fingers fixed while zooming.
                        val base = Offset(originX, originY)
                        val p = centroid - base - pan
                        pan = pan + panChange + p - p * actual
                        zoom = newZoom
                    }
                }
                .pointerInput(level.seed) {
                    detectTapGestures { pos ->
                        val c = currentCell
                        val fx = (pos.x - currentOx) / c + currentBounds[0]
                        val fy = (pos.y - currentOy) / c + currentBounds[1]
                        val point = currentOnTapPoint
                        if (point != null) point(fx, fy)
                        else currentOnTap(floor(fx).toInt(), floor(fy).toInt())
                    }
                }
        ) {
            drawRect(MapColors.background)
            drawLevel(level, defs, selectedCardId, selectedContentId, measurer, cell, ox, oy, b[0], b[1],
                b, openDoors, selectedDoor, searchCell, players)
        }

        if (popupAt != null && popup != null) {
            val px = ox + (popupAt.first - b[0]) * cell
            val py = oy + (popupAt.second - b[1]) * cell
            val gap = cell * 0.6f + with(density) { 6.dp.toPx() }
            // Fills the map but handles no touches itself, so taps outside the card still reach the map.
            Layout(content = popup, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val placeables = measurables.map { it.measure(loose) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    for (p in placeables) {
                        val x = (px - p.width / 2f).roundToInt().coerceIn(0, max(0, constraints.maxWidth - p.width))
                        var y = (py - gap - p.height).roundToInt()
                        if (y < 0) y = (py + gap).roundToInt()
                        y = y.coerceIn(0, max(0, constraints.maxHeight - p.height))
                        p.place(x, y)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawLevel(
    level: Level,
    defs: Map<String, ContentDef>,
    selectedCardId: Int?,
    selectedContentId: Int?,
    measurer: TextMeasurer,
    cell: Float,
    ox: Float,
    oy: Float,
    minX: Int,
    minY: Int,
    gridBounds: IntArray,
    openDoors: Set<Door>,
    selectedDoor: Door?,
    searchCell: Pair<Int, Int>?,
    players: List<PlayerMarker>,
) {
    fun sx(gx: Int) = ox + (gx - minX) * cell
    fun sy(gy: Int) = oy + (gy - minY) * cell

    // Grid dots for orientation.
    val b = gridBounds
    for (gy in b[1] - 1..b[3] + 1) for (gx in b[0] - 1..b[2] + 1) {
        drawCircle(MapColors.gridDot, radius = cell * 0.03f + 1f, center = Offset(sx(gx), sy(gy)))
    }

    val inset = cell * 0.04f
    val corner = CornerRadius(cell * 0.12f)

    // Cards.
    for (c in level.cards) {
        val fill = when (c.role) {
            RoomRole.ENTRANCE -> MapColors.entrance
            RoomRole.EXIT -> MapColors.exit
            RoomRole.NORMAL -> if (c.kind == CardKind.HALLWAY) MapColors.hallway else MapColors.room
        }
        val tl = Offset(sx(c.x) + inset, sy(c.y) + inset)
        val size = Size(c.w * cell - 2 * inset, c.h * cell - 2 * inset)
        drawRoundRect(fill, tl, size, corner)
        // Faint lines between the squares of the card.
        for (i in 1 until c.w) drawLine(MapColors.cellLine, Offset(sx(c.x + i), sy(c.y) + inset), Offset(sx(c.x + i), sy(c.y + c.h) - inset), strokeWidth = 1f)
        for (j in 1 until c.h) drawLine(MapColors.cellLine, Offset(sx(c.x) + inset, sy(c.y + j)), Offset(sx(c.x + c.w) - inset, sy(c.y + j)), strokeWidth = 1f)
        val selected = c.id == selectedCardId
        drawRoundRect(
            if (selected) MapColors.selected else MapColors.border, tl, size, corner,
            style = Stroke(width = if (selected) cell * 0.08f else cell * 0.035f),
        )
        // Card number (and IN / OUT) in the corner.
        val tag = when (c.role) {
            RoomRole.ENTRANCE -> "#${c.id} IN"
            RoomRole.EXIT -> "#${c.id} OUT"
            RoomRole.NORMAL -> "#${c.id}"
        }
        val fontPx = (cell * 0.17f).coerceIn(6f, 40f)
        val style = TextStyle(color = MapColors.label, fontSize = (fontPx / density).sp, fontWeight = FontWeight.Bold)
        val layout = measurer.measure(tag, style)
        if (layout.size.width < c.w * cell - inset * 4) {
            drawText(layout, topLeft = Offset(tl.x + cell * 0.06f, tl.y + cell * 0.03f))
        }
    }

    // Play mode: the 3×3 search area, clipped to the cards the players can see.
    if (searchCell != null) {
        val (scx, scy) = searchCell
        for (gy in scy - 1..scy + 1) for (gx in scx - 1..scx + 1) {
            if (level.cardAt(gx, gy) == null) continue
            drawRect(MapColors.searchArea, Offset(sx(gx), sy(gy)), Size(cell, cell))
        }
        drawRect(
            MapColors.selected, Offset(sx(scx - 1), sy(scy - 1)), Size(cell * 3, cell * 3),
            style = Stroke(width = cell * 0.04f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(cell * 0.12f, cell * 0.08f))),
        )
        drawRect(MapColors.selected, Offset(sx(scx), sy(scy)), Size(cell, cell), style = Stroke(width = cell * 0.06f))
    }

    // Doors: a short bar straddling the shared wall. The symbol depends on the door type.
    for (d in level.doors) {
        val cx = sx(d.x) + cell / 2f
        val cy = sy(d.y) + cell / 2f
        val center = Offset(cx + d.dir.dx * cell / 2f, cy + d.dir.dy * cell / 2f)
        drawDoor(
            center, horizontalWall = d.dir == Dir.N || d.dir == Dir.S, cell = cell, type = d.type,
            trapped = d.trapped, open = d in openDoors,
        )
        if (d == selectedDoor) drawCircle(MapColors.selected, cell * 0.32f, center, style = Stroke(cell * 0.07f))
    }

    // Monsters, rewards, traps.
    for (p in level.contents) {
        val def = defs[p.defId]
        val center = Offset(sx(p.x) + cell / 2f, sy(p.y) + cell / 2f + cell * 0.06f)
        val r = cell * 0.3f
        val color = kindColor(def?.kind)
        if (def?.kind == ContentKind.TRAP) {
            // Traps are squares so they are easy to tell from creatures.
            drawRoundRect(color, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r), CornerRadius(r * 0.25f))
        } else {
            drawCircle(color, r, center)
        }
        if (p.id == selectedContentId) {
            drawCircle(MapColors.selected, r * 1.25f, center, style = Stroke(cell * 0.07f))
        }
        val abbrev = (def?.name ?: "?").take(2)
        val text = if (def != null) "$abbrev${def.strength}" else abbrev
        val fontPx = (cell * 0.2f).coerceIn(6f, 48f)
        val layout = measurer.measure(
            text,
            TextStyle(color = Color.White, fontSize = (fontPx / density).sp, fontWeight = FontWeight.Bold),
        )
        drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
    }

    // Play mode: the players. A pawn-like disc with a white rim and the player's number. On a square that also
    // has a token, the player is drawn smaller in the corner so the token stays readable.
    for (pl in players) {
        val (px, py) = pl.cell
        val shared = level.contentAt(px, py) != null
        val r = if (shared) cell * 0.2f else cell * 0.32f
        val center = if (shared) Offset(sx(px) + cell * 0.74f, sy(py) + cell * 0.26f)
        else Offset(sx(px) + cell / 2f, sy(py) + cell / 2f)
        if (pl.active) drawCircle(MapColors.selected, r * 1.35f, center, style = Stroke(cell * 0.07f))
        drawCircle(Color.Black.copy(alpha = 0.35f), r * 1.08f, center + Offset(0f, r * 0.12f))
        drawCircle(MapColors.player(pl.color), r, center)
        drawCircle(Color.White, r, center, style = Stroke((r * 0.16f).coerceAtLeast(1.5f)))
        val fontPx = (r * 1.1f).coerceIn(6f, 48f)
        val layout = measurer.measure(
            pl.label,
            TextStyle(color = MapColors.onPlayer(pl.color), fontSize = (fontPx / density).sp, fontWeight = FontWeight.Bold),
        )
        drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
    }
}

/**
 * Draws one door symbol centred on [center], where [cell] is the size of a grid square.
 * Also used by the legend, so the map and the legend always match.
 *
 * - Normal: solid brown bar.
 * - Locked: dark iron bar with a gold keyhole.
 * - Hidden: dashed, see-through purple outline (it isn't on the table until found).
 * - Trapped (any type): a red warning triangle next to the door.
 * - Open (play mode): a hollow outline in the door's colour, so the way through is clear.
 */
fun DrawScope.drawDoor(center: Offset, horizontalWall: Boolean, cell: Float, type: DoorType, trapped: Boolean, open: Boolean = false) {
    val doorLen = cell * 0.42f
    val doorThick = cell * 0.2f
    val w = if (horizontalWall) doorLen else doorThick
    val h = if (horizontalWall) doorThick else doorLen
    val tl = Offset(center.x - w / 2, center.y - h / 2)
    val size = Size(w, h)
    val corner = CornerRadius(cell * 0.05f)
    if (open) {
        val color = when (type) {
            DoorType.NORMAL -> MapColors.door
            DoorType.LOCKED -> MapColors.lockedDoor
            DoorType.HIDDEN -> MapColors.hiddenDoor
        }
        drawRoundRect(MapColors.room, tl, size, corner)
        drawRoundRect(color, tl, size, corner, style = Stroke(width = (cell * 0.04f).coerceAtLeast(1.5f)))
    } else when (type) {
        DoorType.NORMAL -> drawRoundRect(MapColors.door, tl, size, corner)
        DoorType.LOCKED -> {
            drawRoundRect(MapColors.lockedDoor, tl, size, corner)
            drawCircle(MapColors.lockKeyhole, radius = doorThick * 0.3f, center = center)
        }
        DoorType.HIDDEN -> {
            drawRoundRect(MapColors.hiddenDoor.copy(alpha = 0.3f), tl, size, corner)
            val dash = (cell * 0.06f).coerceAtLeast(2f)
            drawRoundRect(
                MapColors.hiddenDoor, tl, size, corner,
                style = Stroke(
                    width = (cell * 0.035f).coerceAtLeast(1.5f),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.8f)),
                ),
            )
        }
    }
    if (trapped) {
        // Small warning triangle just past the end of the door, along the wall.
        val s = cell * 0.13f
        val along = doorLen / 2 + s * 1.1f
        val c = if (horizontalWall) Offset(center.x + along, center.y) else Offset(center.x, center.y + along)
        val tri = Path().apply {
            moveTo(c.x, c.y - s)
            lineTo(c.x + s, c.y + s * 0.8f)
            lineTo(c.x - s, c.y + s * 0.8f)
            close()
        }
        drawPath(tri, MapColors.doorTrap)
        drawPath(tri, MapColors.background, style = Stroke(width = (cell * 0.02f).coerceAtLeast(1f)))
        // Exclamation mark.
        val bar = (cell * 0.025f).coerceAtLeast(1f)
        drawLine(Color.White, Offset(c.x, c.y - s * 0.45f), Offset(c.x, c.y + s * 0.2f), strokeWidth = bar)
        drawCircle(Color.White, radius = bar * 0.6f, center = Offset(c.x, c.y + s * 0.5f))
    }
}
