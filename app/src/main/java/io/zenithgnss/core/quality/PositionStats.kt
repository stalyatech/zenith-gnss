package io.zenithgnss.core.quality

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/** Local east/north/up offset (m) from the mean. */
data class Enu(val e: Double, val n: Double, val u: Double, val fix: Int)

data class StatsSnapshot(
    val count: Int,
    val meanLat: Double, val meanLon: Double, val meanH: Double,
    val sdE: Double, val sdN: Double, val sdU: Double,
    val cep50: Double, val cep95: Double, val drms2: Double, val maxH: Double,
    val points: List<Enu>,
)

/**
 * Position spread statistics for a static session. Over small areas the
 * equirectangular approximation is enough (< 0.1 mm error over 1 km).
 */
class PositionStats(private val capacity: Int = 3600) {
    private val lat = DoubleArray(capacity)
    private val lon = DoubleArray(capacity)
    private val h = DoubleArray(capacity)
    private val fix = IntArray(capacity)
    private var head = 0
    var count = 0; private set

    @Synchronized
    fun add(latDeg: Double, lonDeg: Double, height: Double, fixClass: Int) {
        lat[head] = latDeg; lon[head] = lonDeg; h[head] = height; fix[head] = fixClass
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    @Synchronized
    fun clear() { head = 0; count = 0 }

    @Synchronized
    fun snapshot(maxPoints: Int = 600): StatsSnapshot? {
        if (count < 2) return null
        val idx = IntArray(count) { (head - count + it + capacity) % capacity }
        var mLat = 0.0; var mLon = 0.0; var mH = 0.0
        for (i in idx) { mLat += lat[i]; mLon += lon[i]; mH += h[i] }
        mLat /= count; mLon /= count; mH /= count
        val mPerDegLat = 111132.954 - 559.822 * cos(2 * mLat * PI / 180) + 1.175 * cos(4 * mLat * PI / 180)
        val mPerDegLon = 111412.84 * cos(mLat * PI / 180) - 93.5 * cos(3 * mLat * PI / 180)
        val pts = ArrayList<Enu>(count)
        val horiz = DoubleArray(count)
        var vE = 0.0; var vN = 0.0; var vU = 0.0; var maxH = 0.0
        idx.forEachIndexed { k, i ->
            val e = (lon[i] - mLon) * mPerDegLon
            val n = (lat[i] - mLat) * mPerDegLat
            val u = h[i] - mH
            vE += e * e; vN += n * n; vU += u * u
            horiz[k] = sqrt(e * e + n * n)
            if (horiz[k] > maxH) maxH = horiz[k]
            pts += Enu(e, n, u, fix[i])
        }
        vE /= (count - 1); vN /= (count - 1); vU /= (count - 1)
        val sorted = horiz.sortedArray()
        val step = maxOf(1, pts.size / maxPoints)
        return StatsSnapshot(
            count = count, meanLat = mLat, meanLon = mLon, meanH = mH,
            sdE = sqrt(vE), sdN = sqrt(vN), sdU = sqrt(vU),
            cep50 = percentile(sorted, 0.50), cep95 = percentile(sorted, 0.95),
            drms2 = 2 * sqrt(vE + vN), maxH = maxH,
            points = if (step == 1) pts else pts.filterIndexed { i, _ -> i % step == 0 || i == pts.lastIndex },
        )
    }

    companion object {
        fun percentile(sorted: DoubleArray, p: Double): Double {
            if (sorted.isEmpty()) return 0.0
            val x = p * (sorted.size - 1)
            val lo = x.toInt(); val hi = minOf(lo + 1, sorted.lastIndex)
            return sorted[lo] + (sorted[hi] - sorted[lo]) * (x - lo)
        }
    }
}
