package io.github.mrcan321.dijitalsaglik.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.net.toUri
import io.github.mrcan321.dijitalsaglik.app
import io.github.mrcan321.dijitalsaglik.core.Area
import io.github.mrcan321.dijitalsaglik.core.GeoPoint
import io.github.mrcan321.dijitalsaglik.core.Mercator
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Haritanın baktığı yer. Hesaplar [Mercator] dünya karesinde yapılır, enlem yalnızca girişte ve çıkışta kullanılır. */
@Stable
class MapCamera(center: GeoPoint = TURKEY, zoom: Double = 5.0) {
    var x by mutableDoubleStateOf(Mercator.x(center.lng))
        private set
    var y by mutableDoubleStateOf(Mercator.y(center.lat))
        private set
    var zoom by mutableDoubleStateOf(zoom)
        private set
    var size by mutableStateOf(Size.Zero)

    /** Haritayı kişi oynattı veya bir yere bakmak istedi. */
    var moved = false
    internal var tilePx by mutableDoubleStateOf(256.0)

    /** Dünya karesinin ekrandaki kenarı. */
    private val world: Double get() = tilePx * 2.0.pow(zoom)

    val center: GeoPoint get() = Mercator.point(x, y)

    fun toScreen(point: GeoPoint): Offset = toScreen(Mercator.x(point.lng), Mercator.y(point.lat))

    internal fun toScreen(wx: Double, wy: Double) =
        Offset(((wx - x) * world + size.width / 2).toFloat(), ((wy - y) * world + size.height / 2).toFloat())

    fun toPoint(offset: Offset): GeoPoint =
        Mercator.point(x + (offset.x - size.width / 2) / world, y + (offset.y - size.height / 2) / world)

    fun metersToPx(meters: Double, lat: Double): Float = (meters * Mercator.perMeter(lat) * world).toFloat()

    fun lookAt(point: GeoPoint, zoom: Double = max(this.zoom, 15.0)) {
        moved = true
        x = Mercator.x(point.lng)
        y = Mercator.y(point.lat)
        this.zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    /** Bütün noktalar kenarlarda biraz boşlukla görünsün. */
    fun fit(points: List<GeoPoint>, paddingMeters: Double = 0.0) {
        if (points.isEmpty() || size.width == 0f) return
        val pad = paddingMeters * Mercator.perMeter(points.first().lat)
        val xs = points.map { Mercator.x(it.lng) }
        val ys = points.map { Mercator.y(it.lat) }
        val width = max(xs.max() - xs.min() + 2 * pad, 1e-9)
        val height = max(ys.max() - ys.min() + 2 * pad, 1e-9)
        x = (xs.max() + xs.min()) / 2
        y = (ys.max() + ys.min()) / 2
        zoom = min(log2(size.width * 0.8 / width / tilePx), log2(size.height * 0.8 / height / tilePx)).coerceIn(MIN_ZOOM, 16.5)
    }

    internal fun gesture(pan: Offset, factor: Float, focus: Offset) {
        moved = true
        val fx = x + (focus.x - size.width / 2) / world
        val fy = y + (focus.y - size.height / 2) / world
        zoom = (zoom + log2(factor.toDouble())).coerceIn(MIN_ZOOM, MAX_ZOOM)
        x = (fx - (focus.x + pan.x - size.width / 2) / world).coerceIn(0.0, 1.0)
        y = (fy - (focus.y + pan.y - size.height / 2) / world).coerceIn(0.0, 1.0)
    }

    fun zoomBy(steps: Double) {
        moved = true
        zoom = (zoom + steps).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    internal fun visibleTiles(): List<Tile> {
        if (size.width == 0f) return emptyList()
        val level = zoom.roundToInt().coerceIn(0, MAX_ZOOM.toInt())
        val count = 1 shl level
        val halfX = size.width / 2 / world
        val halfY = size.height / 2 / world
        val columns = floor((x - halfX) * count).toInt().coerceAtLeast(0)..(ceil((x + halfX) * count).toInt() - 1).coerceAtMost(count - 1)
        val rows = floor((y - halfY) * count).toInt().coerceAtLeast(0)..(ceil((y + halfY) * count).toInt() - 1).coerceAtMost(count - 1)
        return rows.flatMap { row -> columns.map { Tile(level, it, row) } }
    }

    companion object {
        val TURKEY = GeoPoint(39.0, 35.0)
        const val MIN_ZOOM = 2.0
        const val MAX_ZOOM = 19.0
    }
}

@Composable
fun rememberMapCamera(): MapCamera = remember { MapCamera() }

/**
 * Sürüklenip yakınlaştırılabilen OpenStreetMap haritası. Üstüne çizilecekler [overlay] ile verilir.
 */
@Composable
fun MapView(
    camera: MapCamera,
    description: String,
    modifier: Modifier = Modifier,
    onTap: ((GeoPoint) -> Unit)? = null,
    overlay: DrawScope.(MapCamera) -> Unit,
) {
    val context = LocalContext.current
    val tiles = remember { context.app.tiles }
    var loaded by remember { mutableIntStateOf(0) }
    val tap by rememberUpdatedState(onTap)
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    with(LocalDensity.current) { camera.tilePx = TILE_DP.dp.toPx().toDouble() }

    LaunchedEffect(camera) {
        snapshotFlow { camera.visibleTiles() }.collectLatest { visible ->
            // Harita kaydırılırken geçilen karolar boşuna istenmesin.
            delay(150)
            coroutineScope {
                visible.filter { tiles.cached(it) == null }.forEach { tile -> launch { if (tiles.load(tile) != null) loaded++ } }
            }
        }
    }

    Box(modifier.clip(MaterialTheme.shapes.medium).background(empty)) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds()
                .semantics { contentDescription = description }
                .onSizeChanged { camera.size = it.toSize() }
                .pointerInput(camera) { detectTransformGestures { focus, pan, factor, _ -> camera.gesture(pan, factor, focus) } }
                .pointerInput(camera) {
                    detectTapGestures(
                        onDoubleTap = { camera.gesture(Offset.Zero, 2f, it) },
                        onTap = { tap?.invoke(camera.toPoint(it)) },
                    )
                },
        ) {
            loaded // Yeni karo gelince yeniden çizilsin.
            camera.visibleTiles().forEach { drawTile(tiles, camera, it) }
            overlay(camera)
        }
        Column(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallFloatingActionButton(onClick = { camera.zoomBy(1.0) }) { Text("+", Modifier.semantics { contentDescription = "Yakınlaştır" }) }
            SmallFloatingActionButton(onClick = { camera.zoomBy(-1.0) }) { Text("−", Modifier.semantics { contentDescription = "Uzaklaştır" }) }
        }
        Text(
            "© OpenStreetMap katkıcıları",
            Modifier.align(Alignment.BottomEnd).background(Color.White.copy(alpha = 0.8f))
                .clickable { context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.openstreetmap.org/copyright".toUri())) }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color(0xFF1A1A1A),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** Karo henüz inmediyse bir üst düzeydeki karonun ilgili parçası büyütülüp gösterilir. */
private fun DrawScope.drawTile(tiles: TileStore, camera: MapCamera, tile: Tile) {
    val count = (1 shl tile.zoom).toDouble()
    val from = camera.toScreen(tile.x / count, tile.y / count)
    val to = camera.toScreen((tile.x + 1) / count, (tile.y + 1) / count)
    val left = floor(from.x).toInt()
    val top = floor(from.y).toInt()
    val target = IntSize(floor(to.x).toInt() - left, floor(to.y).toInt() - top)
    for (up in 0..min(3, tile.zoom)) {
        val image = tiles.cached(Tile(tile.zoom - up, tile.x shr up, tile.y shr up)) ?: continue
        val part = image.width shr up
        drawImage(
            image,
            srcOffset = IntOffset((tile.x - (tile.x shr up shl up)) * part, (tile.y - (tile.y shr up shl up)) * part),
            srcSize = IntSize(part, part),
            dstOffset = IntOffset(left, top),
            dstSize = target,
            filterQuality = FilterQuality.Medium,
        )
        return
    }
}

/** Taralı alan. Harita okunur kalsın diye dolgu saydam, çizgiler seyrektir. */
fun DrawScope.drawArea(camera: MapCamera, area: Area, color: Color) {
    val path = Path()
    val radius = area.radiusMeters
    if (radius != null) {
        val center = area.points.single()
        val r = camera.metersToPx(radius.toDouble(), center.lat)
        val at = camera.toScreen(center)
        path.addOval(androidx.compose.ui.geometry.Rect(at, r))
    } else {
        path.addPolygon(area.points.map(camera::toScreen))
    }
    hatch(path, color)
    drawPath(path, color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
}

private fun Path.addPolygon(points: List<Offset>) {
    points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
    close()
}

private fun DrawScope.hatch(path: Path, color: Color) {
    drawPath(path, color.copy(alpha = 0.16f))
    val bounds = path.getBounds()
    val left = max(bounds.left, 0f)
    val right = min(bounds.right, size.width)
    val top = max(bounds.top, 0f)
    val bottom = min(bounds.bottom, size.height)
    if (left >= right || top >= bottom) return
    val step = 12.dp.toPx()
    val height = bottom - top
    clipPath(path) {
        // Sürüklerken çizgiler alanla birlikte kaysın diye başlangıç alanın köşesine bağlıdır.
        var start = left - height + ((bounds.left - top + bounds.top - left) % step)
        while (start < right) {
            drawLine(color.copy(alpha = 0.45f), Offset(start, bottom), Offset(start + height, top), 1.dp.toPx())
            start += step
        }
    }
}

/** Yarım kalmış serbest şekil: köşeler ve aralarındaki çizgi. */
fun DrawScope.drawCorners(camera: MapCamera, points: List<GeoPoint>, color: Color) {
    val at = points.map(camera::toScreen)
    at.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 2.dp.toPx(), StrokeCap.Round) }
    at.forEach { drawDot(it, color, 5.dp.toPx()) }
}

fun DrawScope.drawDot(at: Offset, color: Color, radius: Float) {
    drawCircle(Color.White, radius + 2.dp.toPx(), at)
    drawCircle(color, radius, at)
}

private const val TILE_DP = 192
