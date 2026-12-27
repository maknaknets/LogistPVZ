package com.example.logistics.ui

import android.graphics.BitmapFactory
import android.widget.ImageView
import com.example.logistics.MainActivity
import com.example.logistics.Screen
import com.example.logistics.data.*
import kotlinx.coroutines.flow.collect

fun MainActivity.pvzListScreen(): Screen = Screen("Пункты выдачи") { box ->
    val boss = Role.manages(user?.role)
    val query = box.input(Field("Поиск по названию или адресу"))
    val points = dao.pvzList()
    val list = android.widget.LinearLayout(this@pvzListScreen).apply { orientation = android.widget.LinearLayout.VERTICAL }
    fun show() {
        list.removeAllViews()
        val q = query.text.toString().trim()
        points.filter { it.name.contains(q, true) || it.address.contains(q, true) }
            .forEach { p -> list.card(p.name, p.address) { open(pvzScreen(p.id)) } }
    }
    box.button("Найти") { show() }
    if (boss) box.button("+ Добавить ПВЗ") {
        form("Новый ПВЗ", Field("Название"), Field("Адрес"), Field("Широта", number = true), Field("Долгота", number = true)) { v ->
            act {
                val lat = v[2].num()
                val lon = v[3].num()
                if (v[0].isBlank() || lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) "Проверьте название и координаты"
                else { dao.savePvz(Pvz(name = v[0], address = v[1], lat = lat, lon = lon)); null }
            }
        }
    }
    box.add(list)
    show()
}

fun MainActivity.pvzScreen(id: Long): Screen = Screen("Остатки ПВЗ") { box ->
    val p = dao.pvz(id) ?: return@Screen
    box.header(p.name)
    box.label(p.address)
    val canEdit = Role.manages(user?.role) || user?.pvzId == id
    if (canEdit) box.button("+ Принять товар") {
        act {
            val products = dao.products()
            choose("Товар", products + Product(id = -1, name = "Новый товар…", weightKg = 0.0), { it.name }) { product ->
                if (product.id == -1L) form("Новый товар", Field("Название"), Field("Вес 1 шт., кг", number = true)) { v ->
                    act {
                        val w = v[1].num()
                        if (v[0].isBlank() || w == null || w <= 0) "Проверьте название и вес"
                        else { dao.saveStock(Stock(id, dao.addProduct(Product(name = v[0], weightKg = w)), 0, 0)); null }
                    }
                } else editStock(id, product.id, product.name)
            }
            null
        }
    }
    val list = android.widget.LinearLayout(this@pvzScreen).apply { orientation = android.widget.LinearLayout.VERTICAL }
    box.add(list)
    dao.stockAt(id).collect { rows ->
        list.removeAllViews()
        list.label("Всего: ${rows.sumOf { it.qty }} шт., ${"%.0f".format(rows.sumOf { it.qty * it.weightKg })} кг", bold = true)
        rows.forEach { r ->
            val warn = if (r.qty < r.minQty) "  ⚠ мало" else ""
            list.card(r.name + warn, "${r.qty} шт. • мин. ${r.minQty} • ${r.weightKg} кг/шт.",
                if (canEdit) ({ editStock(id, r.productId, r.name) }) else null)
        }
    }
}

private fun MainActivity.editStock(pvzId: Long, productId: Long, name: String) {
    act {
        val s = dao.stock(pvzId, productId) ?: Stock(pvzId, productId, 0, 0)
        form(name, Field("Количество, шт.", s.qty.toString(), number = true), Field("Минимум, шт.", s.minQty.toString(), number = true)) { v ->
            act {
                val qty = v[0].toIntOrNull()
                val min = v[1].toIntOrNull()
                if (qty == null || min == null || qty < 0 || min < 0) "Нужны целые числа от 0"
                else { dao.saveStock(s.copy(qty = qty, minQty = min)); null }
            }
        }
        null
    }
}

fun MainActivity.couriersScreen(): Screen = Screen("Курьеры") { box ->
    fun edit(c: Courier) = form("Данные курьера", Field("ФИО", c.name), Field("Телефон", c.phone), Field("Водительское удостоверение", c.license)) { v ->
        act { if (v[0].isBlank()) "Укажите ФИО" else { dao.saveCourier(c.copy(name = v[0], phone = v[1], license = v[2])); null } }
    }
    box.button("+ Добавить курьера") { edit(Courier(name = "", phone = "", license = "")) }
    val vehicles = dao.vehicles()
    val busy = dao.trips().filter { Status.active(it.status) }.map { it.courierId }.toSet()
    dao.couriers().forEach { c ->
        val car = vehicles.firstOrNull { it.courierId == c.id }
        val card = box.card(c.name, "Тел.: ${c.phone}\nВУ: ${c.license}\nАвто: ${car?.plate ?: "не назначено"}\n" +
            if (c.id in busy) "Сейчас в рейсе" else "Свободен")
        c.photoPath?.let { path ->
            card.add(ImageView(this@couriersScreen).apply { adjustViewBounds = true; maxHeight = dp(120); setImageBitmap(BitmapFactory.decodeFile(path)) })
        }
        card.button("Изменить") { edit(c) }
        card.button("Фото") { takePhoto { path -> act { dao.saveCourier(c.copy(photoPath = path)); null } } }
        if (c.phone.isNotBlank()) card.button("Позвонить") { dial(c.phone) }
    }
}

fun MainActivity.vehiclesScreen(): Screen = Screen("Автомобили") { box ->
    val couriers = dao.couriers()
    fun edit(car: Vehicle) = form("Автомобиль", Field("Госномер", car.plate), Field("Модель", car.model),
        Field("Макс. загрузка, кг", if (car.maxLoadKg > 0) car.maxLoadKg.toString() else "", number = true),
        Field("Расход, л/100 км", if (car.fuelPer100 > 0) car.fuelPer100.toString() else "", number = true)) { v ->
        act {
            val load = v[2].num()
            val fuel = v[3].num()
            if (v[0].isBlank() || load == null || load <= 0 || fuel == null || fuel <= 0) "Проверьте номер, загрузку и расход"
            else { dao.saveVehicle(car.copy(plate = v[0], model = v[1], maxLoadKg = load, fuelPer100 = fuel)); null }
        }
    }
    box.button("+ Добавить автомобиль") { edit(Vehicle(plate = "", model = "", maxLoadKg = 0.0, fuelPer100 = 0.0)) }
    dao.vehicles().forEach { car ->
        val driver = couriers.firstOrNull { it.id == car.courierId }?.name ?: "не назначен"
        val card = box.card("${car.plate} • ${car.model}", "Макс. загрузка: ${car.maxLoadKg} кг\nРасход: ${car.fuelPer100} л/100 км\nВодитель: $driver")
        card.button("Изменить") { edit(car) }
        card.button("Назначить водителя") {
            choose("Курьер", couriers, { it.name }) { c ->
                act {
                    dao.vehicles().filter { it.courierId == c.id }.forEach { dao.saveVehicle(it.copy(courierId = null)) }
                    dao.saveVehicle(car.copy(courierId = c.id)); null
                }
            }
        }
    }
}
