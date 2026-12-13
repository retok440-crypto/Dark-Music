package com.darkmusic.downloader

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.*
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private lateinit var urlInput: EditText
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloadButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 42, 28, 24)
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        val title = TextView(this).apply {
            text = "DARK MUSIC"
            textSize = 28f
            setTextColor(Color.rgb(183, 255, 60))
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "DESCARGADOR MP3"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        urlInput = EditText(this).apply {
            hint = "Pega el enlace del video"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
            setPadding(16, 14, 16, 14)
            setBackgroundColor(Color.rgb(28, 32, 40))
        }
        downloadButton = Button(this).apply {
            text = "DESCARGAR MP3"
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.rgb(183, 255, 60))
            isAllCaps = false
            setOnClickListener { startDownload() }
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        status = TextView(this).apply {
            text = "Pega un enlace para comenzar."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(title, LinearLayout.LayoutParams(-1, 58))
        root.addView(subtitle, LinearLayout.LayoutParams(-1, 32))
        root.addView(Space(this), LinearLayout.LayoutParams(1, 28))
        root.addView(urlInput, LinearLayout.LayoutParams(-1, 58))
        root.addView(Space(this), LinearLayout.LayoutParams(1, 18))
        root.addView(downloadButton, LinearLayout.LayoutParams(-1, 54))
        root.addView(Space(this), LinearLayout.LayoutParams(1, 22))
        root.addView(progress, LinearLayout.LayoutParams(-1, 8))
        root.addView(Space(this), LinearLayout.LayoutParams(1, 16))
        root.addView(status, LinearLayout.LayoutParams(-1, 70))
        setContentView(root)
    }

    private fun startDownload() {
        val url = urlInput.text.toString().trim()
        if (url.isEmpty()) {
            status.text = "Pega primero un enlace."
            return
        }
        downloadButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        status.text = "Descargando audio y carátula..."
        Thread {
            try {
                val outDir = File(getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "DARK MUSIC")
                if (!outDir.exists() && !outDir.mkdirs()) error("No se pudo crear la carpeta de salida.")
                val result = Python.getInstance().getModule("downloader")
                    .callAttr("download_audio", url, outDir.absolutePath).toString()
                val data = JSONObject(result)
                val audio = data.getString("audio")
                val thumb = data.optString("thumbnail", "")
                val titleText = data.optString("title", "Audio")
                val safeName = titleText.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(70).ifEmpty { "Audio" }
                val output = File(cacheDir, "$safeName-${System.currentTimeMillis()}.mp3")
                val command = buildString {
                    append("-y -i ").append(quote(audio))
                    if (thumb.isNotBlank() && File(thumb).exists()) {
                        append(" -i ").append(quote(thumb))
                        append(" -map 0:a:0 -map 1:v:0 -c:v mjpeg -disposition:v:0 attached_pic")
                    } else {
                        append(" -map 0:a:0")
                    }
                    append(" -c:a libmp3lame -b:a 192k -id3v2_version 3")
                    append(" -metadata title=").append(quote(titleText))
                    append(" -metadata artist=").append(quote(data.optString("artist", "")))
                    append(" ").append(quote(output.absolutePath))
                }
                runOnUiThread { status.text = "Convirtiendo a MP3 e incrustando carátula..." }
                val latch = CountDownLatch(1)
                var success = false
                FFmpegKit.executeAsync(command) { session ->
                    success = ReturnCode.isSuccess(session.returnCode)
                    latch.countDown()
                }
                if (!latch.await(15, TimeUnit.MINUTES) || !success || !output.exists() || output.length() == 0L) {
                    throw RuntimeException("No se pudo convertir el audio a MP3.")
                }
                publishToMusicFolder(output, "$safeName.mp3")
                output.delete()
                runOnUiThread {
                    progress.isIndeterminate = false
                    progress.progress = 100
                    status.text = "¡MP3 guardado! Música/DARK MUSIC/$safeName.mp3"
                    downloadButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Error: " + (e.message ?: "No se pudo completar la descarga.")
                    downloadButton.isEnabled = true
                    progress.visibility = View.GONE
                }
            }
        }.start()
    }


    private fun publishToMusicFolder(source: File, displayName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/DARK MUSIC")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Android no permitió crear el MP3 en Música/DARK MUSIC.")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: error("No se pudo escribir el archivo MP3.")
                val ready = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(uri, ready, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val folder = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "DARK MUSIC"
            )
            if (!folder.exists() && !folder.mkdirs()) error("No se pudo crear Música/DARK MUSIC.")
            source.copyTo(File(folder, displayName), overwrite = true)
        }
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
