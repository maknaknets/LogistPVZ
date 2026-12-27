package com.example.logistics

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.example.logistics.data.*
import com.example.logistics.sys.StockWorker
import com.example.logistics.sys.writeWaybill
import com.example.logistics.ui.*
import kotlinx.coroutines.*
import org.osmdroid.config.Configuration
import org.osmdroid.views.MapView
import java.io.File
import java.util.Locale

class Screen(val title: String, val render: suspend CoroutineScope.(LinearLayout) -> Unit)

/** Единственная Activity: хранит стек экранов и системные функции (разрешения, камера, файлы, голос). */
class MainActivity : AppCompatActivity() {
    val dao by lazy { AppDatabase.get(this).dao() }
    val repo by lazy { Repo(AppDatabase.get(this)) }
    val settings by lazy { Settings(applicationContext) }
    var prefs = Prefs()
    var user: User? = null
    var mapView: MapView? = null
    private val stack = ArrayList<Screen>()
    private var screenJob: Job? = null
    private var tts: TextToSpeech? = null

    private var onPermission: (() -> Unit)? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) onPermission?.invoke() else toast("Без разрешения функция недоступна")
    }
    private var onPhoto: ((String) -> Unit)? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp: Bitmap? ->
        if (bmp != null) {
            val file = File(filesDir, "photo_${System.currentTimeMillis()}.jpg")
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            onPhoto?.invoke(file.absolutePath)
        }
    }
    private var pdfLines: List<String> = emptyList()
    private val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        if (uri != null) runCatching { contentResolver.openOutputStream(uri)!!.use { writeWaybill(it, pdfLines) } }
            .onSuccess { toast("PDF сохранён") }.onFailure { toast("Ошибка сохранения PDF") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = "LogistPVZ/1.0 (student project; abbasovdzamil@gmail.com)"
        lifecycleScope.launch {
            prefs = settings.read()
            applyTheme(prefs.theme)
            AppDatabase.get(this@MainActivity).withTransaction { seed(dao) }
            user = dao.userByLogin(prefs.login)
            stack.clear()
            stack.add(if (user == null) loginScreen() else homeScreen())
            refresh()
            if (Build.VERSION.SDK_INT >= 33) withPermission(Manifest.permission.POST_NOTIFICATIONS) {}
            StockWorker.schedule(this@MainActivity)
        }
    }

    fun open(screen: Screen) { stack.add(screen); refresh() }
    fun reset(screen: Screen) { stack.clear(); stack.add(screen); refresh() }

    fun refresh() {
        val screen = stack.lastOrNull() ?: return
        screenJob?.cancel()
        mapView?.onPause()
        mapView = null
        title = screen.title
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(24)) }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box, ViewGroup.LayoutParams(-1, -2)) })
        if (stack.size > 1) box.button("← Назад") { back() }
        box.add(TextView(this).apply { text = screen.title; textSize = 22f })
        screenJob = lifecycleScope.launch { screen.render(this, box) }
    }

    private fun back() { stack.removeAt(stack.lastIndex); refresh() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.size > 1) back() else { @Suppress("DEPRECATION") super.onBackPressed() }
    }

    /** Выполнить операцию с БД, показать ошибку или обновить экран. */
    fun act(block: suspend () -> String?) {
        lifecycleScope.launch {
            val error = runCatching { block() }.getOrElse { "Ошибка: ${it.message}" }
            if (error != null) toast(error) else refresh()
        }
    }

    fun applyTheme(theme: Int) = AppCompatDelegate.setDefaultNightMode(
        when (theme) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    )

    fun withPermission(name: String, action: () -> Unit) {
        if (checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) action()
        else { onPermission = action; permission.launch(name) }
    }

    fun takePhoto(done: (String) -> Unit) = withPermission(Manifest.permission.CAMERA) {
        onPhoto = done
        runCatching { camera.launch(null) }.onFailure { toast("Камера недоступна") }
    }

    fun exportPdf(name: String, lines: List<String>) { pdfLines = lines; savePdf.launch(name) }

    fun myLocation(done: (Location?) -> Unit) = withPermission(Manifest.permission.ACCESS_FINE_LOCATION) {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        val last = runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        }.getOrNull()
        done(last)
    }

    fun speak(text: String) {
        val engine = tts
        if (engine != null) { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "route"); return }
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ru")
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "route")
            }
        }
    }

    fun dial(phone: String) = runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }

    override fun onResume() { super.onResume(); mapView?.onResume() }
    override fun onPause() { mapView?.onPause(); super.onPause() }
    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
