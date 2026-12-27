package com.example.logistics.ui

import android.widget.CheckBox
import com.example.logistics.MainActivity
import com.example.logistics.Screen
import com.example.logistics.data.*
import com.example.logistics.domain.*
import com.example.logistics.net.Osrm
import com.example.logistics.net.tomtomFactor
import java.text.SimpleDateFormat
import java.util.*

fun MainActivity.shipmentsScreen(): Screen = Screen("Заявки") { box ->
    val u = user ?: return@Screen
    val points = dao.pvzList()
    val products = dao.products()
    if (Role.manages(u.role)) box.button("+ Новая заявка") {
        choose("Откуда", points, { it.name }) { from ->
            choose("Куда", points.filter { it.id != from.id }, { it.name }) { to ->
                choose("Товар", products, { "${it.name} (${it.weightKg} кг)" }) { p ->
                    form("Количество", Field("Штук", number = true)) { v ->
                        act { repo.createShipment(from.id, to.id, p.id, v[0].toIntOrNull() ?: 0) }
                    }
                }
            }
        }
    }
    dao.shipments().filter { u.role != Role.STAFF || it.fromPvzId == u.pvzId || it.toPvzId == u.pvzId }.forEach { s ->
        val card = box.card("№${s.id} • ${statusName(s.status)}", "${s.fromName} → ${s.toName}\n${s.product} × ${s.qty} = ${"%.0f".format(s.qty * s.weightKg)} кг",
            s.tripId?.let { id -> { open(tripScreen(id)) } })
        if (u.role == Role.MANAGER && s.status == Status.NEW) card.button("Отменить заявку") { act { repo.cancelShipment(s.id) } }
    }
}

fun MainActivity.tripsScreen(): Screen = Screen("Рейсы") { box ->
    val u = user ?: return@Screen
    if (Role.manages(u.role)) box.button("+ Сформировать рейс") { open(newTripScreen()) }
    val couriers = dao.couriers().associateBy { it.id }
    val trips = dao.trips().filter { t ->
        when (u.role) {
            Role.COURIER -> t.courierId == u.courierId
            Role.STAFF -> dao.tripShipments(t.id).any { it.fromPvzId == u.pvzId || it.toPvzId == u.pvzId }
            else -> true
        }
    }
    if (trips.isEmpty()) box.label("Рейсов пока нет")
    trips.forEach { t ->
        box.card("Рейс №${t.id} • ${statusName(t.status)}", couriers[t.courierId]?.name ?: "") { open(tripScreen(t.id)) }
    }
}

private fun MainActivity.newTripScreen(): Screen = Screen("Новый рейс") { box ->
    val vehicles = dao.vehicles().filter { it.courierId != null }
    val couriers = dao.couriers().associateBy { it.id }
    val fresh = dao.shipments().filter { it.status == Status.NEW }
    var car: Vehicle? = null
    val picked = LinkedHashSet<Long>()
    val info = box.label("")
    fun update() {
        val kg = LoadRules.totalKg(fresh.filter { it.id in picked }.map { it.qty to it.weightKg })
        val c = car
        info.text = if (c == null) "Выберите автомобиль. Груз: ${"%.0f".format(kg)} кг"
        else "${c.plate}, ${couriers[c.courierId]?.name}: ${"%.0f".format(kg)} из ${"%.0f".format(c.maxLoadKg)} кг" +
            if (LoadRules.fits(kg, c.maxLoadKg)) "" else "  ⚠ ПЕРЕГРУЗ"
    }
    box.button("Выбрать автомобиль и курьера") {
        choose("Автомобиль", vehicles, { "${it.plate} • ${couriers[it.courierId]?.name} • до ${it.maxLoadKg} кг" }) { car = it; update() }
    }
    if (fresh.isEmpty()) box.label("Нет новых заявок: сначала создайте их")
    fresh.forEach { s ->
        box.add(CheckBox(this@newTripScreen).apply {
            text = "№${s.id} ${s.fromName} → ${s.toName}: ${s.product} × ${s.qty}"
            setOnCheckedChangeListener { _, on -> if (on) picked.add(s.id) else picked.remove(s.id); update() }
        })
    }
    box.button("Создать рейс") {
        val c = car
        if (c == null) toast("Выберите автомобиль")
        else act { repo.createTrip(c.courierId!!, c.id, picked.toList()) }
    }
    update()
}

/** Точки объезда: забор на ПВЗ-отправителях, выдача - после всех нужных заборов. */
suspend fun MainActivity.tripStops(rows: List<ShipmentRow>): List<Stop> {
    val pickups = rows.filter { it.status == Status.ASSIGNED }.map { it.fromPvzId }.distinct()
    val drops = rows.filter { it.status != Status.DELIVERED }.map { it.toPvzId }.distinct()
    suspend fun point(id: Long) = dao.pvz(id)!!.let { Point(it.lat, it.lon) }
    val result = pickups.map { Stop(it, true, point(it)) }.toMutableList()
    for (to in drops) {
        val need = rows.filter { it.toPvzId == to && it.status == Status.ASSIGNED }.map { pickups.indexOf(it.fromPvzId) }.toSet()
        result.add(Stop(to, false, point(to), need))
    }
    return result
}

fun MainActivity.tripScreen(tripId: Long): Screen = Screen("Рейс №$tripId") { box ->
    val u = user ?: return@Screen
    val trip = dao.trip(tripId) ?: return@Screen
    val car = dao.vehicle(trip.vehicleId) ?: return@Screen
    val courier = dao.courier(trip.courierId) ?: return@Screen
    val rows = dao.tripShipments(tripId)
    val weight = LoadRules.totalKg(rows.map { it.qty to it.weightKg })
    box.card(courier.name, "${car.plate} ${car.model}\nЗагрузка: ${"%.0f".format(weight)} из ${"%.0f".format(car.maxLoadKg)} кг\nСтатус: ${statusName(trip.status)}")

    rows.forEach { s ->
        val card = box.card("№${s.id} • ${statusName(s.status)}", "${s.fromName} → ${s.toName}\n${s.product} × ${s.qty}")
        val mine = Role.manages(u.role) || u.courierId == trip.courierId
        if (s.status == Status.ASSIGNED && (mine || u.pvzId == s.fromPvzId)) card.button("Отправить (товар забран)") { act { repo.advance(s.id) } }
        if (s.status == Status.PICKED && (mine || u.pvzId == s.toPvzId)) card.button("Принять (товар доставлен)") { act { repo.advance(s.id) } }
    }

    if (u.role == Role.MANAGER && trip.status == Status.ASSIGNED && rows.all { it.status == Status.ASSIGNED }) {
        box.button("Отменить рейс") { act { repo.cancelTrip(tripId) } }
    }

    val stops = tripStops(rows)
    if (stops.isEmpty()) return@Screen
    box.header("Маршрут с учётом пробок")
    val wait = box.label("Расчёт…")
    val points = stops.map { it.point }
    val online = Osrm.table(points)
    val matrix = online ?: offlineMatrix(points)
    val now = Calendar.getInstance()
    val weekend = now.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
    val hour = now.get(Calendar.HOUR_OF_DAY)
    val model = TrafficModel.factor(hour, weekend)
    val live = points.map { tomtomFactor(it, prefs.tomtomKey) }
    val jam = DoubleArray(points.size) { live[it] ?: model }
    val tariff = Tariff(car.fuelPer100, prefs.fuelPrice, prefs.driverRate)
    val best = RouteOptimizer.optimize(stops, matrix, jam, tariff)
    // для сравнения: объезд в порядке добавления заявок
    val plain = RouteOptimizer.estimate(stops.indices.toList(), matrix, jam, tariff)
    val names = best.order.mapIndexed { n, i ->
        "${n + 1}. ${dao.pvz(stops[i].pvzId)?.name} — ${if (stops[i].pickup) "забрать" else "выдать"}"
    }
    val bestHour = TrafficModel.bestHour(7, 21, weekend)
    val bestCost = RouteOptimizer.optimize(stops, matrix, DoubleArray(points.size) { TrafficModel.factor(bestHour, weekend) }, tariff)
    wait.text = names.joinToString("\n")
    val summary = "%.1f км, %.0f мин, %.0f ₽".format(best.km, best.minutes, best.cost)
    box.card(summary, "Дороги: ${TrafficModel.label(jam.average())} (x%.2f)\n".format(jam.average()) +
        "Источник пробок: ${if (live.any { it != null }) "TomTom" else "модель по времени суток"}\n" +
        "Расстояния: ${if (online != null) "OSRM" else "оценка без сети"}\n" +
        "Экономия от оптимизации: %.0f ₽, %.0f мин\n".format(plain.cost - best.cost, plain.minutes - best.minutes) +
        "Если выехать в $bestHour:00 — около %.0f мин, %.0f ₽".format(bestCost.minutes, bestCost.cost))

    val ordered = best.order.map { points[it] }
    box.button("Показать на карте") { open(mapScreen(ordered)) }
    box.button("Голосовой помощник: озвучить маршрут") { speak("Маршрут. " + names.joinToString(". ")) }
    box.button("Путевой лист в PDF") {
        val date = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
        exportPdf("waybill_$tripId.pdf", listOf("ПУТЕВОЙ ЛИСТ. Рейс №$tripId от $date", "",
            "Водитель: ${courier.name}, ВУ ${courier.license}", "Автомобиль: ${car.model}, ${car.plate}",
            "Груз: %.0f кг (максимум %.0f кг)".format(weight, car.maxLoadKg), "", "Маршрут:") + names +
            listOf("", "Расчёт: $summary", "", "Накладные:") +
            rows.map { "№${it.id}: ${it.product} × ${it.qty}, ${it.fromName} -> ${it.toName}" } +
            listOf("", "Сдал: ______________      Принял: ______________"))
    }
}
