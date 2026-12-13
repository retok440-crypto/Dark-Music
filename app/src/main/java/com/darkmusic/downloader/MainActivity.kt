package com.darkmusic.downloader

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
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
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private lateinit var urlInput: EditText
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloadButton: Button
    private lateinit var previewImage: ImageView
    private lateinit var previewTitle: TextView
    private lateinit var rootContainer: LinearLayout
    private val previewHandler = Handler(Looper.getMainLooper())
    @Volatile private var previewRequest = 0
    private var previewTask: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        buildUi()
    }

    private fun buildUi() {
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 22, 22, 22)
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        val title = TextView(this).apply {
            text = "DARK MUSIC"
            textSize = 30f
            setTextColor(Color.rgb(183, 255, 60))
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "DESCARGADOR MP3"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        previewImage = ImageView(this).apply {
            setBackgroundColor(Color.rgb(28, 32, 40))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(android.R.drawable.ic_media_play)
            contentDescription = "Carátula del vídeo"
        }
        val previewFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(3, 3, 3, 3)
            setBackgroundColor(Color.rgb(183, 255, 60))
            addView(previewImage, LinearLayout.LayoutParams(-1, dp(215)))
        }
        previewTitle = TextView(this).apply {
            text = "La carátula del vídeo aparecerá aquí al pegar el enlace."
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 10, 8, 10)
        }
        urlInput = EditText(this).apply {
            hint = "Pega aquí la URL del vídeo"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.rgb(28, 32, 40))
        }
        downloadButton = Button(this).apply {
            text = "DESCARGAR MP3"
            textSize = 16f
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
            text = "Pega un enlace para ver la carátula."
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(4, 8, 4, 8)
        }

        rootContainer.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        rootContainer.addView(subtitle, LinearLayout.LayoutParams(-1, dp(25)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(12)))
        rootContainer.addView(previewFrame, LinearLayout.LayoutParams(-1, dp(221)))
        rootContainer.addView(previewTitle, LinearLayout.LayoutParams(-1, dp(58)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(8)))
        rootContainer.addView(urlInput, LinearLayout.LayoutParams(-1, dp(54)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(12)))
        rootContainer.addView(downloadButton, LinearLayout.LayoutParams(-1, dp(54)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(12)))
        rootContainer.addView(progress, LinearLayout.LayoutParams(-1, dp(8)))
        rootContainer.addView(status, LinearLayout.LayoutParams(-1, dp(52)))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(rootContainer)
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        setContentView(scroll)

        urlInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                schedulePreview(s?.toString()?.trim().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }


    // Extrae el tono dominante de la carátula y crea un fondo oscuro degradado.
    private fun applyCoverColors(bitmap: Bitmap) {
        val sample = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0L
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val pixel = sample.getPixel(x, y)
                red += Color.red(pixel)
                green += Color.green(pixel)
                blue += Color.blue(pixel)
                count++
            }
        }
        if (count == 0L) return
        val r = (red / count).toInt()
        val g = (green / count).toInt()
        val b = (blue / count).toInt()
        sample.recycle()

        // Mantiene el color reconocible, pero lo oscurece para que el texto sea legible.
        val top = Color.rgb((r * 0.42f).toInt(), (g * 0.42f).toInt(), (b * 0.42f).toInt())
        val bottom = Color.rgb((r * 0.12f).toInt(), (g * 0.12f).toInt(), (b * 0.12f).toInt())
        rootContainer.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(top, bottom, Color.rgb(9, 11, 15))
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun schedulePreview(url: String) {
        previewTask?.let { previewHandler.removeCallbacks(it) }
        val request = ++previewRequest
        if (url.isBlank()) {
            previewImage.setImageResource(android.R.drawable.ic_media_play)
            rootContainer.setBackgroundColor(Color.rgb(9, 11, 15))
            previewTitle.text = "La carátula del vídeo aparecerá aquí al pegar el enlace."
            status.text = "Pega un enlace para ver la carátula."
            return
        }
        previewTitle.text = "Buscando carátula del vídeo..."
        status.text = "Preparando vista previa..."
        val task = Runnable {
            Thread {
                try {
                    val data = JSONObject(
                        Python.getInstance().getModule("downloader")
                            .callAttr("preview_video", url).toString()
                    )
                    val imageUrl = data.optString("thumbnail", "")
                    val videoTitle = data.optString("title", "Vídeo")
                    if (imageUrl.isBlank()) throw RuntimeException("Este enlace no tiene miniatura disponible.")
                    val connection = URL(imageUrl).openConnection() as HttpURLConnection
                    connection.connectTimeout = 15000
                    connection.readTimeout = 15000
                    connection.instanceFollowRedirects = true
                    val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                    connection.disconnect()
                    runOnUiThread {
                        if (request == previewRequest && bitmap != null) {
                            previewImage.setImageBitmap(bitmap)
                            applyCoverColors(bitmap)
                            previewTitle.text = videoTitle
                            status.text = "Vídeo listo para descargar."
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (request == previewRequest) {
                            previewImage.setImageResource(android.R.drawable.ic_media_play)
                            previewTitle.text = "No se pudo cargar la carátula."
                            status.text = "Revisa el enlace e inténtalo de nuevo."
                        }
                    }
                }
            }.start()
        }
        previewTask = task
        previewHandler.postDelayed(task, 850)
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
