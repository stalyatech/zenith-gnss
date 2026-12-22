package io.zenithgnss.io

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Writes raw bytes from the receiver to a .ubx file (opens in u-center and RTKLIB). */
class Recorder(private val context: Context) {
    private var out: OutputStream? = null
    var path: String? = null; private set
    @Volatile var bytes = 0L; private set
    val active get() = out != null

    @Synchronized
    fun start(): String {
        stop()
        val name = io.zenithgnss.Brand.NAME.lowercase() + "_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".ubx"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + io.zenithgnss.Brand.NAME)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create file")
            out = BufferedOutputStream(context.contentResolver.openOutputStream(uri)!!, 65536)
            path = "Downloads/${io.zenithgnss.Brand.NAME}/$name"
        } else {
            val dir = File(context.getExternalFilesDir(null), "logs").apply { mkdirs() }
            val f = File(dir, name)
            out = BufferedOutputStream(f.outputStream(), 65536)
            path = f.absolutePath
        }
        bytes = 0
        return path!!
    }

    @Synchronized
    fun write(b: ByteArray, n: Int) {
        val o = out ?: return
        runCatching { o.write(b, 0, n); bytes += n }
    }

    @Synchronized
    fun stop() {
        runCatching { out?.flush(); out?.close() }
        out = null
    }
}
