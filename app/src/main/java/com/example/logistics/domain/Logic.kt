package com.example.logistics.domain

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.*

data class Point(val lat: Double, val lon: Double)

/** Расстояние по прямой между двумя точками, км (формула гаверсинусов). */
fun haversineKm(a: Point, b: Point): Double {
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
    return 2 * 6371.0 * asin(sqrt(h))
}

/** Матрица поездок: км и минуты на свободной дороге. */
class Matrix(val km: Array<DoubleArray>, val min: Array<DoubleArray>)

/** Запасной расчёт без сети: дорога = прямая * 1.35, средняя скорость 30 км/ч. */
fun offlineMatrix(points: List<Point>): Matrix {
    val km = Array(points.size) { i -> DoubleArray(points.size) { j -> haversineKm(points[i], points[j]) * 1.35 } }
    val min = Array(points.size) { i -> DoubleArray(points.size) { j -> km[i][j] / 30.0 * 60 } }
    return Matrix(km, min)
}

object TrafficModel {
    /** Коэффициент замедления по часу суток. 1.0 = свободная дорога. */
    fun factor(hour: Int, weekend: Boolean): Double = when {
        hour >= 22 || hour < 6 -> 1.0
        weekend -> 1.15
        hour in 7..9 -> 1.7
        hour in 17..19 -> 1.8
        hour in 12..14 -> 1.3
        else -> 1.2
    }

    /** Самый свободный час выезда в рабочем интервале. */
    fun bestHour(from: Int, to: Int, weekend: Boolean): Int =
        (from..to).minByOrNull { factor(it % 24, weekend) } ?: from

    fun label(factor: Double): String = when {
        factor < 1.15 -> "свободно"
        factor < 1.45 -> "умеренные пробки"
        else -> "сильные пробки"
    }
}

/** Точка маршрута; after = индексы точек, которые надо посетить раньше (сначала забрать, потом отдать). */
data class Stop(val pvzId: Long, val pickup: Boolean, val point: Point, val after: Set<Int> = emptySet())

data class Estimate(val order: List<Int>, val km: Double, val minutes: Double, val cost: Double)

data class Tariff(val fuelPer100: Double, val fuelPrice: Double, val driverPerHour: Double)

object RouteOptimizer {
    private const val EXACT_LIMIT = 9

    fun estimate(order: List<Int>, m: Matrix, jam: DoubleArray, t: Tariff): Estimate {
        var km = 0.0
        var min = 0.0
        var fuel = 0.0
        for (k in 1 until order.size) {
            val a = order[k - 1]
            val b = order[k]
            val f = (jam[a] + jam[b]) / 2
            km += m.km[a][b]
            min += m.min[a][b] * f
            // в пробке расход растёт: половина процента замедления переходит в расход топлива
            fuel += m.km[a][b] * t.fuelPer100 / 100 * (1 + (f - 1) * 0.5)
        }
        return Estimate(order, km, min, fuel * t.fuelPrice + min / 60 * t.driverPerHour)
    }

    /** Порядок объезда с минимальной стоимостью. До 9 точек - полный перебор, дальше - ближайший сосед. */
    fun optimize(stops: List<Stop>, m: Matrix, jam: DoubleArray, t: Tariff): Estimate {
        if (stops.size > EXACT_LIMIT) return greedy(stops, m, jam, t)
        var best: Estimate? = null
        val path = ArrayList<Int>()
        fun dfs() {
            if (path.size == stops.size) {
                val e = estimate(path.toList(), m, jam, t)
                if (best == null || e.cost < best!!.cost) best = e
                return
            }
            for (i in stops.indices) {
                if (i in path || !path.containsAll(stops[i].after)) continue
                path.add(i)
                dfs()
                path.removeAt(path.lastIndex)
            }
        }
        dfs()
        return best ?: estimate(emptyList(), m, jam, t)
    }

    private fun greedy(stops: List<Stop>, m: Matrix, jam: DoubleArray, t: Tariff): Estimate {
        val path = ArrayList<Int>()
        while (path.size < stops.size) {
            val free = stops.indices.filter { it !in path && path.containsAll(stops[it].after) }
            val last = path.lastOrNull()
            path.add(if (last == null) free.first() else free.minByOrNull { m.min[last][it] * jam[it] }!!)
        }
        return estimate(path, m, jam, t)
    }
}

object LoadRules {
    fun totalKg(items: List<Pair<Int, Double>>): Double = items.sumOf { it.first * it.second }
    fun fits(weightKg: Double, maxKg: Double): Boolean = weightKg <= maxKg + 1e-9
}

/** Пароли хранятся только в виде "соль:хеш" (PBKDF2). */
object Passwords {
    private fun pbkdf2(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, 20_000, 160)).encoded

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun String.unhex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun hash(password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return salt.hex() + ":" + pbkdf2(password, salt).hex()
    }

    fun check(password: String, stored: String): Boolean {
        val parts = stored.split(":")
        return parts.size == 2 && pbkdf2(password, parts[0].unhex()).hex() == parts[1]
    }
}

fun chatKey(a: String, b: String): String = listOf(a, b).sorted().joinToString("|")
