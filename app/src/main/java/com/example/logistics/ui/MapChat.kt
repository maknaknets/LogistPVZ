package com.example.logistics.ui

import android.Manifest
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.widget.ImageView
import android.widget.LinearLayout
import com.example.logistics.MainActivity
import com.example.logistics.Screen
import com.example.logistics.data.*
import kotlinx.coroutines.flow.collect
import com.example.logistics.domain.Point
import com.example.logistics.domain.chatKey
import com.example.logistics.net.Osrm
import com.example.logistics.net.syncChat
import kotlinx.coroutines.*
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private fun Point.geo() = GeoPoint(lat, lon)

/** Карта OpenStreetMap: все ПВЗ, моя позиция и (если передан) маршрут. */
fun MainActivity.mapScreen(route: List<Point> = emptyList()): Screen = Screen("Карта") { box ->
    val map = MapView(this@mapScreen)
    map.setTileSource(TileSourceFactory.MAPNIK)
    map.setMultiTouchControls(true)
    // чтобы прокрутка экрана не перехватывала перемещение карты
    map.setOnTouchListener { v, _ -> v.parent.requestDisallowInterceptTouchEvent(true); false }
    box.addView(map, LinearLayout.LayoutParams(-1, dp(420)))
    mapView = map
    map.onResume()
    box.label("© OpenStreetMap contributors", 11f)

    fun marker(p: Point, name: String) {
        map.overlays.add(Marker(map).apply {
            position = p.geo()
            title = name
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        })
        map.invalidate()
    }

    val points = dao.pvzList()
    points.forEach { marker(Point(it.lat, it.lon), "${it.name}, ${it.address}") }
    val center = route.firstOrNull() ?: points.firstOrNull()?.let { Point(it.lat, it.lon) } ?: Point(55.75, 37.62)
    map.controller.setZoom(11.0)
    map.controller.setCenter(center.geo())

    box.button("Где я") {
        myLocation { loc ->
            if (loc == null) toast("Позиция пока неизвестна, включите геолокацию")
            else {
                marker(Point(loc.latitude, loc.longitude), "Я здесь")
                map.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
            }
        }
    }

    if (route.size > 1) {
        val road = Osrm.route(route)
        val line = Polyline()
        line.setPoints((road?.first ?: route).map { it.geo() })
        map.overlays.add(line)
        map.invalidate()
        if (road == null) box.label("Нет сети: маршрут показан прямыми линиями")
        else {
            var step = 0
            box.button("Следующий манёвр (голосом)") {
                if (road.second.isNotEmpty()) { speak(road.second[step % road.second.size]); step++ }
            }
            box.header("Повороты")
            road.second.forEach { box.label(it, 13f) }
        }
    }
}

fun MainActivity.chatListScreen(): Screen = Screen("Чаты") { box ->
    val me = user ?: return@Screen
    // курьеры и сотрудники ПВЗ общаются друг с другом и с диспетчером
    dao.users().filter { it.id != me.id && (Role.manages(me.role) || it.role != me.role) }.forEach { other ->
        box.card(other.name, roleName(other.role)) { open(chatScreen(other)) }
    }
}

private var recorder: MediaRecorder? = null

private fun MainActivity.chatScreen(other: User): Screen = Screen("Чат: ${other.name}") { box ->
    val me = user ?: return@Screen
    val key = chatKey(me.login, other.login)
    val status = box.label(if (prefs.chatServer.isBlank()) "Локальный чат (сервер не задан)" else "Подключение к серверу…", 12f)
    val list = LinearLayout(this@chatScreen).apply { orientation = LinearLayout.VERTICAL }
    box.add(list)
    val field = box.input(Field("Сообщение"))

    fun send(text: String, photo: String? = null, audio: String? = null) {
        act {
            dao.addMessage(Message(uid = UUID.randomUUID().toString(), chat = key, sender = me.login, text = text,
                photoPath = photo, audioPath = audio, time = System.currentTimeMillis()))
            if (prefs.chatServer.isNotBlank()) syncChat(prefs.chatServer, key, dao)
            null
        }
    }

    box.button("Отправить") {
        val text = field.text.toString().trim()
        if (text.isNotEmpty()) send(text)
    }
    box.button("📷 Фото") { takePhoto { send("Фото", photo = it) } }
    var file: File? = null
    lateinit var mic: android.widget.Button
    mic = box.button("🎤 Записать голосовое") {
        withPermission(Manifest.permission.RECORD_AUDIO) {
            val active = recorder
            if (active == null) {
                val target = File(filesDir, "voice_${System.currentTimeMillis()}.m4a")
                runCatching {
                    @Suppress("DEPRECATION")
                    val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this@chatScreen) else MediaRecorder()
                    r.setAudioSource(MediaRecorder.AudioSource.MIC)
                    r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    r.setOutputFile(target.absolutePath)
                    r.prepare()
                    r.start()
                    recorder = r
                    file = target
                    mic.text = "⏹ Остановить и отправить"
                }.onFailure { toast("Не удалось начать запись") }
            } else {
                recorder = null
                val ok = runCatching { active.stop() }.isSuccess
                active.release()
                val done = file
                if (ok && done != null) send("Голосовое сообщение", audio = done.absolutePath)
            }
        }
    }

    if (prefs.chatServer.isNotBlank()) launch {
        while (isActive) {
            val ok = syncChat(prefs.chatServer, key, dao)
            status.text = if (ok) "Сервер подключён" else "Нет связи с сервером, сообщения в очереди"
            delay(3000)
        }
    }

    try {
        val time = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
        dao.messages(key).collect { messages ->
            list.removeAllViews()
            messages.takeLast(50).forEach { m ->
                val who = if (m.sender == me.login) "Вы" else other.name
                val card = list.card("$who • ${time.format(Date(m.time))}", m.text,
                    m.audioPath?.let { path -> { play(path) } })
                m.photoPath?.let { path ->
                    card.add(ImageView(this@chatScreen).apply { adjustViewBounds = true; maxHeight = dp(200); setImageBitmap(BitmapFactory.decodeFile(path)) })
                }
                if (m.audioPath != null) card.label("▶ нажмите, чтобы прослушать", 12f)
            }
        }
    } finally {
        recorder?.release()
        recorder = null
    }
}

private fun MainActivity.play(path: String) {
    runCatching {
        MediaPlayer().apply {
            setDataSource(path)
            setOnCompletionListener { it.release() }
            prepare()
            start()
        }
    }.onFailure { toast("Не удалось воспроизвести") }
}
