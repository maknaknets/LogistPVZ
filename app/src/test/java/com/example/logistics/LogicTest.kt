package com.example.logistics

import com.example.logistics.domain.*
import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    private val a = Point(55.76, 37.60)
    private val b = Point(55.84, 37.57)
    private val c = Point(55.64, 37.62)
    private val tariff = Tariff(10.0, 60.0, 400.0)

    @Test fun distanceIsZeroForSamePoint() = assertEquals(0.0, haversineKm(a, a), 1e-9)

    @Test fun distanceOfOneDegreeLatitude() =
        assertEquals(111.2, haversineKm(Point(0.0, 0.0), Point(1.0, 0.0)), 0.5)

    @Test fun rushHourIsSlowerThanNight() =
        assertTrue(TrafficModel.factor(18, false) > TrafficModel.factor(3, false))

    @Test fun bestHourAvoidsRushHour() = assertEquals(10, TrafficModel.bestHour(7, 21, false))

    @Test fun pickupAlwaysBeforeDelivery() {
        val stops = listOf(Stop(1, false, a, setOf(1)), Stop(2, true, b), Stop(3, false, c, setOf(1)))
        val best = RouteOptimizer.optimize(stops, offlineMatrix(stops.map { it.point }), doubleArrayOf(1.0, 1.0, 1.0), tariff)
        assertTrue(best.order.indexOf(1) < best.order.indexOf(0))
        assertTrue(best.order.indexOf(1) < best.order.indexOf(2))
    }

    @Test fun optimizedRouteIsNotMoreExpensive() {
        val stops = listOf(Stop(1, true, b), Stop(2, false, c), Stop(3, false, a))
        val m = offlineMatrix(stops.map { it.point })
        val jam = doubleArrayOf(1.0, 1.0, 1.0)
        val plain = RouteOptimizer.estimate(listOf(0, 1, 2), m, jam, tariff)
        assertTrue(RouteOptimizer.optimize(stops, m, jam, tariff).cost <= plain.cost)
    }

    @Test fun trafficMakesRouteLongerAndDearer() {
        val m = offlineMatrix(listOf(a, b))
        val free = RouteOptimizer.estimate(listOf(0, 1), m, doubleArrayOf(1.0, 1.0), tariff)
        val jam = RouteOptimizer.estimate(listOf(0, 1), m, doubleArrayOf(2.0, 2.0), tariff)
        assertEquals(free.minutes * 2, jam.minutes, 1e-9)
        assertTrue(jam.cost > free.cost)
    }

    @Test fun manyStopsUseGreedyAndVisitAll() {
        val stops = (0..11).map { Stop(it.toLong(), true, Point(55.0 + it * 0.01, 37.0)) }
        val best = RouteOptimizer.optimize(stops, offlineMatrix(stops.map { it.point }), DoubleArray(12) { 1.0 }, tariff)
        assertEquals(12, best.order.toSet().size)
    }

    @Test fun overloadIsDetected() {
        val kg = LoadRules.totalKg(listOf(10 to 45.0, 10 to 20.0))
        assertEquals(650.0, kg, 1e-9)
        assertFalse(LoadRules.fits(kg, 600.0))
        assertTrue(LoadRules.fits(kg, 1500.0))
    }

    @Test fun passwordIsHashedAndChecked() {
        val stored = Passwords.hash("secret")
        assertFalse(stored.contains("secret"))
        assertTrue(Passwords.check("secret", stored))
        assertFalse(Passwords.check("Secret", stored))
    }

    @Test fun chatKeyIsSymmetric() = assertEquals(chatKey("a", "b"), chatKey("b", "a"))
}
