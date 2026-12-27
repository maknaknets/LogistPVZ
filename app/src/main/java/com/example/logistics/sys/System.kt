package com.example.logistics.sys

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.app.Notification
import androidx.work.*
import com.example.logistics.data.AppDatabase
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** Путевой лист в PDF (формат A4, 595x842 пт). */
fun writeWaybill(out: OutputStream, lines: List<String>) {
    val doc = PdfDocument()
    val paint = Paint().apply { textSize = 12f; isAntiAlias = true }
    var number = 1
    lines.flatMap { it.chunked(80).ifEmpty { listOf("") } }.chunked(44).forEach { part ->
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, number++).create())
        part.forEachIndexed { i, line -> page.canvas.drawText(line, 40f, 50f + i * 17f, paint) }
        doc.finishPage(page)
    }
    doc.writeTo(out)
    doc.close()
}

/** Раз в 6 часов проверяет остатки и показывает уведомление о нехватке товара. */
class StockWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val low = AppDatabase.get(applicationContext).dao().lowStock()
        if (low.isNotEmpty()) notify(applicationContext, "Мало товара: ${low.size} поз.",
            low.take(3).joinToString("; ") { "${it.pvzName}: ${it.name} ${it.qty} шт." })
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<StockWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("stock", ExistingPeriodicWorkPolicy.KEEP, work)
        }

        private fun notify(context: Context, title: String, text: String) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(NotificationChannel("stock", "Остатки", NotificationManager.IMPORTANCE_DEFAULT))
                Notification.Builder(context, "stock")
            } else {
                @Suppress("DEPRECATION") Notification.Builder(context)
            }
            // на Android 13+ без разрешения уведомление просто не покажется
            runCatching {
                manager.notify(1, builder.setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle(title).setContentText(text).build())
            }
        }
    }
}
