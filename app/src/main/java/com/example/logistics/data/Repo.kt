package com.example.logistics.data

import androidx.room.withTransaction
import com.example.logistics.domain.LoadRules

/** Бизнес-операции. Возвращают null при успехе или текст ошибки для пользователя. */
class Repo(private val db: AppDatabase) {
    private val dao = db.dao()

    suspend fun createShipment(from: Long, to: Long, productId: Long, qty: Int): String? = db.withTransaction {
        val have = dao.stock(from, productId)?.qty ?: 0
        val free = have - dao.reserved(from, productId)
        when {
            from == to -> "Пункты отправления и назначения совпадают"
            qty <= 0 -> "Количество должно быть больше нуля"
            qty > free -> "Недостаточно товара: свободно $free шт."
            else -> { dao.addShipment(Shipment(fromPvzId = from, toPvzId = to, productId = productId, qty = qty)); null }
        }
    }

    suspend fun createTrip(courierId: Long, vehicleId: Long, shipmentIds: List<Long>): String? = db.withTransaction {
        val vehicle = dao.vehicle(vehicleId)
        val rows = dao.shipments().filter { it.id in shipmentIds && it.status == Status.NEW }
        val weight = LoadRules.totalKg(rows.map { it.qty to it.weightKg })
        val busy = dao.trips().any { Status.active(it.status) && (it.courierId == courierId || it.vehicleId == vehicleId) }
        when {
            vehicle == null -> "Автомобиль не найден"
            rows.isEmpty() -> "Не выбраны заявки"
            busy -> "Курьер или автомобиль уже в рейсе"
            !LoadRules.fits(weight, vehicle.maxLoadKg) -> "Перегруз: %.0f кг из %.0f кг".format(weight, vehicle.maxLoadKg)
            else -> {
                val tripId = dao.addTrip(Trip(courierId = courierId, vehicleId = vehicleId, status = Status.ASSIGNED, createdAt = System.currentTimeMillis()))
                rows.forEach { dao.updateShipment(dao.shipment(it.id)!!.copy(status = Status.ASSIGNED, tripId = tripId)) }
                null
            }
        }
    }

    /** Отмена новой заявки: резерв товара освобождается. */
    suspend fun cancelShipment(id: Long): String? = db.withTransaction {
        val s = dao.shipment(id)
        if (s == null || s.status != Status.NEW) "Отменить можно только новую заявку"
        else { dao.updateShipment(s.copy(status = Status.CANCELLED)); null }
    }

    /** Отмена рейса, пока товар не забран: заявки снова становятся новыми. */
    suspend fun cancelTrip(tripId: Long): String? = db.withTransaction {
        val trip = dao.trip(tripId)
        val rows = dao.tripShipments(tripId)
        if (trip == null || trip.status != Status.ASSIGNED || rows.any { it.status != Status.ASSIGNED }) "Товар уже в пути, рейс отменить нельзя"
        else {
            rows.forEach { dao.updateShipment(dao.shipment(it.id)!!.copy(status = Status.NEW, tripId = null)) }
            dao.updateTrip(trip.copy(status = Status.CANCELLED))
            null
        }
    }

    /** ASSIGNED -> PICKED (списание с ПВЗ-отправителя) -> DELIVERED (приход на ПВЗ-получатель). */
    suspend fun advance(shipmentId: Long): String? = db.withTransaction {
        val s = dao.shipment(shipmentId) ?: return@withTransaction "Заявка не найдена"
        when (s.status) {
            Status.ASSIGNED -> {
                val stock = dao.stock(s.fromPvzId, s.productId)
                if (stock == null || stock.qty < s.qty) return@withTransaction "На ПВЗ нет нужного количества"
                dao.saveStock(stock.copy(qty = stock.qty - s.qty))
                dao.updateShipment(s.copy(status = Status.PICKED))
            }
            Status.PICKED -> {
                val stock = dao.stock(s.toPvzId, s.productId) ?: Stock(s.toPvzId, s.productId, 0, 0)
                dao.saveStock(stock.copy(qty = stock.qty + s.qty))
                dao.updateShipment(s.copy(status = Status.DELIVERED))
            }
            else -> return@withTransaction "Действие недоступно"
        }
        val tripId = s.tripId
        if (tripId != null && dao.tripShipments(tripId).all { it.status == Status.DELIVERED }) {
            dao.trip(tripId)?.let { dao.updateTrip(it.copy(status = Status.DONE)) }
        }
        null
    }
}
