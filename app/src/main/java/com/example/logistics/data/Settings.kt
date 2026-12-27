package com.example.logistics.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.store by preferencesDataStore(name = "settings")

data class Prefs(
    val login: String = "", val theme: Int = 0, val fuelPrice: Double = 65.0, val driverRate: Double = 450.0,
    val tomtomKey: String = "", val chatServer: String = ""
)

class Settings(private val context: Context) {
    private val login = stringPreferencesKey("login")
    private val theme = intPreferencesKey("theme")
    private val fuel = doublePreferencesKey("fuel_price")
    private val rate = doublePreferencesKey("driver_rate")
    private val tomtom = stringPreferencesKey("tomtom_key")
    private val server = stringPreferencesKey("chat_server")

    suspend fun read(): Prefs {
        val p = context.store.data.first()
        val d = Prefs()
        return Prefs(p[login] ?: d.login, p[theme] ?: d.theme, p[fuel] ?: d.fuelPrice, p[rate] ?: d.driverRate,
            p[tomtom] ?: d.tomtomKey, p[server] ?: d.chatServer)
    }

    suspend fun save(value: Prefs) {
        context.store.edit { p ->
            p[login] = value.login; p[theme] = value.theme; p[fuel] = value.fuelPrice; p[rate] = value.driverRate
            p[tomtom] = value.tomtomKey; p[server] = value.chatServer
        }
    }
}
