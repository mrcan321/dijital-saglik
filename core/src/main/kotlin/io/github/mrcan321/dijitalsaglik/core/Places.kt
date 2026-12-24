package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
data class GeoPoint(val lat: Double, val lng: Double)

/** Haritada çizilen alan: tek nokta ve yarıçap (daire) ya da en az üç köşe (serbest şekil). */
@Serializable
data class Area(val points: List<GeoPoint>, val radiusMeters: Int? = null) {
    init {
        require(if (radiusMeters != null) points.size == 1 && radiusMeters > 0 else points.size >= 3)
    }

    val center: GeoPoint get() = GeoPoint(points.sumOf { it.lat } / points.size, points.sumOf { it.lng } / points.size)

    companion object {
        fun circle(center: GeoPoint, radiusMeters: Int) = Area(listOf(center), radiusMeters)
        fun polygon(points: List<GeoPoint>) = Area(points)
    }
}

/**
 * Kural bağlanabilen yer. Telefon [area] içindeyse **veya** [wifiNames] ağlarından birini görüyorsa oradadır;
 * ağa bağlanması gerekmez.
 */
@Serializable
data class Place(
    val id: String,
    val name: String,
    val area: Area? = null,
    val wifiNames: Set<String> = emptySet(),
    /** Gelince ve ayrılınca yöneticiye haber verilir. */
    val notify: Boolean = true,
    val closedApps: Set<String> = emptySet(),
    val closedGroups: Set<String> = emptySet(),
    /** Yalnızca anlık kilitte açık kalanlar çalışır. */
    val lockPhone: Boolean = false,
    val cameraOff: Boolean = false,
    /** Oradayken bütün günlük sürelere eklenir. */
    val extraMinutes: Int = 0,
    /** Oradayken süre, açma sayısı ve saat kilitleri işlemez. */
    val limitsOff: Boolean = false,
) {
    init {
        require(extraMinutes in 0..MINUTES_PER_DAY)
    }

    val hasRules: Boolean
        get() = closedApps.isNotEmpty() || closedGroups.isNotEmpty() || lockPhone || cameraOff || extraMinutes > 0 || limitsOff
}

@Serializable
data class LocationFix(val point: GeoPoint, val accuracyMeters: Int, val atMillis: Long) {
    /** Aradaki fark ölçüm hatasından ayırt edilemiyorsa telefon yerinde duruyor sayılır. */
    fun isSameSpot(other: GeoPoint, otherAccuracyMeters: Int): Boolean =
        other.distanceTo(point) <= max(ROUTE_STEP_METERS, max(accuracyMeters, otherAccuracyMeters))
}

/** Telefonun hangi yerlerde olduğu. Telefonda saklanır; yeniden başlayınca aynı yer için ikinci kez haber gitmez. */
@Serializable
data class Presence(
    val byArea: Set<String> = emptySet(),
    val byWifi: Set<String> = emptySet(),
    /** Yerin ağının en son görüldüğü an. */
    val wifiSeenAt: Map<String, Long> = emptyMap(),
) {
    val placeIds: Set<String> get() = byArea + byWifi

    /** Silinmiş veya alanı kaldırılmış yerleri unutur. */
    fun forPlaces(places: List<Place>): Presence {
        val withArea = places.filter { it.area != null }.mapTo(HashSet()) { it.id }
        val withWifi = places.filter { it.wifiNames.isNotEmpty() }.mapTo(HashSet()) { it.id }
        return Presence(byArea intersect withArea, byWifi intersect withWifi, wifiSeenAt.filterKeys { it in withWifi })
    }

    /**
     * Sınırda duran telefon için kural sürekli açılıp kapanmasın diye girmek ve çıkmak aynı mesafede olmaz.
     * Belirsiz bir ölçüm yer değiştirmez, son bilinen geçerli kalır.
     */
    fun withFix(places: List<Place>, fix: LocationFix): Presence = copy(
        byArea = places.filter { place ->
            val distance = place.area?.distanceTo(fix.point) ?: return@filter false
            if (place.id in byArea) {
                distance <= max(EXIT_MARGIN_METERS, fix.accuracyMeters)
            } else {
                distance <= 0 && (fix.accuracyMeters <= GOOD_ACCURACY_METERS || distance + fix.accuracyMeters <= 0)
            }
        }.mapTo(HashSet()) { it.id },
    )

    /** Ölçüm, telefonun yerlerden birinde olup olmadığını söyleyecek kadar kesin değil. */
    fun isUncertain(places: List<Place>, fix: LocationFix): Boolean = fix.accuracyMeters > GOOD_ACCURACY_METERS &&
        places.any { place -> place.area != null && kotlin.math.abs(place.area.distanceTo(fix.point)) < fix.accuracyMeters }

    /** Tarama ağı her seferinde yakalayamayabilir; bir süre görünmeyince ayrılmış sayılır. */
    fun withScan(places: List<Place>, visible: Set<String>, atMillis: Long): Presence {
        val seen = places.filter { place -> place.wifiNames.any { it in visible } }.associate { it.id to atMillis }
        val seenAt = wifiSeenAt + seen
        return copy(
            byWifi = (byWifi + seen.keys).filterTo(HashSet()) { atMillis - (seenAt[it] ?: 0) < WIFI_LOST_MILLIS },
            wifiSeenAt = seenAt,
        )
    }

    companion object {
        const val EXIT_MARGIN_METERS = 60
        const val GOOD_ACCURACY_METERS = 120
        const val WIFI_LOST_MILLIS = 6 * MILLIS_PER_MINUTE
    }
}

private const val EARTH_METERS = 6_371_000.0
private fun Double.toRadians() = this * PI / 180

fun GeoPoint.distanceTo(other: GeoPoint): Double {
    val a = sin((other.lat - lat).toRadians() / 2).pow(2) +
        cos(lat.toRadians()) * cos(other.lat.toRadians()) * sin((other.lng - lng).toRadians() / 2).pow(2)
    return 2 * EARTH_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

/** Alanın kenarına metre olarak uzaklık. İçeride eksidir. */
fun Area.distanceTo(point: GeoPoint): Double {
    if (radiusMeters != null) return points.single().distanceTo(point) - radiusMeters
    // Birkaç kilometrelik alanlarda yeryüzü düz sayılabilir: nokta merkez alınıp metreye çevrilir.
    val scale = cos(point.lat.toRadians())
    val corners = points.map {
        (it.lng - point.lng).toRadians() * EARTH_METERS * scale to (it.lat - point.lat).toRadians() * EARTH_METERS
    }
    var inside = false
    var nearest = Double.MAX_VALUE
    corners.indices.forEach { i ->
        val (ax, ay) = corners[i]
        val (bx, by) = corners[(i + 1) % corners.size]
        if ((ay > 0) != (by > 0) && 0 < (bx - ax) * (0 - ay) / (by - ay) + ax) inside = !inside
        val length = (bx - ax).pow(2) + (by - ay).pow(2)
        val t = if (length == 0.0) 0.0 else ((-ax * (bx - ax) - ay * (by - ay)) / length).coerceIn(0.0, 1.0)
        nearest = minOf(nearest, hypot(ax + t * (bx - ax), ay + t * (by - ay)))
    }
    return if (inside) -nearest else nearest
}

/** Telefonun yöneticiye gönderdiği son durum. */
@Serializable
data class LocationReport(
    val fix: LocationFix? = null,
    val placeIds: Set<String> = emptySet(),
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
    /** Telefonun gördüğü ağlar; yönetici yer eklerken buradan seçer. */
    val wifiNames: List<String> = emptyList(),
    val sos: Sos? = null,
    /** Cevaplanan konum sorusu. */
    val answered: String? = null,
)

/** Rotadaki bir durak: telefon [fromMillis] ile [untilMillis] arasında aynı yerdeydi. */
@Serializable
data class RoutePoint(val point: GeoPoint, val accuracyMeters: Int, val fromMillis: Long, val untilMillis: Long)

/** Aynı yerde kalınan ölçümler tek durakta toplanır; böylece evde geçen gün yüzlerce nokta olmaz. */
fun List<RoutePoint>.plusFix(fix: LocationFix): List<RoutePoint> {
    if (fix.accuracyMeters > ROUTE_WORST_ACCURACY_METERS) return this
    val last = lastOrNull()
    if (last != null && fix.atMillis <= last.untilMillis) return this
    if (last != null && fix.isSameSpot(last.point, last.accuracyMeters)) {
        // Aynı durakta daha kesin bir ölçüm geldiyse durak oraya taşınır.
        val better = fix.accuracyMeters < last.accuracyMeters
        return dropLast(1) + last.copy(
            point = if (better) fix.point else last.point,
            accuracyMeters = minOf(fix.accuracyMeters, last.accuracyMeters),
            untilMillis = fix.atMillis,
        )
    }
    return (this + RoutePoint(fix.point, fix.accuracyMeters, fix.atMillis, fix.atMillis)).takeLast(ROUTE_MAX_POINTS)
}

const val ROUTE_STEP_METERS = 75
const val ROUTE_WORST_ACCURACY_METERS = 500
const val ROUTE_MAX_POINTS = 800

/** Rota bu kadar gün saklanır, daha eskisi silinir. */
const val ROUTE_DAYS = 7

/** Birkaç dakikadan uzun kalınan durak. [placeName], tanımlı bir yerin içindeyse onun adıdır. */
data class Stop(val route: RoutePoint, val placeName: String?)

fun List<RoutePoint>.stops(places: List<Place>): List<Stop> =
    filter { it.untilMillis - it.fromMillis >= STOP_MILLIS }.map { point ->
        Stop(point, places.firstOrNull { place -> place.area?.let { it.distanceTo(point.point) <= Presence.EXIT_MARGIN_METERS } == true }?.name)
    }

private const val STOP_MILLIS = 5 * MILLIS_PER_MINUTE

/** Web haritalarının izdüşümü. Bütün dünya, sol üst köşesi 0, sağ alt köşesi 1 olan karedir. */
object Mercator {
    const val MAX_LATITUDE = 85.0511

    fun x(lng: Double): Double = (lng + 180) / 360

    fun y(lat: Double): Double {
        val s = sin(lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE).toRadians())
        return 0.5 - kotlin.math.ln((1 + s) / (1 - s)) / (4 * PI)
    }

    fun point(x: Double, y: Double) = GeoPoint(
        lat = kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * y))) * 180 / PI,
        lng = x * 360 - 180,
    )

    /** [lat] enleminde bir metrenin dünya karesindeki uzunluğu. */
    fun perMeter(lat: Double): Double = 1 / (2 * PI * EARTH_METERS * cos(lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE).toRadians()))
}
