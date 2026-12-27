package com.example.logistics.net

import com.example.logistics.data.AppDao
import com.example.logistics.data.Message
import com.example.logistics.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private fun request(url: String, body: String? = null): String {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 6000
    c.readTimeout = 8000
    c.setRequestProperty("User-Agent", "LogistPVZ/1.0")
    try {
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        check(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally {
        c.disconnect()
    }
}

/** Маршруты OSRM (открытый демо-сервер, только для учебных целей). */
object Osrm {
    private const val BASE = "https://router.project-osrm.org"
    private fun coords(p: List<Point>) = p.joinToString(";") { "${it.lon},${it.lat}" }

    /** Матрица расстояний и времени; null, если сети нет. */
    suspend fun table(points: List<Point>): Matrix? = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject(request("$BASE/table/v1/driving/${coords(points)}?annotations=duration,distance"))
            fun read(name: String, div: Double): Array<DoubleArray> {
                val a = json.getJSONArray(name)
                return Array(points.size) { i -> DoubleArray(points.size) { j -> a.getJSONArray(i).getDouble(j) / div } }
            }
            Matrix(read("distances", 1000.0), read("durations", 60.0))
        }.getOrNull()
    }

    /** Геометрия маршрута по дорогам и список манёвров для голосового помощника. */
    suspend fun route(points: List<Point>): Pair<List<Point>, List<String>>? = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject(request("$BASE/route/v1/driving/${coords(points)}?overview=full&geometries=geojson&steps=true"))
            val route = json.getJSONArray("routes").getJSONObject(0)
            val line = route.getJSONObject("geometry").getJSONArray("coordinates")
            val path = (0 until line.length()).map { Point(line.getJSONArray(it).getDouble(1), line.getJSONArray(it).getDouble(0)) }
            val steps = ArrayList<String>()
            val legs = route.getJSONArray("legs")
            for (i in 0 until legs.length()) {
                val s = legs.getJSONObject(i).getJSONArray("steps")
                for (k in 0 until s.length()) steps.add(describe(s.getJSONObject(k)))
            }
            path to steps
        }.getOrNull()
    }

    private fun describe(step: JSONObject): String {
        val man = step.getJSONObject("maneuver")
        val street = step.optString("name")
        val action = when {
            man.getString("type") == "arrive" -> "Вы прибыли в пункт"
            man.getString("type") == "depart" -> "Начните движение"
            man.optString("modifier").contains("left") -> "Поверните налево"
            man.optString("modifier").contains("right") -> "Поверните направо"
            man.optString("modifier") == "uturn" -> "Развернитесь"
            else -> "Продолжайте прямо"
        }
        return "$action ${if (street.isBlank()) "" else "($street)"}, ${step.getDouble("distance").toInt()} м"
    }
}

/** Реальные пробки TomTom (нужен бесплатный ключ). Возвращает коэффициент замедления или null. */
suspend fun tomtomFactor(p: Point, key: String): Double? = withContext(Dispatchers.IO) {
    if (key.isBlank()) null else runCatching {
        val url = "https://api.tomtom.com/traffic/services/4/flowSegmentData/absolute/10/json?point=${p.lat},${p.lon}&key=${URLEncoder.encode(key, "UTF-8")}"
        val d = JSONObject(request(url)).getJSONObject("flowSegmentData")
        (d.getDouble("freeFlowSpeed") / d.getDouble("currentSpeed").coerceAtLeast(1.0)).coerceIn(1.0, 4.0)
    }.getOrNull()
}

/** Обмен текстовыми сообщениями через server/chat_server.py. */
suspend fun syncChat(server: String, chat: String, dao: AppDao): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val base = server.trimEnd('/')
        for (m in dao.unsent(chat)) {
            val body = JSONObject().put("uid", m.uid).put("chat", m.chat).put("sender", m.sender).put("text", m.text).put("time", m.time)
            request("$base/messages", body.toString())
            dao.markSent(m.uid)
        }
        val list = JSONArray(request("$base/messages?chat=${URLEncoder.encode(chat, "UTF-8")}"))
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            dao.addMessage(Message(uid = o.getString("uid"), chat = o.getString("chat"), sender = o.getString("sender"),
                text = o.getString("text"), time = o.getLong("time"), sent = true))
        }
    }.isSuccess
}
