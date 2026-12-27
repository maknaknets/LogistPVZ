package com.example.logistics.ui

import com.example.logistics.MainActivity
import com.example.logistics.Screen
import com.example.logistics.data.*
import com.example.logistics.domain.Passwords

fun MainActivity.loginScreen() = Screen("ЛогистПВЗ: вход") { box ->
    val login = box.input(Field("Логин"))
    val pass = box.input(Field("Пароль", secret = true))
    box.button("Войти") {
        act {
            val u = dao.userByLogin(login.text.toString().trim())
            if (u == null || !Passwords.check(pass.text.toString(), u.passwordHash)) "Неверный логин или пароль"
            else { signIn(u); null }
        }
    }
    box.button("Регистрация") { open(registerScreen()) }
    box.label("Демо-аккаунты (пароль 1234): manager, dispatcher, courier, anna, pvz", 13f)
}

private suspend fun MainActivity.signIn(u: User) {
    user = u
    prefs = prefs.copy(login = u.login)
    settings.save(prefs)
    reset(homeScreen())
}

private fun MainActivity.registerScreen() = Screen("Регистрация") { box ->
    val login = box.input(Field("Логин (от 3 символов)"))
    val pass = box.input(Field("Пароль (от 4 символов)", secret = true))
    val name = box.input(Field("Имя и фамилия"))
    fun create(role: String, pvzId: Long?) = act {
        val l = login.text.toString().trim()
        val p = pass.text.toString()
        val n = name.text.toString().trim()
        when {
            l.length < 3 || p.length < 4 || n.isBlank() -> "Заполните все поля"
            dao.userByLogin(l) != null -> "Такой логин уже занят"
            else -> {
                val courierId = if (role == Role.COURIER) dao.saveCourier(Courier(name = n, phone = "", license = "")) else null
                val u = User(login = l, passwordHash = Passwords.hash(p), role = role, name = n, courierId = courierId, pvzId = pvzId)
                signIn(u.copy(id = dao.addUser(u)))
                null
            }
        }
    }
    box.button("Я курьер") { create(Role.COURIER, null) }
    val points = dao.pvzList()
    box.button("Я сотрудник ПВЗ") { choose("Ваш ПВЗ", points, { it.name }) { create(Role.STAFF, it.id) } }
}

/** Дашборд: показатели и меню, состав зависит от роли. */
fun MainActivity.homeScreen(): Screen = Screen("Главная") { box ->
    val u = user ?: return@Screen
    box.label("${u.name} • ${roleName(u.role)}")
    val trips = dao.trips().filter { u.role != Role.COURIER || it.courierId == u.courierId }
    val ships = dao.shipments()
    val low = dao.lowStock().filter { u.role != Role.STAFF || it.pvzId == u.pvzId }
    box.card("Сводка", "Активные рейсы: ${trips.count { Status.active(it.status) }}\n" +
        "Новые заявки: ${ships.count { it.status == Status.NEW }}\n" +
        "Доставлено заявок: ${ships.count { it.status == Status.DELIVERED }}\n" +
        "Позиций ниже минимума: ${low.size}")
    if (u.role != Role.COURIER && low.isNotEmpty()) {
        box.card("⚠ Заканчивается товар", low.take(5).joinToString("\n") { "${it.pvzName}: ${it.name} — ${it.qty} шт. (мин. ${it.minQty})" })
    }
    box.button("Рейсы") { open(tripsScreen()) }
    if (u.role != Role.COURIER) box.button("Заявки на перемещение") { open(shipmentsScreen()) }
    if (u.role == Role.STAFF) box.button("Мой ПВЗ: остатки") { u.pvzId?.let { open(pvzScreen(it)) } }
    else box.button("Пункты выдачи") { open(pvzListScreen()) }
    if (Role.manages(u.role)) {
        box.button("Курьеры") { open(couriersScreen()) }
        box.button("Автомобили") { open(vehiclesScreen()) }
    }
    box.button("Карта") { open(mapScreen()) }
    box.button("Чаты") { open(chatListScreen()) }
    box.button("Настройки") { open(settingsScreen()) }
}

fun roleName(role: String) = when (role) {
    Role.MANAGER -> "менеджер"
    Role.DISPATCHER -> "диспетчер"
    Role.COURIER -> "курьер"
    else -> "сотрудник ПВЗ"
}

fun statusName(status: String) = when (status) {
    Status.NEW -> "новая"
    Status.ASSIGNED -> "назначена"
    Status.PICKED -> "в пути"
    Status.DELIVERED -> "доставлена"
    Status.DONE -> "завершён"
    Status.CANCELLED -> "отменено"
    else -> status
}
