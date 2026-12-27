package com.example.logistics.ui

import com.example.logistics.MainActivity
import com.example.logistics.Screen

fun MainActivity.settingsScreen(): Screen = Screen("Настройки") { box ->
    box.header("Оформление")
    listOf("Как в системе", "Светлая тема", "Тёмная тема").forEachIndexed { i, name ->
        box.button((if (prefs.theme == i) "✓ " else "") + name) {
            act { prefs = prefs.copy(theme = i); settings.save(prefs); applyTheme(i); null }
        }
    }
    box.header("Расчёт стоимости и пробки")
    box.label("Цена топлива, ₽/л")
    val fuel = box.input(Field("65", prefs.fuelPrice.toString(), number = true))
    box.label("Ставка водителя, ₽/час")
    val rate = box.input(Field("450", prefs.driverRate.toString(), number = true))
    box.label("Ключ TomTom Traffic (необязательно)")
    val key = box.input(Field("API key", prefs.tomtomKey, secret = true))
    box.label("Адрес сервера чата (необязательно)")
    val server = box.input(Field("http://192.168.0.10:8000", prefs.chatServer))
    box.button("Сохранить") {
        act {
            val f = fuel.text.toString().num()
            val r = rate.text.toString().num()
            if (f == null || r == null || f < 0 || r < 0) "Проверьте числа"
            else {
                prefs = prefs.copy(fuelPrice = f, driverRate = r, tomtomKey = key.text.toString().trim(), chatServer = server.text.toString().trim())
                settings.save(prefs)
                toast("Сохранено")
                null
            }
        }
    }
    box.button("Выйти из аккаунта") {
        act { user = null; prefs = prefs.copy(login = ""); settings.save(prefs); reset(loginScreen()); null }
    }
}
