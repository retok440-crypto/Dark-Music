package com.darkmusic.downloader

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.animation.ValueAnimator
import android.content.ContentValues
import android.content.ContentUris
import android.content.Intent
import android.provider.DocumentsContract
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.media.MediaPlayer
import android.view.TextureView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import android.content.pm.PackageManager
import android.media.audiofx.Equalizer
import android.media.audiofx.Visualizer
import android.media.session.MediaSession
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.media.MediaMetadataRetriever
import android.net.Uri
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
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        private const val ACTION_MEDIA_PLAY = "com.darkmusic.downloader.MEDIA_PLAY"
        private const val ACTION_MEDIA_PAUSE = "com.darkmusic.downloader.MEDIA_PAUSE"
        private const val ACTION_MEDIA_NEXT = "com.darkmusic.downloader.MEDIA_NEXT"
        private const val ACTION_MEDIA_PREVIOUS = "com.darkmusic.downloader.MEDIA_PREVIOUS"
        @Volatile var activeMediaSession: MediaSession? = null
            private set
    }
    private lateinit var urlInput: EditText
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloadButton: Button
    private lateinit var previewImage: ImageView
    private lateinit var previewTitle: TextView
    private lateinit var rootContainer: LinearLayout
    private lateinit var playerRoot: LinearLayout
    private lateinit var albumArt: ImageView
    private lateinit var artistLabel: TextView
    private lateinit var elapsedLabel: TextView
    private lateinit var durationLabel: TextView
    private lateinit var downloaderTab: ImageView
    private lateinit var playerTab: ImageView
    private lateinit var explorerTab: ImageView
    private lateinit var libraryTab: ImageView
    private lateinit var videosTab: ImageView
    private lateinit var videosPage: LinearLayout
    private var videoFolderOpen: String? = null
    private data class LocalVideo(val uri: Uri, val name: String, val folder: String, val durationMs: Long, val width: Int, val height: Int)
    private val localVideos = mutableListOf<LocalVideo>()
    private val videoMetaExecutor = Executors.newSingleThreadExecutor()
    private lateinit var libraryPage: LinearLayout
    private lateinit var libraryPageContent: LinearLayout
    private lateinit var explorerFolders: LinearLayout
    private lateinit var explorerStatus: TextView
    private val selectedFolderUris = mutableListOf<String>()
    private val libraryTracks = mutableListOf<Pair<Uri, String>>()
    private val folderPickerRequest = 4312
    private val downloadFolderPickerRequest = 4313
    private var pendingDownloadFormat = "mp3"
    private var pendingVideoQuality = "720p"
    private var playerReady = false
    private val previewHandler = Handler(Looper.getMainLooper())
    @Volatile private var previewRequest = 0
    private var previewTask: Runnable? = null
    private var mediaPlayer: MediaPlayer? = null
    private lateinit var libraryContainer: LinearLayout
    private lateinit var nowPlaying: TextView
    private lateinit var titleViewport: FrameLayout
    private var titleScrollAnimator: ValueAnimator? = null
    private lateinit var playPauseButton: ImageView
    private lateinit var seekBar: SeekBar
    private val playerHandler = Handler(Looper.getMainLooper())
    private var currentTrackName = ""
    private var currentTabIndex = 0
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var libraryCarouselView: HorizontalScrollView? = null
    private var swipeStartedInLibraryCarousel = false
    private var libraryCarouselSelectedValue = "darkmusic://favorites"
    private var currentTrackUri: Uri? = null
    private val playbackQueue = mutableListOf<Pair<Uri, String>>()
    private var folderPlaybackTracks: List<Pair<Uri, String>> = emptyList()
    private var folderPlaybackIndex = -1
    private var playbackGeneration = 0
    private var lastBackPressedAt = 0L
    private var shuffleEnabled = false
    private var repeatMode = 0 // 0 apagado, 1 lista, 2 canción
    private val favoriteUris = mutableSetOf<String>()
    private lateinit var favoriteButton: ImageView
    private lateinit var repeatButton: ImageView
    private lateinit var shuffleButton: ImageView
    private lateinit var libraryToggleButton: TextView
    private var libraryVisible = true
    private var equalizer: Equalizer? = null
    private var visualizer: Visualizer? = null
    private var waveBackground: WaveBackgroundDrawable? = null
    private var explorerPulseAnimator: ValueAnimator? = null
    private var explorerSpeedReset: Runnable? = null
    private var pendingVisualizerPermission = false
    private var mediaSession: MediaSession? = null
    private var volumeLevel = 1.0f
    private val settingsPrefs by lazy { getSharedPreferences("dark_music_settings", MODE_PRIVATE) }
    private val settingsHandler = Handler(Looper.getMainLooper())
    private var sleepTimerTask: Runnable? = null
    private val notificationId = 7301
    private val notificationChannelId = "dark_music_playback"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        initializeMediaSession()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7304)
        }
        waveBackground = WaveBackgroundDrawable()
        buildUi()
        handleIncomingShare(intent)
        if (settingsPrefs.getBoolean("keep_screen_on", false)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        waveBackground?.setTheme(settingsPrefs.getInt("visual_theme", 0))
    }

    private fun buildUi() {
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        val pages = FrameLayout(this)
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(18))
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        val downloaderScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(rootContainer)
        }
        val downloaderPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        downloaderPage.addView(downloaderScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val title = TextView(this).apply {
            text = "DARK MUSIC"; textSize = 29f
            setTextColor(accentColor); gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "DESCARGADOR MP3"; textSize = 13f
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
        }
        previewImage = ImageView(this).apply {
            setBackgroundColor(Color.rgb(28, 32, 40))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(android.R.drawable.ic_media_play)
            contentDescription = "Carátula del vídeo"
        }
        val previewFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(3), dp(3), dp(3))
            setBackgroundColor(accentColor)
            addView(previewImage, LinearLayout.LayoutParams(-1, dp(210)))
        }
        previewTitle = TextView(this).apply {
            text = "La carátula del vídeo aparecerá aquí al pegar el enlace."
            textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        urlInput = EditText(this).apply {
            hint = "Pega aquí la URL del vídeo"; setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE); textSize = 15f; setSingleLine(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(28, 32, 40))
        }
        downloadButton = Button(this).apply {
            text = "DESCARGAR"; textSize = 16f
            setTextColor(Color.BLACK); setBackgroundColor(accentColor)
            isAllCaps = false; setOnClickListener { startDownload() }
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0; visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(55, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
        }
        status = TextView(this).apply {
            text = "Pega un enlace para ver la carátula."; textSize = 13f
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        rootContainer.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        rootContainer.addView(subtitle, LinearLayout.LayoutParams(-1, dp(25)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(12)))
        rootContainer.addView(previewFrame, LinearLayout.LayoutParams(-1, dp(216)))
        rootContainer.addView(previewTitle, LinearLayout.LayoutParams(-1, dp(58)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(8)))
        rootContainer.addView(urlInput, LinearLayout.LayoutParams(-1, dp(54)))
        rootContainer.addView(Space(this), LinearLayout.LayoutParams(1, dp(8)))
        rootContainer.addView(downloadButton, LinearLayout.LayoutParams(-1, dp(54)))
        rootContainer.addView(progress, LinearLayout.LayoutParams(-1, dp(8)))
        rootContainer.addView(status, LinearLayout.LayoutParams(-1, dp(52)))

        playerRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = waveBackground
        }
        val playerScroll = ScrollView(this).apply { isFillViewport = true; addView(playerRoot) }
        val playerPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        playerPage.addView(playerScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val playerHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playerHeader.addView(TextView(this).apply {
            text = "REPRODUCTOR"; textSize = 13f; letterSpacing = 0.18f
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(14))
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        val playerMenuButton = TextView(this).apply {
            text = "⋮"; textSize = 30f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); contentDescription = "Abrir ajustes y opciones"
            isClickable = true; isFocusable = true
            setPadding(dp(12), 0, dp(4), dp(8))
            setOnClickListener { showPlayerOptions(this) }
        }
        playerHeader.addView(playerMenuButton, LinearLayout.LayoutParams(dp(44), dp(40)))
        albumArt = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_media_play)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(Color.rgb(35, 40, 48)); cornerRadius = dp(8).toFloat()
            }
            clipToOutline = true
            contentDescription = "Carátula de la canción"
        }
        val artFrame = FrameLayout(this).apply {
            addView(albumArt, FrameLayout.LayoutParams(-1, dp(300), Gravity.CENTER))
        }
        nowPlaying = TextView(this).apply {
            text = "Selecciona una canción"; textSize = 21f
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            maxLines = 8; includeFontPadding = false
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        titleViewport = FrameLayout(this).apply {
            clipChildren = true
            clipToPadding = true
            addView(nowPlaying, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        }
        artistLabel = TextView(this).apply {
            text = "DARK MUSIC"; textSize = 14f; setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(12))
        }
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL
        }
        favoriteButton = actionIcon(R.drawable.ic_favorite, "Añadir a favoritos") { toggleFavorite() }
        val infoButton = actionIcon(R.drawable.ic_info, "Información de la canción") { showTrackInfo() }
        val queueButton = actionIcon(R.drawable.ic_queue, "Añadir a la cola") { addCurrentToQueue() }
        val moreButton = actionIcon(R.drawable.ic_more, "Más opciones") { showMoreOptions(it) }
        repeatButton = actionIcon(R.drawable.ic_repeat, "Repetición: desactivada") { cycleRepeatMode() }
        shuffleButton = actionIcon(R.drawable.ic_shuffle, "Reproducción aleatoria: desactivada") { toggleShuffle() }
        listOf(favoriteButton, infoButton, queueButton, moreButton, repeatButton, shuffleButton).forEach {
            actions.addView(it, LinearLayout.LayoutParams(0, dp(42), 1f))
        }
        val timeline = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        elapsedLabel = TextView(this).apply {
            text = "0:00"; textSize = 12f; setTextColor(Color.WHITE)
        }
        durationLabel = TextView(this).apply {
            text = "0:00"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.END
        }
        seekBar = SeekBar(this).apply {
            max = 1000; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
            thumbTintList = android.content.res.ColorStateList.valueOf(accentColor)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(70, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
        }
        timeline.addView(elapsedLabel, LinearLayout.LayoutParams(dp(42), -2))
        timeline.addView(seekBar, LinearLayout.LayoutParams(0, dp(42), 1f))
        timeline.addView(durationLabel, LinearLayout.LayoutParams(dp(42), -2))
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL
        }
        val volumeButton = actionIcon(R.drawable.ic_volume, "Controlar volumen") { showVolumePopup() }
        volumeButton.layoutParams = LinearLayout.LayoutParams(0, dp(76), 0.85f)
        controls.addView(volumeButton)
        controls.addView(actionIcon(R.drawable.ic_skip_previous, "Canción anterior") { playAdjacentTrack(-1) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(76), 1f)
        })
        playPauseButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            contentDescription = "Reproducir"; isClickable = true; isFocusable = true
            setOnClickListener { animatePlayerButton(it); togglePlayback() }
        }
        controls.addView(playPauseButton, LinearLayout.LayoutParams(0, dp(76), 1.2f))
        controls.addView(actionIcon(R.drawable.ic_skip_next, "Canción siguiente") { playAdjacentTrack(1) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(76), 1f)
        })
        val equalizerButton = actionIcon(R.drawable.ic_equalizer, "Abrir ecualizador") { showEqualizerPanel() }
        equalizerButton.layoutParams = LinearLayout.LayoutParams(0, dp(76), 0.85f)
        controls.addView(equalizerButton)
        val libraryHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val libraryTitle = TextView(this).apply {
            text = "MI MÚSICA"; textSize = 17f
            setTextColor(accentColor); gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(6))
        }
        libraryToggleButton = TextView(this).apply {
            text = "-"; textSize = 30f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); contentDescription = "Ocultar lista de Mi música"
            isClickable = true; isFocusable = true
            setOnClickListener {
                animatePlayerButton(it)
                toggleLibraryVisibility()
            }
        }
        libraryHeading.addView(libraryTitle, LinearLayout.LayoutParams(0, dp(42), 1f))
        libraryHeading.addView(libraryToggleButton, LinearLayout.LayoutParams(dp(48), dp(42)))
        libraryContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        playerRoot.addView(playerHeader, LinearLayout.LayoutParams(-1, dp(40)))
        playerRoot.addView(artFrame, LinearLayout.LayoutParams(-1, dp(300)))
        // Fixed-height metadata slots keep all playback controls anchored.
        playerRoot.addView(titleViewport, LinearLayout.LayoutParams(-1, dp(72)))
        playerRoot.addView(artistLabel, LinearLayout.LayoutParams(-1, dp(30)))
        playerRoot.addView(actions, LinearLayout.LayoutParams(-1, dp(42)))
        playerRoot.addView(timeline, LinearLayout.LayoutParams(-1, dp(44)))
        playerRoot.addView(controls, LinearLayout.LayoutParams(-1, dp(76)))
        playerRoot.addView(libraryHeading, LinearLayout.LayoutParams(-1, dp(42)))
        playerRoot.addView(libraryContainer, LinearLayout.LayoutParams(-1, -2))

        val explorerPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
            setBackgroundColor(Color.rgb(5, 6, 9))
        }
        val explorerScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(explorerPage)
        }

        // Portada animada del Explorador: ondas concéntricas y nota musical.
        val explorerHero = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(Color.red(accentColor) / 2, Color.green(accentColor) / 2, Color.blue(accentColor) / 2), Color.rgb(35, 42, 58), Color.rgb(12, 15, 23))
            ).apply { cornerRadius = dp(18).toFloat() }
            clipToOutline = true
        }
        val heroGlow = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(45, 255, 255, 255))
            }
        }
        explorerHero.addView(heroGlow, FrameLayout.LayoutParams(dp(190), dp(190), Gravity.CENTER))
        val outerRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), Color.argb(115, 255, 255, 255))
            }
        }
        explorerHero.addView(outerRing, FrameLayout.LayoutParams(dp(154), dp(154), Gravity.CENTER))
        val innerRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
        }
        explorerHero.addView(innerRing, FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER))
        val musicMark = object : View(this) {
            private val barPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeWidth = dp(5).toFloat()
                setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.argb(150, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            }
            private var pulse = 0.5f
            fun setPulse(value: Float) { pulse = value; invalidate() }
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                val centerX = width / 2f
                val centerY = height / 2f
                val unit = dp(34).toFloat()
                val heights = floatArrayOf(0.34f, 0.62f, 0.92f, 0.72f, 0.42f)
                val offsets = floatArrayOf(-2f, 1f, 0f, -1f, 2f)
                for (i in heights.indices) {
                    val x = centerX + (i - 2) * dp(13).toFloat()
                    val h = unit * (heights[i] + offsets[i] * pulse * 0.035f)
                    canvas.drawLine(x, centerY - h / 2f, x, centerY + h / 2f, barPaint)
                }
            }
        }.apply {
            contentDescription = "Símbolo de ondas de DARK MUSIC"
        }
        explorerHero.addView(musicMark, FrameLayout.LayoutParams(dp(120), dp(120), Gravity.CENTER))
        val heroCaption = TextView(this).apply {
            text = "Busca canciones en las carpetas de tu teléfono"
            textSize = 14f
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
            setTextColor(Color.WHITE)
            setShadowLayer(dp(5).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        }
        explorerHero.addView(heroCaption, FrameLayout.LayoutParams(-1, dp(42), Gravity.BOTTOM))
        explorerPage.addView(explorerHero, LinearLayout.LayoutParams(-1, dp(238)))

        explorerPulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1700
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { animation ->
                val t = animation.animatedValue as Float
                outerRing.scaleX = 0.92f + 0.20f * t
                outerRing.scaleY = 0.92f + 0.20f * t
                outerRing.alpha = 0.55f + 0.40f * (1f - t)
                innerRing.scaleX = 0.94f + 0.12f * (1f - t)
                innerRing.scaleY = 0.94f + 0.12f * (1f - t)
                heroGlow.alpha = 0.55f + 0.40f * t
                musicMark.scaleX = 0.96f + 0.08f * t
                musicMark.scaleY = 0.96f + 0.08f * t
                musicMark.setPulse(t)
            }
            start()
        }

        val addFolderButton = TextView(this).apply {
            text = "＋    AGREGAR CARPETA"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 25, 33))
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), accentColor)
            }
            isClickable = true
            isFocusable = true
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { openFolderPicker(); animatePlayerButton(this) }
        }
        explorerFolders = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        explorerStatus = TextView(this).apply {
            text = "Aún no has seleccionado carpetas."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        val refreshLibraryButton = TextView(this).apply {
            text = "⟳    ESCANEAR"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(accentColor)
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), Color.rgb(65, 68, 78))
            }
            isClickable = true
            isFocusable = true
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                animatePlayerButton(this)
                explorerSpeedReset = null
                explorerPulseAnimator?.duration = 320L
                val restoreSpeed = Runnable { explorerPulseAnimator?.duration = 1700L }
                explorerSpeedReset = restoreSpeed
                explorerHero.postDelayed(restoreSpeed, 3000L)
                refreshLibrary()
            }
        }
        val addFolderParams = LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(16) }
        explorerPage.addView(addFolderButton, addFolderParams)
        explorerPage.addView(explorerFolders, LinearLayout.LayoutParams(-1, -2))
        explorerPage.addView(explorerStatus, LinearLayout.LayoutParams(-1, -2))
        explorerPage.addView(Space(this), LinearLayout.LayoutParams(1, 0, 1f))
        explorerPage.addView(refreshLibraryButton, LinearLayout.LayoutParams(-1, dp(58)))
        val explorerPageContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        explorerPageContainer.addView(explorerScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        libraryPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        val libraryScroll = ScrollView(this).apply { isFillViewport = true; addView(libraryPage) }
        libraryPageContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        libraryPage.addView(libraryPageContent, LinearLayout.LayoutParams(-1, -2))
        val libraryPageContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(libraryScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        videosPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
            setBackgroundColor(Color.rgb(9, 11, 15))
        }
        val videosScroll = ScrollView(this).apply { isFillViewport = true; addView(videosPage) }
        val videosPageContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(videosScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        renderVideoFolders()

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(12, 15, 20))
        }
        fun createBottomTab(iconRes: Int, description: String, index: Int): ImageView =
            ImageView(this).apply {
                setImageResource(iconRes)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(18), dp(16), dp(18), dp(16))
                contentDescription = description
                isClickable = true
                isFocusable = true
                setOnClickListener { showTab(index) }
            }
        downloaderTab = createBottomTab(R.drawable.ic_nav_download, "Descargador", 0)
        playerTab = createBottomTab(R.drawable.ic_nav_player, "Reproductor", 1)
        explorerTab = createBottomTab(R.drawable.ic_nav_explorer, "Explorador", 2)
        libraryTab = createBottomTab(R.drawable.ic_nav_library, "Biblioteca", 3)
        videosTab = createBottomTab(R.drawable.ic_nav_videos, "Vídeos", 4)
        downloaderTab.setOnClickListener { showTab(0) }
        playerTab.setOnClickListener { showTab(1) }
        explorerTab.setOnClickListener { showTab(2) }
        bottom.addView(downloaderTab, LinearLayout.LayoutParams(0, dp(58), 1f))
        bottom.addView(playerTab, LinearLayout.LayoutParams(0, dp(58), 1f))
        bottom.addView(explorerTab, LinearLayout.LayoutParams(0, dp(58), 1f))
        bottom.addView(libraryTab, LinearLayout.LayoutParams(0, dp(58), 1f))
        bottom.addView(videosTab, LinearLayout.LayoutParams(0, dp(58), 1f))
        pages.addView(downloaderPage, FrameLayout.LayoutParams(-1, -1))
        pages.addView(playerPage, FrameLayout.LayoutParams(-1, -1))
        pages.addView(explorerPageContainer, FrameLayout.LayoutParams(-1, -1))
        pages.addView(libraryPageContainer, FrameLayout.LayoutParams(-1, -1))
        pages.addView(videosPageContainer, FrameLayout.LayoutParams(-1, -1))
        shell.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(bottom, LinearLayout.LayoutParams(-1, dp(58)))
        setContentView(shell)
        showTab(0)
        selectedFolderUris.addAll(getSharedPreferences("dark_music_explorer", MODE_PRIVATE)
            .getStringSet("folders", emptySet()) ?: emptySet())
        renderSelectedFolders()
        favoriteUris.addAll(getSharedPreferences("dark_music_player", MODE_PRIVATE)
            .getStringSet("favorites", emptySet()) ?: emptySet())
        refreshActionIcons()
        refreshLibrary()

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser) mediaPlayer?.let { if (it.duration > 0) it.seekTo(value * it.duration / 1000) }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        urlInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                schedulePreview(s?.toString()?.trim().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun handleIncomingShare(incoming: Intent) {
        if (incoming.action != Intent.ACTION_SEND) return
        val sharedText = incoming.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val sharedUrl = Regex("https?://[^\\s<>\\\"']+", RegexOption.IGNORE_CASE)
            .find(sharedText)?.value
            ?.trimEnd('.', ',', ';', ')', ']', '!')
            ?: incoming.data?.toString()
            ?: sharedText.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (sharedUrl.isNullOrBlank()) {
            runOnUiThread { toast("No se encontró un enlace válido en lo compartido.") }
            return
        }
        runOnUiThread {
            showTab(0)
            urlInput.setText(sharedUrl)
            urlInput.setSelection(urlInput.text.length)
            status.text = "Enlace recibido. Buscando carátula..."
            rootContainer.post { urlInput.requestFocus() }
        }
    }

    private fun initializeMediaSession() {
        mediaSession = MediaSession(this, "DARK MUSIC").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { runOnUiThread { if (mediaPlayer?.isPlaying != true) togglePlayback() } }
                override fun onPause() { runOnUiThread { if (mediaPlayer?.isPlaying == true) togglePlayback() } }
                override fun onSkipToNext() { runOnUiThread { playAdjacentTrack(1) } }
                override fun onSkipToPrevious() { runOnUiThread { playAdjacentTrack(-1) } }
            })
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            isActive = true
        }
        activeMediaSession = mediaSession
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(
                notificationChannelId, "Reproducción de DARK MUSIC", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Controles para la música que está sonando" })
        }
    }

    private fun mediaAction(label: String, icon: Int, action: String, requestCode: Int): Notification.Action {
        val intent = Intent(this, MediaNotificationReceiver::class.java).setAction(action)
        val pending = PendingIntent.getBroadcast(this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(icon, label, pending).build()
    }

    private fun updateMediaNotification() {
        val player = mediaPlayer ?: return
        val session = mediaSession ?: return
        val playing = runCatching { player.isPlaying }.getOrDefault(false)
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, currentTrackName)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artistLabel.text?.toString() ?: "Sin artista")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, runCatching { player.duration.toLong() }.getOrDefault(0L))
            .build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                runCatching { player.currentPosition.toLong() }.getOrDefault(0L), if (playing) 1f else 0f)
            .build())
        val openIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val content = PendingIntent.getActivity(this, 7300, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, notificationChannelId)
            else Notification.Builder(this)
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(currentTrackName.ifBlank { "DARK MUSIC" })
            .setContentText(artistLabel.text?.toString() ?: "Sin artista")
            .setContentIntent(content)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .addAction(mediaAction("Anterior", android.R.drawable.ic_media_previous, ACTION_MEDIA_PREVIOUS, 7301))
            .addAction(mediaAction(if (playing) "Pausar" else "Reproducir",
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) ACTION_MEDIA_PAUSE else ACTION_MEDIA_PLAY, 7302))
            .addAction(mediaAction("Siguiente", android.R.drawable.ic_media_next, ACTION_MEDIA_NEXT, 7303))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(notificationId, notification)
    }

    private fun showVolumePopup() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
            setBackgroundColor(Color.rgb(22, 28, 36))
        }
        panel.addView(TextView(this).apply {
            text = "VOLUMEN DE MÚSICA"; textSize = 14f; setTextColor(accentColor)
        })
        val value = TextView(this).apply {
            text = "${(volumeLevel * 100).toInt()}%"; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }
        val slider = SeekBar(this).apply {
            max = 100; progress = (volumeLevel * 100).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
            thumbTintList = android.content.res.ColorStateList.valueOf(accentColor)
        }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    volumeLevel = progress / 100f
                    mediaPlayer?.setVolume(volumeLevel, volumeLevel)
                    value.text = "$progress%"
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        panel.addView(value)
        panel.addView(slider, LinearLayout.LayoutParams(-1, dp(44)))
        android.app.AlertDialog.Builder(this).setView(panel).setNegativeButton("Cerrar", null).show()
    }

    private fun attachEqualizer(audioSessionId: Int) {
        try {
            equalizer?.release()
            equalizer = Equalizer(0, audioSessionId).apply {
                enabled = true
                val prefs = getSharedPreferences("dark_music_equalizer", MODE_PRIVATE)
                for (band in 0 until numberOfBands.toInt()) {
                    setBandLevel(band.toShort(), prefs.getInt("band_$band", 0).toShort())
                }
            }
        } catch (_: Exception) {
            equalizer = null
            toast("El ecualizador no está disponible en este dispositivo.")
        }
    }

    private fun showEqualizerPanel() {
        val eq = equalizer ?: run {
            toast(if (mediaPlayer == null) "Reproduce una canción para activar el ecualizador."
                else "El ecualizador no está disponible en este dispositivo.")
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            setBackgroundColor(Color.rgb(18, 23, 30))
        }
        panel.addView(TextView(this).apply {
            text = "ECUALIZADOR"; textSize = 17f; setTextColor(accentColor)
        })
        val range = eq.bandLevelRange
        val minLevel = range[0].toInt()
        val maxLevel = range[1].toInt()
        val sliders = mutableListOf<SeekBar>()
        for (band in 0 until eq.numberOfBands.toInt()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val hz = eq.getCenterFreq(band.toShort()) / 1000
            row.addView(TextView(this).apply {
                text = if (hz >= 1000) "${hz / 1000} kHz" else "${hz} Hz"
                setTextColor(Color.WHITE); textSize = 12f
            }, LinearLayout.LayoutParams(dp(58), dp(42)))
            val slider = SeekBar(this).apply {
                max = maxLevel - minLevel
                progress = eq.getBandLevel(band.toShort()).toInt() - minLevel
                progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
                thumbTintList = android.content.res.ColorStateList.valueOf(accentColor)
            }
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val level = value + minLevel
                        runCatching { eq.setBandLevel(band.toShort(), level.toShort()) }
                        getSharedPreferences("dark_music_equalizer", MODE_PRIVATE).edit()
                            .putInt("band_$band", level).apply()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
            row.addView(slider, LinearLayout.LayoutParams(0, dp(42), 1f))
            panel.addView(row)
            sliders.add(slider)
        }
        val presetNames = listOf("Personalizado", "Normal", "Rock", "Pop", "Jazz", "Clásica", "Dance")
        panel.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, presetNames)
            setSelection(0)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (position == 0) return
                    val preset = (0 until eq.numberOfPresets.toInt()).firstOrNull {
                        eq.getPresetName(it.toShort()).equals(presetNames[position], ignoreCase = true)
                    } ?: (position - 1).coerceAtMost((eq.numberOfPresets - 1).toInt())
                    runCatching { eq.usePreset(preset.toShort()) }
                    for (band in 0 until eq.numberOfBands.toInt()) {
                        val level = eq.getBandLevel(band.toShort()).toInt()
                        getSharedPreferences("dark_music_equalizer", MODE_PRIVATE).edit()
                            .putInt("band_$band", level).apply()
                        sliders[band].progress = level - minLevel
                    }
                }
            }
        })
        android.app.AlertDialog.Builder(this).setView(panel).setPositiveButton("Listo", null).show()
    }

    private fun showTab(selected: Int) {
        if (selected !in 0..4) return
        currentTabIndex = selected
        val content = findViewById<View>(android.R.id.content) as? FrameLayout ?: return
        val shell = content.getChildAt(0) as? LinearLayout ?: return
        val pageFrame = shell.getChildAt(0) as? FrameLayout ?: return
        for (index in 0 until pageFrame.childCount) {
            pageFrame.getChildAt(index).visibility = if (index == selected) View.VISIBLE else View.GONE
        }
        val active = accentColor
        val inactive = Color.LTGRAY
        downloaderTab.imageTintList = android.content.res.ColorStateList.valueOf(if (selected == 0) active else inactive)
        playerTab.imageTintList = android.content.res.ColorStateList.valueOf(if (selected == 1) active else inactive)
        explorerTab.imageTintList = android.content.res.ColorStateList.valueOf(if (selected == 2) active else inactive)
        libraryTab.imageTintList = android.content.res.ColorStateList.valueOf(if (selected == 3) active else inactive)
        videosTab.imageTintList = android.content.res.ColorStateList.valueOf(if (selected == 4) active else inactive)
        if (selected == 3) renderLibraryPage()
        if (selected == 4) requestVideoLibraryAccessAndScan()
    }


    private fun requestVideoLibraryAccessAndScan() {
        val permission = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_VIDEO"
            else "android.permission.READ_EXTERNAL_STORAGE"
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(permission), 7401)
        } else scanAllPhoneVideos()
    }

    private fun scanAllPhoneVideos() {
        videosPage.removeAllViews()
        videosPage.addView(TextView(this).apply {
            text = "Buscando vídeos del teléfono…"; textSize = 15f; setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER; setPadding(0, dp(28), 0, dp(28))
        })
        videoMetaExecutor.execute {
            val found = mutableListOf<LocalVideo>()
            val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.RELATIVE_PATH, MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT)
            try {
                contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection,
                    null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val pathCol = cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                    val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                    val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                    val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val rawPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                        val folder = rawPath.trimEnd('/').substringAfterLast('/').ifBlank { "Vídeos" }
                        found.add(LocalVideo(
                            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                            cursor.getString(nameCol) ?: "Vídeo",
                            folder,
                            if (durationCol >= 0) cursor.getLong(durationCol) else 0L,
                            if (widthCol >= 0) cursor.getInt(widthCol) else 0,
                            if (heightCol >= 0) cursor.getInt(heightCol) else 0
                        ))
                    }
                }
            } catch (_: SecurityException) { }
            runOnUiThread {
                if (isFinishing || isDestroyed || currentTabIndex != 4) return@runOnUiThread
                localVideos.clear()
                localVideos.addAll(found)
                renderVideoFolders()
            }
        }
    }

    private fun renderVideoFolders() {
        if (!::videosPage.isInitialized) return
        videosPage.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = if (videoFolderOpen == null) "ÁLBUM DE VÍDEOS" else videoFolderOpen!!
            textSize = 19f; setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(accentColor); gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        if (videoFolderOpen != null) {
            header.addView(TextView(this).apply {
                text = "‹"; textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { videoFolderOpen = null; renderVideoFolders() }
            })
        }
        header.addView(TextView(this).apply {
            text = "⟳"; textSize = 25f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(6), 0); contentDescription = "Actualizar vídeos"
            setOnClickListener { scanAllPhoneVideos() }
        })
        videosPage.addView(header)
        videosPage.addView(View(this).apply { setBackgroundColor(Color.rgb(42, 45, 54)) },
            LinearLayout.LayoutParams(-1, dp(1)))
        if (localVideos.isEmpty()) {
            videosPage.addView(TextView(this).apply {
                text = "No se encontraron vídeos. Comprueba el permiso de acceso y actualiza."
                textSize = 14f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
                setPadding(dp(12), dp(35), dp(12), dp(35))
            })
            return
        }
        if (videoFolderOpen == null) {
            val grouped = localVideos.groupBy { it.folder }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            videosPage.addView(TextView(this).apply {
                text = "${grouped.size} carpetas · ${localVideos.size} vídeos"
                textSize = 12f; setTextColor(Color.LTGRAY); setPadding(dp(4), dp(10), 0, dp(12))
            })
            grouped.forEach { (folder, items) ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(18, 21, 29)); cornerRadius = dp(14).toFloat()
                        setStroke(dp(1), Color.rgb(43, 48, 60))
                    }
                    setOnClickListener { videoFolderOpen = folder; renderVideoFolders() }
                }
                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.rgb(34, 39, 50))
                    setImageResource(android.R.drawable.ic_media_play)
                }
                card.addView(thumb, LinearLayout.LayoutParams(dp(88), dp(66)))
                val labels = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                    addView(TextView(this@MainActivity).apply {
                        text = folder; textSize = 15f; setTextColor(Color.WHITE)
                        setTypeface(null, android.graphics.Typeface.BOLD); maxLines = 1
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = "${items.size} vídeos"; textSize = 12f; setTextColor(Color.LTGRAY)
                    })
                }
                card.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(TextView(this).apply {
                    text = "›"; textSize = 26f; setTextColor(accentColor)
                })
                videosPage.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
                loadVideoThumbnail(items.first().uri) { bitmap -> if (bitmap != null) thumb.setImageBitmap(bitmap) }
            }
        } else {
            val items = localVideos.filter { it.folder == videoFolderOpen }
            items.forEach { video ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener { playLocalVideo(video) }
                }
                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.rgb(30, 34, 43))
                    setImageResource(android.R.drawable.ic_media_play)
                }
                row.addView(thumb, LinearLayout.LayoutParams(dp(112), dp(76)))
                val info = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                    addView(TextView(this@MainActivity).apply {
                        text = video.name; textSize = 14f; setTextColor(Color.WHITE); maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    val duration = video.durationMs / 1000
                    addView(TextView(this@MainActivity).apply {
                        text = "%d:%02d · %s".format(duration / 60, duration % 60,
                            if (video.width > 0) "${video.width}×${video.height}" else "Vídeo")
                        textSize = 12f; setTextColor(Color.LTGRAY); setPadding(0, dp(4), 0, 0)
                    })
                }
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                videosPage.addView(row, LinearLayout.LayoutParams(-1, -2))
                videosPage.addView(View(this).apply { setBackgroundColor(Color.rgb(35, 38, 46)) },
                    LinearLayout.LayoutParams(-1, dp(1)))
                loadVideoThumbnail(video.uri) { bitmap -> if (bitmap != null) thumb.setImageBitmap(bitmap) }
            }
        }
    }

    private fun loadVideoThumbnail(uri: Uri, callback: (Bitmap?) -> Unit) {
        videoMetaExecutor.execute {
            val bitmap = try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(this, uri)
                val frame = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                retriever.release()
                frame
            } catch (_: Exception) { null }
            runOnUiThread { if (!isFinishing && !isDestroyed) callback(bitmap) }
        }
    }

    private fun playLocalVideo(video: LocalVideo) {
        // Reproductor a pantalla completa: ajusta el tamaño del TextureView al aspecto real
        // del vídeo. No se escala la matriz de la textura (eso la hacía diminuta).
        val previousOrientation = requestedOrientation
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR

        val dialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val texture = TextureView(this)
        val player = ExoPlayer.Builder(this).build()
        val controllerHandler = Handler(Looper.getMainLooper())
        var released = false
        var scrubbing = false
        var controlsVisible = true
        var videoWidth = 0
        var videoHeight = 0
        var videoRotation = 0

        fun updateTextureLayout() {
            val availableWidth = root.width
            val availableHeight = root.height
            if (availableWidth <= 0 || availableHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
            val rotated = videoRotation == 90 || videoRotation == 270
            val sourceWidth = if (rotated) videoHeight.toFloat() else videoWidth.toFloat()
            val sourceHeight = if (rotated) videoWidth.toFloat() else videoHeight.toFloat()
            val scale = minOf(availableWidth / sourceWidth, availableHeight / sourceHeight)
            val targetWidth = (sourceWidth * scale).toInt().coerceAtLeast(1)
            val targetHeight = (sourceHeight * scale).toInt().coerceAtLeast(1)
            val params = texture.layoutParams as FrameLayout.LayoutParams
            if (params.width != targetWidth || params.height != targetHeight) {
                params.width = targetWidth
                params.height = targetHeight
                params.gravity = Gravity.CENTER
                texture.layoutParams = params
            }
        }
        root.addView(texture, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateTextureLayout() }

        val centerPlay = TextView(this).apply {
            text = "Ⅱ"; textSize = 32f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(190, 20, 24, 32)); setStroke(dp(1), Color.argb(65, 255, 255, 255)) }
            contentDescription = "Pausar o reanudar vídeo"
            isClickable = true
            isFocusable = true
        }
        root.addView(centerPlay, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))

        val controller = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(12))
            setBackgroundColor(Color.argb(190, 0, 0, 0))
        }
        val timeline = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val currentTime = TextView(this).apply { text = "0:00"; textSize = 12f; setTextColor(Color.WHITE) }
        val totalTime = TextView(this).apply { text = "0:00"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.END }
        val videoSeek = SeekBar(this).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        }
        timeline.addView(currentTime, LinearLayout.LayoutParams(dp(44), -2))
        timeline.addView(videoSeek, LinearLayout.LayoutParams(0, dp(38), 1f))
        timeline.addView(totalTime, LinearLayout.LayoutParams(dp(44), -2))
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        fun control(text: String, description: String, action: () -> Unit): TextView =
            TextView(this).apply {
                this.text = text; textSize = 30f; gravity = Gravity.CENTER
                setTextColor(Color.WHITE); contentDescription = description
                setPadding(dp(24), dp(5), dp(24), dp(5))
                minWidth = dp(64); minHeight = dp(52)
                isClickable = true; isFocusable = true
                setOnClickListener { action() }
            }
        fun skipControl(forward: Boolean): View = object : View(this) {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; style = android.graphics.Paint.Style.STROKE
                strokeWidth = dp(2).toFloat(); strokeCap = android.graphics.Paint.Cap.ROUND
            }
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas)
                val cx = width / 2f
                val cy = height / 2f
                val radius = dp(13).toFloat()
                val rect = android.graphics.RectF(cx-radius, cy-radius, cx+radius, cy+radius)
                val start = if (forward) 42f else 218f
                canvas.drawArc(rect, start, if (forward) 285f else -285f, false, p)
                val arrow = android.graphics.Path()
                if (forward) {
                    arrow.moveTo(cx + radius, cy - dp(7).toFloat())
                    arrow.lineTo(cx + radius + dp(1).toFloat(), cy + dp(2).toFloat())
                    arrow.lineTo(cx + radius - dp(8).toFloat(), cy - dp(1).toFloat())
                } else {
                    arrow.moveTo(cx - radius, cy + dp(7).toFloat())
                    arrow.lineTo(cx - radius - dp(1).toFloat(), cy - dp(2).toFloat())
                    arrow.lineTo(cx - radius + dp(8).toFloat(), cy + dp(1).toFloat())
                }
                arrow.close()
                p.style = android.graphics.Paint.Style.FILL
                canvas.drawPath(arrow, p)
                p.style = android.graphics.Paint.Style.FILL
                p.textSize = dp(10).toFloat()
                p.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                p.textAlign = android.graphics.Paint.Align.CENTER
                canvas.drawText("10", cx, cy + dp(4).toFloat(), p)
                p.style = android.graphics.Paint.Style.STROKE
            }
        }.apply {
            contentDescription = if (forward) "Avanzar 10 segundos" else "Retroceder 10 segundos"
            isClickable = true; isFocusable = true
            setOnClickListener {
                val duration = player.duration
                val current = player.currentPosition.coerceAtLeast(0L)
                val target = if (forward) {
                    if (duration > 0L) (current + 10_000L).coerceAtMost(duration) else current + 10_000L
                } else (current - 10_000L).coerceAtLeast(0L)
                player.seekTo(target)
                currentTime.text = formatTime((target / 1000L).toInt() * 1000)
                if (duration > 0L) videoSeek.progress = ((target * 1000L) / duration).toInt().coerceIn(0, 1000)
                controllerHandler.postDelayed({ if (!released) { currentTime.text = formatTime((player.currentPosition / 1000L).toInt() * 1000) } }, 120L)
            }
        }.also { it.layoutParams = LinearLayout.LayoutParams(dp(76), dp(52)) }
        val bottomPlay = control("Ⅱ", "Pausar vídeo") {
            if (player.isPlaying) player.pause() else player.play()
        }
        actions.addView(skipControl(false))
        actions.addView(bottomPlay)
        actions.addView(skipControl(true))
        controller.addView(timeline, LinearLayout.LayoutParams(-1, dp(42)))
        controller.addView(actions, LinearLayout.LayoutParams(-1, dp(42)))
        root.addView(controller, FrameLayout.LayoutParams(-1, dp(104), Gravity.BOTTOM))

        fun refreshControls() {
            val playing = player.isPlaying
            val symbol = if (playing) "Ⅱ" else "▶"
            centerPlay.text = symbol
            bottomPlay.text = symbol
            centerPlay.contentDescription = if (playing) "Pausar vídeo" else "Reanudar vídeo"
            bottomPlay.contentDescription = centerPlay.contentDescription
        }
        fun showControls() {
            controlsVisible = true
            controller.visibility = View.VISIBLE
            centerPlay.visibility = View.VISIBLE
            controllerHandler.removeCallbacksAndMessages(null)
            controllerHandler.postDelayed({
                if (!released && player.isPlaying) {
                    controlsVisible = false
                    controller.visibility = View.GONE
                    centerPlay.visibility = View.GONE
                }
            }, 3500L)
        }
        fun refreshTimeline() {
            if (released) return
            val rawDuration = player.duration
            val duration = if (rawDuration > 0L && rawDuration != androidx.media3.common.C.TIME_UNSET) rawDuration else 0L
            val position = player.currentPosition.coerceAtLeast(0L)
            totalTime.text = if (duration > 0L) formatTime((duration / 1000L).toInt() * 1000) else "--:--"
            if (!scrubbing) {
                currentTime.text = formatTime((position / 1000L).toInt() * 1000)
                if (duration > 0L) videoSeek.progress = ((position * 1000L) / duration).toInt().coerceIn(0, 1000)
            }
            controllerHandler.postDelayed({ refreshTimeline() }, 200L)
        }
        videoSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser && player.duration > 0L) {
                    val position = player.duration * value / 1000L
                    currentTime.text = formatTime((position / 1000L).toInt() * 1000)
                }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) { scrubbing = true; showControls() }
            override fun onStopTrackingTouch(bar: SeekBar?) {
                if (player.duration > 0L) player.seekTo(player.duration * (bar?.progress ?: 0) / 1000L)
                scrubbing = false
                showControls()
            }
        })
        centerPlay.setOnClickListener {
            if (player.isPlaying) player.pause() else player.play()
            refreshControls(); showControls()
        }
        texture.setOnClickListener {
            if (controlsVisible) {
                controlsVisible = false; controller.visibility = View.GONE; centerPlay.visibility = View.GONE
                controllerHandler.removeCallbacksAndMessages(null)
            } else showControls()
        }
        controller.setOnClickListener { showControls() }
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!released) { refreshControls(); refreshTimeline(); if (isPlaying) showControls() } }
            override fun onPlaybackStateChanged(playbackState: Int) { if (!released) refreshTimeline() }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { if (!released) refreshTimeline() }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                videoWidth = videoSize.width
                videoHeight = videoSize.height
                videoRotation = videoSize.unappliedRotationDegrees
                updateTextureLayout()
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (!released && dialog.isShowing) {
                    toast("No se pudo reproducir el vídeo: ${error.errorCodeName}")
                    dialog.dismiss()
                }
            }
        })
        player.setVideoTextureView(texture)
        player.setMediaItem(MediaItem.fromUri(video.uri))
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            released = true
            controllerHandler.removeCallbacksAndMessages(null)
            player.stop()
            player.clearVideoTextureView(texture)
            player.release()
            requestedOrientation = previousOrientation
        }
        dialog.show()
        dialog.window?.apply {
            setLayout(-1, -1)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        }
        texture.post {
            if (dialog.isShowing && !released) {
                player.prepare()
                player.playWhenReady = true
                refreshTimeline()
                showControls()
            }
        }
    }

    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, folderPickerRequest)
    }

    @Deprecated("Deprecated in Android API, retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == downloadFolderPickerRequest) {
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            try {
                contentResolver.takePersistableUriPermission(uri, flags)
                settingsPrefs.edit().putString("last_download_folder", uri.toString()).apply()
                runDownload(pendingDownloadFormat, uri.toString())
            } catch (_: SecurityException) {
                toast("Android no permitió guardar el acceso a esa ubicación.")
            }
            return
        }
        if (requestCode != folderPickerRequest) return
        val flags = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            toast("Android no permitió conservar el acceso a esa carpeta.")
            return
        }
        val key = uri.toString()
        if (!selectedFolderUris.contains(key)) {
            selectedFolderUris.add(key)
            saveSelectedFolders()
            renderSelectedFolders()
            toast("Carpeta agregada.")
        } else toast("Esa carpeta ya está seleccionada.")
    }

    private fun saveSelectedFolders() {
        getSharedPreferences("dark_music_explorer", MODE_PRIVATE).edit()
            .putStringSet("folders", selectedFolderUris.toSet()).apply()
    }

    private fun folderDisplayName(treeUri: Uri): String {
        return try {
            val documentId = DocumentsContract.getTreeDocumentId(treeUri)
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
            contentResolver.query(documentUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) ?: "Carpeta" else "Carpeta"
            } ?: "Carpeta"
        } catch (_: Exception) { "Carpeta seleccionada" }
    }

    private fun renderSelectedFolders() {
        if (!::explorerFolders.isInitialized) return
        explorerFolders.removeAllViews()
        if (selectedFolderUris.isEmpty()) {
            explorerFolders.addView(TextView(this).apply {
                text = "Agrega una o varias carpetas para buscar tus canciones."
                setTextColor(Color.LTGRAY); textSize = 14f
                setPadding(0, dp(22), 0, dp(22))
            })
        } else {
            selectedFolderUris.toList().forEach { value ->
                val uri = Uri.parse(value)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(7), dp(8), dp(7))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(17, 20, 27))
                        cornerRadius = dp(13).toFloat()
                        setStroke(dp(1), Color.rgb(38, 42, 52))
                    }
                }
                val folderInfo = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                folderInfo.addView(TextView(this).apply {
                    text = "♫"
                    textSize = 22f
                    setTextColor(Color.rgb(255, 75, 125))
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(dp(36), dp(42)))
                folderInfo.addView(TextView(this).apply {
                    text = folderDisplayName(uri)
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER_VERTICAL
                }, LinearLayout.LayoutParams(0, dp(44), 1f))
                row.addView(folderInfo, LinearLayout.LayoutParams(0, dp(48), 1f))
                row.addView(TextView(this).apply {
                    text = "×"
                    textSize = 25f
                    gravity = Gravity.CENTER
                    setTextColor(Color.rgb(255, 90, 130))
                    contentDescription = "Quitar carpeta"
                    isClickable = true
                    setOnClickListener {
                        selectedFolderUris.remove(value)
                        saveSelectedFolders()
                        renderSelectedFolders()
                        refreshLibrary()
                    }
                }, LinearLayout.LayoutParams(dp(42), dp(44)))
                explorerFolders.addView(row)
                val spacer = Space(this)
                explorerFolders.addView(spacer, LinearLayout.LayoutParams(1, dp(8)))
            }
        }
        explorerStatus.text = "${selectedFolderUris.size} carpeta(s) seleccionada(s)."
    }

    private fun scanFolder(treeUri: Uri, documentId: String, output: MutableList<Pair<Uri, String>>,
                           visited: MutableSet<String>, depth: Int = 0) {
        if (depth > 12 || !visited.add(documentId)) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val childId = cursor.getString(idIndex)
                val name = cursor.getString(nameIndex) ?: "Audio"
                val mime = cursor.getString(mimeIndex) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    scanFolder(treeUri, childId, output, visited, depth + 1)
                } else if (mime.startsWith("audio/") ||
                    name.substringAfterLast('.', "").lowercase() in setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma")) {
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    output.add(fileUri to name.substringBeforeLast('.', name))
                }
            }
        }
    }

    private fun rebuildLibraryFromFolders() {
        libraryTracks.clear()
        val seen = mutableSetOf<String>()
        selectedFolderUris.forEach { value ->
            try {
                val tree = Uri.parse(value)
                scanFolder(tree, DocumentsContract.getTreeDocumentId(tree), libraryTracks, seen)
            } catch (_: SecurityException) {
                toast("Se perdió el permiso de una carpeta. Vuelve a agregarla.")
            } catch (_: Exception) { }
        }
        libraryTracks.sortBy { it.second.lowercase() }
    }


    // Extrae el tono dominante de la carátula y crea un fondo oscuro degradado.
    private fun attachAudioVisualizer(audioSessionId: Int) {
        if (Build.VERSION.SDK_INT < 23) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingVisualizerPermission = true
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7310)
            return
        }
        runCatching {
            releaseAudioVisualizer()
            val effect = Visualizer(audioSessionId)
            effect.captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            effect.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, samplingRate: Int) = Unit
                override fun onFftDataCapture(v: Visualizer, fft: ByteArray, samplingRate: Int) {
                    var energy = 0.0
                    var samples = 0
                    var i = 2
                    while (i + 1 < fft.size) {
                        val real = fft[i].toInt()
                        val imaginary = fft[i + 1].toInt()
                        energy += kotlin.math.sqrt((real * real + imaginary * imaginary).toDouble())
                        samples++
                        i += 2
                    }
                    val level = if (samples == 0) 0f else (energy / samples / 90.0).toFloat().coerceIn(0f, 1f)
                    runOnUiThread { waveBackground?.setAudioLevel(level) }
                }
            }, (Visualizer.getMaxCaptureRate() / 2).coerceAtMost(12000), false, true)
            effect.enabled = true
            visualizer = effect
        }
    }

    private fun releaseAudioVisualizer() {
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7401) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) scanAllPhoneVideos()
            else toast("Permite el acceso a vídeos para mostrar las carpetas del teléfono.")
        }
        if (requestCode == 7310) {
            pendingVisualizerPermission = false
            if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                mediaPlayer?.let { attachAudioVisualizer(it.audioSessionId) }
            } else {
                toast("La animación seguirá activa; sin permiso no reaccionará al audio.")
            }
        }
    }

    private inner class WaveBackgroundDrawable : Drawable(), Runnable {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private var baseColor = Color.rgb(34, 70, 52)
        private var deepColor = Color.rgb(7, 13, 17)
        private var phase = 0f
        private var audioLevel = 0f
        private var visualTheme = 0
        private var running = false

        fun setPalette(base: Int, deep: Int) {
            baseColor = base
            deepColor = deep
            invalidateSelf()
        }

        fun setAudioLevel(level: Float) {
            audioLevel = (audioLevel * 0.72f + level * 0.28f).coerceIn(0f, 1f)
        }

        fun setTheme(theme: Int) {
            visualTheme = theme.coerceIn(0, 4)
            if (visualTheme == 0) stop() else start()
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val top = blend(baseColor, Color.BLACK, 0.62f)
            val middle = blend(baseColor, deepColor, 0.68f)
            paint.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                intArrayOf(top, middle, deepColor), null, Shader.TileMode.CLAMP)
            paint.style = Paint.Style.FILL
            canvas.drawRect(b, paint)
            paint.shader = null
            val height = b.height().toFloat()
            val width = b.width().toFloat()
            if (visualTheme == 0) return

            val strength = 0.10f + audioLevel * 0.23f
            when (visualTheme) {
                1 -> {
                    // Olas suaves que recorren la pantalla y reaccionan al audio.
                    for (layer in 0..2) {
                        val center = height * (0.43f + layer * 0.19f)
                        val amplitude = height * (strength + layer * 0.025f)
                        path.reset()
                        path.moveTo(0f, height)
                        val step = (width / 36f).coerceAtLeast(1f)
                        var x = 0f
                        while (x <= width + step) {
                            val wave = kotlin.math.sin((x / width * 6.2f) + phase + layer * 1.35f)
                            val detail = kotlin.math.sin((x / width * 12.0f) - phase * 0.7f + layer)
                            path.lineTo(x, center + wave * amplitude + detail * amplitude * 0.22f)
                            x += step
                        }
                        path.lineTo(width, height)
                        path.close()
                        paint.color = blend(baseColor, Color.WHITE, 0.10f + layer * 0.07f)
                        paint.alpha = 45 + layer * 24
                        canvas.drawPath(path, paint)
                    }
                }
                2 -> {
                    // Gota de luz en el centro: anillos que se expanden hasta los bordes al ritmo.
                    val cx = b.exactCenterX()
                    val cy = b.exactCenterY()
                    val maxRadius = kotlin.math.hypot(width.toDouble(), height.toDouble()).toFloat() * 0.58f
                    val beat = 0.78f + audioLevel * 0.55f
                    for (ring in 0..2) {
                        val progress = ((phase * 0.10f * beat + ring * 0.34f) % 1f)
                        val radius = maxRadius * progress
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = dp(2).toFloat() + audioLevel * dp(3)
                        paint.color = blend(baseColor, Color.WHITE, 0.22f + ring * 0.12f)
                        paint.alpha = ((1f - progress) * (65f + audioLevel * 90f)).toInt().coerceIn(0, 180)
                        canvas.drawCircle(cx, cy, radius, paint)
                    }
                    paint.style = Paint.Style.FILL
                    val glowRadius = dp(34).toFloat() + audioLevel * dp(28)
                    paint.color = blend(baseColor, Color.WHITE, 0.18f)
                    paint.alpha = 55 + (audioLevel * 70).toInt()
                    canvas.drawCircle(cx, cy, glowRadius, paint)
                }
                3 -> {
                    // Aurora boreal: cintas curvas y translúcidas; nunca dibuja una banda blanca plana.
                    val colors = intArrayOf(
                        Color.rgb(34, 224, 174),
                        Color.rgb(42, 170, 238),
                        Color.rgb(132, 104, 244),
                        Color.rgb(54, 222, 204)
                    )
                    for (layer in 0..3) {
                        val centerY = height * (0.30f + layer * 0.17f)
                        val amplitude = height * (0.075f + audioLevel * 0.045f)
                        val thickness = height * (0.12f + audioLevel * 0.035f)
                        val drift = phase * (0.30f + layer * 0.055f)
                        val color = blend(colors[layer], baseColor, 0.18f)
                        val alpha = (72 + audioLevel * 42f).toInt().coerceIn(65, 125)
                        path.reset()
                        path.moveTo(-width * 0.08f, centerY)
                        path.cubicTo(
                            width * 0.22f, centerY - amplitude * (1.1f + kotlin.math.sin(drift) * 0.25f),
                            width * 0.58f, centerY + amplitude * (1.25f + kotlin.math.cos(drift * 0.8f) * 0.2f),
                            width * 1.08f, centerY - amplitude * 0.25f
                        )
                        path.lineTo(width * 1.08f, centerY + thickness)
                        path.cubicTo(
                            width * 0.62f, centerY + thickness + amplitude * 1.1f,
                            width * 0.26f, centerY + thickness - amplitude * 0.75f,
                            -width * 0.08f, centerY + thickness
                        )
                        path.close()
                        paint.style = Paint.Style.FILL
                        paint.shader = LinearGradient(
                            0f, centerY - thickness, width * 0.72f, centerY + thickness,
                            intArrayOf(
                                Color.argb(0, Color.red(color), Color.green(color), Color.blue(color)),
                                Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)),
                                Color.argb((alpha * 0.72f).toInt(), Color.red(colors[(layer + 1) % colors.size]), Color.green(colors[(layer + 1) % colors.size]), Color.blue(colors[(layer + 1) % colors.size])),
                                Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
                            ), null, Shader.TileMode.CLAMP
                        )
                        canvas.drawPath(path, paint)
                        paint.shader = null
                    }
                    // Resplandor ambiental tenue en la zona inferior.
                    val haze = blend(colors[0], baseColor, 0.42f)
                    paint.shader = LinearGradient(
                        0f, height * 0.48f, 0f, height,
                        intArrayOf(Color.TRANSPARENT, Color.argb(38, Color.red(haze), Color.green(haze), Color.blue(haze))),
                        null, Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, height * 0.48f, width, height, paint)
                    paint.shader = null
                }
                4 -> {
                    // Nebulosa cósmica: nubes de color y estrellas con deriva lenta.
                    val colors = intArrayOf(Color.rgb(95, 90, 235), Color.rgb(25, 190, 220), Color.rgb(222, 75, 165))
                    for (i in colors.indices) {
                        val cx = width * (0.18f + i * 0.34f) + kotlin.math.sin(phase * 0.32f + i) * width * 0.07f
                        val cy = height * (0.30f + (i % 2) * 0.34f) + kotlin.math.cos(phase * 0.25f + i) * height * 0.06f
                        val radius = width * (0.34f + audioLevel * 0.05f)
                        paint.shader = android.graphics.RadialGradient(
                            cx.toFloat(), cy.toFloat(), radius.toFloat(),
                            intArrayOf(Color.argb(68, Color.red(colors[i]), Color.green(colors[i]), Color.blue(colors[i])), Color.argb(0, Color.red(colors[i]), Color.green(colors[i]), Color.blue(colors[i]))),
                            null, Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(cx, cy, radius, paint)
                        paint.shader = null
                    }
                    for (i in 0..34) {
                        val x = ((i * 73f + phase * (5f + i % 4)) % width)
                        val y = ((i * 47f + (i % 5) * 19f) % height)
                        val twinkle = (0.35f + 0.45f * (0.5f + 0.5f * kotlin.math.sin(phase * 1.7f + i))).coerceIn(0.2f, 0.85f)
                        paint.color = Color.argb((twinkle * 190).toInt(), 220, 232, 255)
                        canvas.drawCircle(x.toFloat(), y.toFloat(), dp(1).toFloat() * (0.7f + (i % 3) * 0.35f), paint)
                    }
                }
            }
            paint.alpha = 255
            if (running) {
                phase += 0.035f + audioLevel * 0.035f
                scheduleSelf(this, SystemClock.uptimeMillis() + 33L)
            }
        }

        override fun run() {
            invalidateSelf()
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
        override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE

        override fun onBoundsChange(bounds: android.graphics.Rect) {
            super.onBoundsChange(bounds)
            if (!running && visualTheme != 0) start()
        }

        fun start() {
            if (!running) {
                running = true
                scheduleSelf(this, SystemClock.uptimeMillis() + 33L)
            }
        }

        fun stop() {
            running = false
            unscheduleSelf(this)
        }

        private fun blend(from: Int, to: Int, amount: Float): Int {
            val t = amount.coerceIn(0f, 1f)
            return Color.rgb(
                (Color.red(from) * (1f - t) + Color.red(to) * t).toInt(),
                (Color.green(from) * (1f - t) + Color.green(to) * t).toInt(),
                (Color.blue(from) * (1f - t) + Color.blue(to) * t).toInt()
            )
        }
    }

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

        // Conserva la paleta de la carátula en todo el fondo animado.
        waveBackground?.setPalette(
            Color.rgb(r, g, b),
            Color.rgb((r * 0.12f).toInt(), (g * 0.12f).toInt(), (b * 0.12f).toInt())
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
        previewHandler.postDelayed(task, 450)
    }

    private fun startDownload() {
        if (urlInput.text.toString().trim().isEmpty()) {
            status.text = "Pega primero un enlace."
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            setBackgroundColor(Color.rgb(13, 15, 22))
        }
        panel.addView(TextView(this).apply {
            text = "ELIGE EL FORMATO"
            textSize = 11f; letterSpacing = 0.12f
            setTextColor(Color.LTGRAY)
            setPadding(dp(2), 0, 0, dp(10))
        })
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Nueva descarga")
            .setView(panel)
            .setNegativeButton("Cancelar", null)
            .create()
        fun optionCard(icon: String, title: String, subtitle: String, onClick: () -> Unit): View {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(25, 28, 39))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            val iconView = TextView(this).apply {
                text = icon; textSize = 25f; gravity = Gravity.CENTER
                setTextColor(accentColor)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(34, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                }
            }
            card.addView(iconView, LinearLayout.LayoutParams(dp(52), dp(52)))
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), 0, 0, 0)
                addView(TextView(this@MainActivity).apply {
                    text = title; textSize = 16f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(Color.WHITE)
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle; textSize = 12f
                    setTextColor(Color.LTGRAY); setPadding(0, dp(3), 0, 0)
                })
            }
            card.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(TextView(this).apply {
                text = "›"; textSize = 27f; setTextColor(accentColor)
            })
            return card
        }
        panel.addView(optionCard("♫", "Audio MP3", "Solo música · carátula y metadatos",) {
            pendingDownloadFormat = "mp3"
            dialog.dismiss()
            showDownloadDestinationDialog()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        panel.addView(optionCard("▶", "Vídeo", "Elige la calidad · salida MP4") {
            pendingDownloadFormat = "video"
            dialog.dismiss()
            showVideoQualityDialog()
        }, LinearLayout.LayoutParams(-1, -2))
        dialog.show()
    }

    private fun showVideoQualityDialog() {
        val labels = arrayOf("Automática", "360p", "480p", "720p HD", "1080p Full HD")
        val values = arrayOf("auto", "360p", "480p", "720p", "1080p")
        val saved = settingsPrefs.getString("video_quality", "720p") ?: "720p"
        val checked = values.indexOf(saved).coerceAtLeast(0)
        android.app.AlertDialog.Builder(this)
            .setTitle("Calidad del vídeo")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                pendingVideoQuality = values[which]
                settingsPrefs.edit().putString("video_quality", pendingVideoQuality).apply()
                dialog.dismiss()
                showDownloadDestinationDialog()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showDownloadDestinationDialog() {
        val saved = settingsPrefs.getString("last_download_folder", null)
        val label = saved?.let { runCatching { folderDisplayName(Uri.parse(it)) }.getOrDefault("Carpeta guardada") }
            ?: "Música/DARK MUSIC"
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
            setBackgroundColor(Color.rgb(13, 15, 22))
        }
        panel.addView(TextView(this).apply {
            text = "DESTINO DEL ARCHIVO"
            textSize = 11f; letterSpacing = 0.12f
            setTextColor(Color.LTGRAY)
            setPadding(dp(2), 0, 0, dp(9))
        })
        val locationCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 28, 39))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.argb(90, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            }
            addView(TextView(this@MainActivity).apply {
                text = "▣"; textSize = 24f; setTextColor(accentColor)
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(TextView(this@MainActivity).apply {
                    text = if (saved == null) "UBICACIÓN PREDETERMINADA" else "ÚLTIMA UBICACIÓN"
                    textSize = 10f; letterSpacing = 0.06f; setTextColor(Color.LTGRAY)
                })
                addView(TextView(this@MainActivity).apply {
                    text = label; textSize = 14f; setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(4), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        panel.addView(locationCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Guardar descarga")
            .setView(panel)
            .setPositiveButton(if (saved == null) "Guardar aquí" else "Usar esta ubicación", null)
            .setNeutralButton("Cambiar carpeta", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.dismiss()
                runDownload(pendingDownloadFormat, saved)
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                startActivityForResult(intent, downloadFolderPickerRequest)
            }
        }
        dialog.show()
    }

    private fun runDownload(format: String, destinationUri: String?) {
        val url = urlInput.text.toString().trim()
        downloadButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        status.text = if (format == "video") "Descargando vídeo..." else "Descargando audio y carátula..."
        Thread {
            var workDir: File? = null
            try {
                val outDir = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "DARK MUSIC")
                if (!outDir.exists() && !outDir.mkdirs()) error("No se pudo crear la carpeta temporal.")
                val module = Python.getInstance().getModule("downloader")
                if (format == "video") {
                    val data = JSONObject(module.callAttr("download_video", url, outDir.absolutePath, pendingVideoQuality).toString())
                    workDir = File(data.optString("workdir", ""))
                    val source = File(data.getString("video"))
                    val audioSource = File(data.getString("audio"))
                    if (!source.exists() || source.length() == 0L) error("No se encontró el vídeo descargado.")
                    val title = data.optString("title", "Video")
                    val ext = data.optString("ext", source.extension.ifBlank { "mp4" }).lowercase()
                    val safeName = title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(70).ifEmpty { "Video" }
                    if (!audioSource.exists() || audioSource.length() == 0L) error("No se encontró la pista de audio.")
                    val mp4 = File(cacheDir, "$safeName-${System.currentTimeMillis()}.mp4")
                    val command = "-y -i ${quote(source.absolutePath)} -i ${quote(audioSource.absolutePath)} -map 0:v:0 -map 1:a:0 -c:v copy -c:a aac -b:a 160k -ac 2 -movflags +faststart ${quote(mp4.absolutePath)}"
                    runOnUiThread { status.text = "Uniendo vídeo y audio en MP4..." }
                    val latch = CountDownLatch(1)
                    var success = false
                    FFmpegKit.executeAsync(command) { session ->
                        success = ReturnCode.isSuccess(session.returnCode); latch.countDown()
                    }
                    if (!latch.await(20, TimeUnit.MINUTES) || !success || !mp4.exists() || mp4.length() == 0L) {
                        throw RuntimeException("No se pudo unir el vídeo y el audio en MP4.")
                    }
                    publishDownloadedFile(mp4, "$safeName.mp4", "video/mp4", destinationUri, true)
                    mp4.delete()
                    workDir?.deleteRecursively()
                    runOnUiThread {
                        progress.isIndeterminate = false; progress.progress = 100
                        status.text = "¡Vídeo MP4 guardado! $safeName.mp4"
                        downloadButton.isEnabled = true
                    }
                } else {
                    val data = JSONObject(module.callAttr("download_audio", url, outDir.absolutePath).toString())
                    workDir = File(data.optString("workdir", ""))
                    val audio = data.getString("audio")
                    val thumb = data.optString("thumbnail", "")
                    val title = data.optString("title", "Audio")
                    val safeName = title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(70).ifEmpty { "Audio" }
                    val output = File(cacheDir, "$safeName-${System.currentTimeMillis()}.mp3")
                    val command = buildString {
                        append("-y -i ").append(quote(audio))
                        if (thumb.isNotBlank() && File(thumb).exists()) {
                            append(" -i ").append(quote(thumb))
                            append(" -map 0:a:0 -map 1:v:0 -c:v mjpeg -disposition:v:0 attached_pic")
                        } else append(" -map 0:a:0")
                        append(" -c:a libmp3lame -b:a 192k -id3v2_version 3")
                        append(" -metadata title=").append(quote(title))
                        append(" -metadata artist=").append(quote(data.optString("artist", "")))
                        append(" ").append(quote(output.absolutePath))
                    }
                    runOnUiThread { status.text = "Convirtiendo a MP3 e incrustando carátula..." }
                    val latch = CountDownLatch(1)
                    var success = false
                    FFmpegKit.executeAsync(command) { session ->
                        success = ReturnCode.isSuccess(session.returnCode); latch.countDown()
                    }
                    if (!latch.await(15, TimeUnit.MINUTES) || !success || !output.exists() || output.length() == 0L) {
                        throw RuntimeException("No se pudo convertir el audio a MP3.")
                    }
                    publishDownloadedFile(output, "$safeName.mp3", "audio/mpeg", destinationUri, false)
                    output.delete()
                    workDir?.deleteRecursively()
                    runOnUiThread {
                        progress.isIndeterminate = false; progress.progress = 100
                        status.text = "¡MP3 guardado! $safeName.mp3"
                        downloadButton.isEnabled = true
                        refreshLibrary()
                    }
                }
            } catch (e: Exception) {
                workDir?.deleteRecursively()
                runOnUiThread {
                    status.text = "Error: " + (e.message ?: "No se pudo completar la descarga.")
                    downloadButton.isEnabled = true
                    progress.visibility = View.GONE
                }
            }
        }.start()
    }

    private fun refreshLibrary() {
        if (!::libraryContainer.isInitialized || libraryRefreshRunning) return
        libraryRefreshRunning = true
        libraryContainer.removeAllViews()
        libraryContainer.addView(TextView(this).apply {
            text = "Actualizando biblioteca…"; setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER; setPadding(dp(8), dp(16), dp(8), dp(16))
        })
        libraryMetaExecutor.execute {
            rebuildLibraryFromFolders()
            libraryMainHandler.post {
                libraryRefreshRunning = false
                if (isFinishing || isDestroyed) return@post
                libraryContainer.removeAllViews()
                libraryTracks.forEach { (uri, name) ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    }
                    row.addView(TextView(this).apply {
                        text = name; textSize = 14f; setTextColor(Color.WHITE); maxLines = 2
                        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                    })
                    row.addView(Button(this).apply {
                        text = "▶"; contentDescription = "Reproducir $name"
                        setOnClickListener { animatePlayerButton(it); playTrack(uri, name) }
                    })
                    libraryContainer.addView(row)
                }
                val count = libraryTracks.size
                libraryContainer.addView(TextView(this).apply {
                    text = if (count == 0) {
                        if (selectedFolderUris.isEmpty()) "Abre EXPLORADOR y selecciona las carpetas que contienen música."
                        else "No se encontraron audios en las carpetas seleccionadas."
                    } else "${count} canción(es) encontradas en las carpetas seleccionadas."
                    setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
                    setPadding(8, 12, 8, 12)
                })
                if (::explorerStatus.isInitialized) {
                    explorerStatus.text = "${selectedFolderUris.size} carpeta(s) · ${count} audio(s) encontrados."
                }
                if (::libraryPageContent.isInitialized) renderLibraryPage()
            }
        }
    }

    private var libraryOpenFolder: String? = null
    private var librarySearchText = ""
    private var librarySortByName = true
    private data class LibraryTrackMeta(val artist: String, val duration: String, val artwork: Bitmap?)
    private val libraryMetaCache = java.util.concurrent.ConcurrentHashMap<String, LibraryTrackMeta>()
    private val libraryMetaExecutor = Executors.newFixedThreadPool(2)
    private val libraryMainHandler = Handler(Looper.getMainLooper())
    @Volatile private var libraryRefreshRunning = false

    private fun loadLibraryMeta(uri: Uri, callback: (LibraryTrackMeta) -> Unit) {
        val key = uri.toString()
        val cached = libraryMetaCache[key]
        if (cached != null) { callback(cached); return }
        libraryMetaExecutor.execute {
            val retriever = MediaMetadataRetriever()
            val meta = try {
                retriever.setDataSource(this, uri)
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim()?.takeIf { it.isNotEmpty() } ?: "Sin artista"
                val millis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val seconds = millis / 1000
                val duration = "%d:%02d".format(seconds / 60, seconds % 60)
                val bytes = retriever.embeddedPicture
                val artwork = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 4 }) }
                LibraryTrackMeta(artist, duration, artwork)
            } catch (_: Exception) {
                LibraryTrackMeta("Sin artista", "--:--", null)
            } finally { try { retriever.release() } catch (_: Exception) {} }
            libraryMetaCache[key] = meta
            libraryMainHandler.post { callback(meta) }
        }
    }

    private fun libraryTracksForFolder(folderValue: String): List<Pair<Uri, String>> {
        if (folderValue == "darkmusic://favorites") {
            return libraryTracks.filter { favoriteUris.contains(it.first.toString()) }
        }
        return libraryTracks.filter { pair ->
            runCatching {
                DocumentsContract.getDocumentId(pair.first).startsWith(DocumentsContract.getTreeDocumentId(Uri.parse(folderValue)).trimEnd('/') + "/")
            }.getOrDefault(false)
        }
    }

    private fun playFolderTracks(folderValue: String) {
        val tracks = libraryTracksForFolder(folderValue)
        if (tracks.isEmpty()) { toast("Esta carpeta no tiene canciones."); return }
        folderPlaybackTracks = tracks
        folderPlaybackIndex = 0
        playbackQueue.clear()
        playTrack(tracks.first().first, tracks.first().second, keepFolderQueue = true)
        toast("Reproduciendo carpeta: ${tracks.size} canciones")
    }

    private fun renderLibraryPage() {
        if (!::libraryPageContent.isInitialized) return
        libraryPageContent.removeAllViews()
        val accent = accentColor
        fun text(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
        }
        fun action(label: String, callback: () -> Unit) = TextView(this).apply {
            text = label; textSize = 19f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { callback() }
        }
        fun addHeader(title: String, back: Boolean) {
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }
            if (back) bar.addView(action("‹") { libraryOpenFolder = null; librarySearchText = ""; renderLibraryPage() })
            bar.addView(text(title, 18f).apply {
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
            })
            bar.addView(actionIcon(R.drawable.ic_shuffle, "Reproducir carpeta aleatoriamente") { _ ->
                val tracks = libraryTracksForFolder(libraryOpenFolder ?: "")
                if (tracks.isNotEmpty()) {
                    val selected = tracks.random()
                    playTrack(selected.first, selected.second)
                } else toast("Esta carpeta no tiene canciones.")
            })
            bar.addView(actionIcon(R.drawable.ic_queue, "Cambiar orden de canciones") { _ ->
                librarySortByName = !librarySortByName
                renderLibraryPage()
            })
            bar.addView(actionIcon(R.drawable.ic_more, "Más opciones") { anchor ->
                val menu = PopupMenu(this, anchor)
                menu.menu.add("Actualizar biblioteca").setOnMenuItemClickListener { refreshLibrary(); true }
                menu.menu.add(if (librarySortByName) "Ordenar por duración" else "Ordenar por nombre")
                    .setOnMenuItemClickListener { librarySortByName = !librarySortByName; renderLibraryPage(); true }
                menu.show()
            })
            libraryPageContent.addView(bar)
            val line = View(this).apply { setBackgroundColor(Color.rgb(38, 38, 38)) }
            libraryPageContent.addView(line, LinearLayout.LayoutParams(-1, dp(1)))
        }
        fun folderCard(value: String, favorites: Boolean = false): LinearLayout {
            val tracks = libraryTracksForFolder(value)
            val name = if (favorites) "Favoritos" else folderDisplayName(Uri.parse(value))
            val card = LinearLayout(this).apply {
                tag = value
                orientation = LinearLayout.VERTICAL
                setPadding(dp(5), dp(5), dp(5), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(13, 13, 17))
                    setStroke(dp(1), Color.argb(110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                    cornerRadius = dp(18).toFloat()
                }
                clipToOutline = true
                setOnClickListener { libraryOpenFolder = value; librarySearchText = ""; renderLibraryPage() }
            }
            val artworkFrame = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    setColor(Color.rgb(30, 25, 38)); cornerRadius = dp(14).toFloat()
                }
                clipToOutline = true
            }
            val cover = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.rgb(30, 25, 38))
                if (favorites) {
                    setImageResource(R.drawable.ic_favorite_filled)
                    imageTintList = android.content.res.ColorStateList.valueOf(accentColor)
                    setPadding(dp(42), dp(42), dp(42), dp(42))
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                } else setImageResource(android.R.drawable.ic_menu_gallery)
            }
            artworkFrame.addView(cover, FrameLayout.LayoutParams(-1, -1))
            val playButton = ImageView(this).apply {
                setImageResource(android.R.drawable.ic_media_play)
                imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(13), dp(13), dp(11), dp(13))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accentColor)
                    setStroke(dp(1), Color.argb(65, 255, 255, 255))
                }
                contentDescription = "Reproducir carpeta $name"
                isEnabled = tracks.isNotEmpty()
                alpha = if (tracks.isEmpty()) 0.45f else 1f
                setOnClickListener { playFolderTracks(value) }
            }
            artworkFrame.addView(playButton, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(12), dp(12))
            })
            val categoryBadge = TextView(this).apply {
                text = if (favorites) "★  FAVORITOS" else "♫  CARPETA"
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(9), dp(5), dp(9), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.argb(205, 12, 14, 20))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.argb(170, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                }
            }
            artworkFrame.addView(categoryBadge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
                setMargins(dp(9), dp(9), 0, 0)
            })
            card.addView(artworkFrame, LinearLayout.LayoutParams(-1, dp(170)))
            if (!favorites) {
                tracks.firstOrNull()?.first?.let { uri ->
                    cover.tag = uri.toString()
                    loadLibraryMeta(uri) { meta ->
                        if (cover.tag == uri.toString() && meta.artwork != null) cover.setImageBitmap(meta.artwork)
                    }
                }
            }
            card.addView(text(name, 16f).apply {
                setPadding(dp(9), dp(10), dp(7), dp(1))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            card.addView(text("${tracks.size} canciones", 12f, Color.LTGRAY).apply {
                setPadding(dp(9), dp(2), dp(7), dp(5))
            })
            return card
        }
        val opened = libraryOpenFolder
        if (opened == null) {
            // Tres vueltas de las mismas carpetas permiten un carrusel circular real.
            // La vuelta central es la zona de trabajo; al acercarse a los extremos
            // se reposiciona una vuelta sin animación y el usuario no percibe el salto.
            val folders = mutableListOf<Pair<String, Boolean>>()
            folders.add("darkmusic://favorites" to true)
            selectedFolderUris.forEach { value -> folders.add(value to false) }
            val cycleCount = folders.size
            val collectionHeader = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(8))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = "TU COLECCIÓN"
                        textSize = 19f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        letterSpacing = 0.08f
                    }, LinearLayout.LayoutParams(0, dp(30), 1f))
                    addView(TextView(this@MainActivity).apply {
                        text = "${folders.size} listas"
                        textSize = 12f
                        setTextColor(accentColor)
                        setPadding(dp(10), dp(5), dp(10), dp(5))
                        background = GradientDrawable().apply {
                            setColor(Color.argb(35, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), Color.argb(100, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                        }
                    })
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Desliza para explorar tus carpetas y toca una tarjeta para abrirla."
                    textSize = 12f
                    setTextColor(Color.LTGRAY)
                    setPadding(0, dp(2), 0, 0)
                })
            }
            libraryPageContent.addView(collectionHeader)
            val carouselTrack = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(54), dp(18), dp(54), dp(24))
            }
            val carousel = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                clipChildren = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = false
                addView(carouselTrack, android.view.ViewGroup.LayoutParams(-2, -2))
            }
            repeat(3) {
                folders.forEach { (value, isFavorites) ->
                    carouselTrack.addView(folderCard(value, favorites = isFavorites),
                        LinearLayout.LayoutParams(dp(250), dp(244)).apply {
                            setMargins(dp(9), dp(5), dp(9), dp(8))
                        })
                }
            }
            var cycleWidth = 0
            var lastCenteredValue = libraryCarouselSelectedValue
            fun updateLibraryCarouselFocus() {
                if (carousel.width == 0 || carouselTrack.childCount == 0) return
                val center = carousel.scrollX + carousel.width / 2
                var nearest: View? = null
                var nearestDistance = Int.MAX_VALUE
                for (i in 0 until carouselTrack.childCount) {
                    val item = carouselTrack.getChildAt(i)
                    val distance = kotlin.math.abs((item.left + item.width / 2) - center)
                    val factor = 1f - (distance / (carousel.width * 0.92f)).coerceIn(0f, 1f)
                    item.scaleX = 0.86f + 0.14f * factor
                    item.scaleY = 0.86f + 0.14f * factor
                    item.alpha = 0.48f + 0.52f * factor
                    item.translationZ = dp(12).toFloat() * factor
                    if (distance < nearestDistance) { nearestDistance = distance; nearest = item }
                }
                nearest?.let { item ->
                    val value = item.tag as? String ?: return@let
                    if (value != lastCenteredValue) {
                        lastCenteredValue = value
                        libraryCarouselSelectedValue = value
                    }
                    for (i in 0 until carouselTrack.childCount) {
                        val card = carouselTrack.getChildAt(i)
                        val selected = card === item
                        card.background = GradientDrawable().apply {
                            setColor(Color.rgb(13, 13, 17))
                            setStroke(dp(if (selected) 3 else 1), if (selected) accent else Color.rgb(48, 43, 58))
                            cornerRadius = dp(18).toFloat()
                        }
                    }
                }
            }
            fun snapLibraryCarousel() {
                if (carouselTrack.childCount == 0 || carousel.width == 0) return
                val center = carousel.scrollX + carousel.width / 2
                var closest: View? = null
                var distance = Int.MAX_VALUE
                for (i in 0 until carouselTrack.childCount) {
                    val item = carouselTrack.getChildAt(i)
                    val d = kotlin.math.abs((item.left + item.width / 2) - center)
                    if (d < distance) { distance = d; closest = item }
                }
                closest?.let { item ->
                    val maxScroll = (carouselTrack.width - carousel.width).coerceAtLeast(0)
                    val target = (item.left + item.width / 2 - carousel.width / 2).coerceIn(0, maxScroll)
                    libraryCarouselSelectedValue = item.tag as? String ?: libraryCarouselSelectedValue
                    lastCenteredValue = libraryCarouselSelectedValue
                    if (kotlin.math.abs(target - carousel.scrollX) > dp(2)) carousel.smoothScrollTo(target, 0)
                    else {
                        if (cycleWidth > 0 && carousel.scrollX < cycleWidth) carousel.scrollTo(carousel.scrollX + cycleWidth, 0)
                        else if (cycleWidth > 0 && carousel.scrollX > cycleWidth * 2) carousel.scrollTo(carousel.scrollX - cycleWidth, 0)
                        updateLibraryCarouselFocus()
                    }
                }
            }
            val settleCarousel = Runnable { snapLibraryCarousel() }
            carousel.setOnScrollChangeListener { _, _, _, _, _ ->
                updateLibraryCarouselFocus()
                carousel.removeCallbacks(settleCarousel)
                carousel.postDelayed(settleCarousel, 360L)
            }
            carousel.setOnTouchListener { _, event ->
                if (event.action == android.view.MotionEvent.ACTION_UP || event.action == android.view.MotionEvent.ACTION_CANCEL) {
                    carousel.removeCallbacks(settleCarousel)
                    carousel.postDelayed(settleCarousel, 380L)
                }
                false
            }
            libraryCarouselView = carousel
            libraryPageContent.addView(carousel, LinearLayout.LayoutParams(-1, dp(292)))
            carousel.post {
                if (cycleCount > 0 && carouselTrack.childCount >= cycleCount * 3) {
                    cycleWidth = carouselTrack.getChildAt(cycleCount).left -
                        carouselTrack.getChildAt(0).left
                    // Arrancar en Favoritos, pero en la vuelta central para poder
                    // deslizar hacia atrás y hacia delante indefinidamente.
                    val firstMiddle = carouselTrack.getChildAt(cycleCount)
                    carousel.scrollTo((firstMiddle.left + firstMiddle.width / 2 -
                        carousel.width / 2).coerceAtLeast(0), 0)
                    libraryCarouselSelectedValue = firstMiddle.tag as? String ?: "darkmusic://favorites"
                }
                updateLibraryCarouselFocus()
            }
            libraryPageContent.addView(action("↻  ACTUALIZAR") { refreshLibrary() })
        } else {
            libraryCarouselView = null
            val folderName = if (opened == "darkmusic://favorites") "Favoritos" else folderDisplayName(Uri.parse(opened))
            addHeader(folderName, true)
            val search = EditText(this).apply {
                hint = "⌕  Buscar en esta lista..."
                setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 14f
                setSingleLine(true); setPadding(dp(14), dp(8), dp(14), dp(8))
                setBackgroundColor(Color.rgb(18, 18, 18))
                setText(librarySearchText)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        librarySearchText = s?.toString().orEmpty()
                        renderLibrarySongRows(opened)
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }
            libraryPageContent.addView(search, LinearLayout.LayoutParams(-1, dp(48)))
            val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            rows.id = android.view.View.generateViewId()
            libraryPageContent.addView(rows)
            renderLibrarySongRows(opened, rows)
        }
    }

    private fun renderLibrarySongRows(folderValue: String, target: LinearLayout? = null) {
        val rows = target ?: (0 until libraryPageContent.childCount)
            .mapNotNull { libraryPageContent.getChildAt(it) as? LinearLayout }
            .lastOrNull() ?: return
        rows.removeAllViews()
        val query = librarySearchText.trim().lowercase()
        val tracks = libraryTracksForFolder(folderValue).filter { it.second.lowercase().contains(query) }
            .let { if (librarySortByName) it.sortedBy { p -> p.second.lowercase() } else it }
        tracks.forEach { (uri, name) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(7), dp(8), dp(7))
            }
            val cover = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(android.R.drawable.ic_media_play)
                tag = uri.toString()
            }
            row.addView(cover, LinearLayout.LayoutParams(dp(52), dp(52)))
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
            details.addView(TextView(this).apply {
                text = name; textSize = 15f; setTextColor(Color.WHITE); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val artistView = TextView(this).apply {
                text = "Cargando…"; textSize = 12f; setTextColor(Color.LTGRAY); maxLines = 1
            }
            details.addView(artistView)
            row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            val durationView = TextView(this).apply {
                text = ""; textSize = 12f; setTextColor(Color.LTGRAY)
                setPadding(dp(4), 0, dp(8), 0)
            }
            row.addView(durationView)
            loadLibraryMeta(uri) { meta ->
                if (cover.tag == uri.toString()) {
                    meta.artwork?.let { cover.setImageBitmap(it) }
                    artistView.text = meta.artist
                    durationView.text = meta.duration
                }
            }
            row.addView(actionForLibraryTrack(uri, name))
            row.setOnClickListener { folderPlaybackTracks = emptyList(); folderPlaybackIndex = -1; playTrack(uri, name) }
            rows.addView(row)
        }
        if (tracks.isEmpty()) rows.addView(TextView(this).apply {
            text = "No hay canciones en esta carpeta."; setTextColor(Color.LTGRAY)
            setPadding(dp(16), dp(24), dp(16), dp(24))
        })
    }

    private fun actionForLibraryTrack(uri: Uri, name: String): ImageView = actionIcon(R.drawable.ic_more, "Opciones de $name") { anchor ->
            val menu = PopupMenu(this@MainActivity, anchor)
            menu.menu.add("Reproducir").setOnMenuItemClickListener { folderPlaybackTracks = emptyList(); folderPlaybackIndex = -1; playTrack(uri, name); true }
            menu.menu.add(if (favoriteUris.contains(uri.toString())) "Quitar de favoritos" else "Agregar a favoritos")
                .setOnMenuItemClickListener {
                    if (!favoriteUris.add(uri.toString())) favoriteUris.remove(uri.toString())
                    getSharedPreferences("dark_music_player", MODE_PRIVATE).edit()
                        .putStringSet("favorites", favoriteUris.toSet()).apply()
                    renderLibraryPage(); true
                }
            menu.show()
    }

    private fun readTrackArtist(uri: Uri): String {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotEmpty() } ?: "Sin artista"
        } catch (_: Exception) {
            "Sin artista"
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun animateLongTitleVertically() {
        titleScrollAnimator?.cancel()
        nowPlaying.translationY = 0f
        titleViewport.post {
            nowPlaying.measure(
                View.MeasureSpec.makeMeasureSpec(titleViewport.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val contentHeight = nowPlaying.measuredHeight
            nowPlaying.layout(0, 0, titleViewport.width, contentHeight)
            val overflow = contentHeight - titleViewport.height
            if (overflow > dp(4)) {
                titleScrollAnimator = ValueAnimator.ofFloat(0f, -overflow.toFloat()).apply {
                    duration = (2200L + overflow * 8L).coerceAtMost(5200L)
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { animator ->
                        nowPlaying.translationY = animator.animatedValue as Float
                    }
                    start()
                }
            }
        }
    }

    private fun playTrack(uri: Uri, name: String, keepFolderQueue: Boolean = false) {
        if (!keepFolderQueue) { folderPlaybackTracks = emptyList(); folderPlaybackIndex = -1 }
        // Cada solicitud invalida los callbacks de pistas anteriores. Esto evita que
        // un MP3 que termina/carga tarde cambie la cola al avanzar rápidamente.
        val requestId = ++playbackGeneration
        try {
            mediaPlayer?.let { old -> runCatching { old.setOnCompletionListener(null); old.release() } }
            val nextPlayer = MediaPlayer()
            mediaPlayer = nextPlayer
            nextPlayer.setDataSource(this@MainActivity, uri)
            nextPlayer.setOnPreparedListener { player ->
                if (requestId != playbackGeneration || mediaPlayer !== player) {
                    runCatching { player.release() }
                    return@setOnPreparedListener
                }
                playerReady = true
                player.start()
                attachEqualizer(player.audioSessionId)
                attachAudioVisualizer(player.audioSessionId)
                currentTrackName = name
                currentTrackUri = uri
                nowPlaying.text = name
                animateLongTitleVertically()
                refreshActionIcons()
                artistLabel.text = readTrackArtist(uri)
                updateMediaNotification()
                playPauseButton.setImageResource(R.drawable.ic_pause); playPauseButton.contentDescription = "Pausar"
                durationLabel.text = formatTime(player.duration)
                updateSeekBar()
                loadTrackArtwork(uri)
                showTab(1)
            }
            nextPlayer.setOnCompletionListener { completedPlayer ->
                if (requestId != playbackGeneration || mediaPlayer !== completedPlayer) return@setOnCompletionListener
                seekBar.progress = 0
                if (repeatMode == 2) {
                    completedPlayer.seekTo(0); completedPlayer.start(); updateSeekBar()
                } else if (folderPlaybackTracks.isNotEmpty() || playbackQueue.isNotEmpty() || repeatMode == 1 || shuffleEnabled) {
                    playAdjacentTrack(1)
                } else {
                    playPauseButton.setImageResource(R.drawable.ic_play); playPauseButton.contentDescription = "Reproducir"
                }
            }
            nextPlayer.setOnErrorListener { failedPlayer, _, _ ->
                if (requestId == playbackGeneration && mediaPlayer === failedPlayer) {
                    nowPlaying.text = "No se pudo reproducir este MP3."
                    playPauseButton.setImageResource(R.drawable.ic_play)
                    playPauseButton.contentDescription = "Reproducir"
                }
                true
            }
            playerReady = false
            nowPlaying.text = "Cargando: $name"
            animateLongTitleVertically()
            nextPlayer.prepareAsync()
        } catch (e: Exception) {
            nowPlaying.text = "Error al abrir MP3: ${e.message ?: "desconocido"}"
        }
    }

    private fun actionIcon(iconRes: Int, description: String, action: (View) -> Unit): ImageView =
        ImageView(this).apply {
            setImageResource(iconRes)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.LTGRAY)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = description; isClickable = true; isFocusable = true
            setOnClickListener { animatePlayerButton(it); action(it) }
        }

    private fun animatePlayerButton(view: View) {
        val originalBackground = view.background
        val glow = GradientDrawable().apply {
            setColor(Color.argb(115, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            setStroke(dp(1), Color.argb(210, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            cornerRadius = dp(9).toFloat()
        }
        view.background = glow
        view.animate().cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.animate().scaleX(1.07f).scaleY(1.07f).setDuration(90)
            .withEndAction {
                view.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
            }.start()
        ValueAnimator.ofInt(230, 0).apply {
            duration = 520
            addUpdateListener { animator ->
                glow.alpha = animator.animatedValue as Int
                view.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (view.background === glow) view.background = originalBackground
                }
            })
            start()
        }
    }

    private fun toggleLibraryVisibility() {
        libraryVisible = !libraryVisible
        libraryContainer.visibility = if (libraryVisible) View.VISIBLE else View.GONE
        libraryToggleButton.text = if (libraryVisible) "-" else "+"
        libraryToggleButton.contentDescription =
            if (libraryVisible) "Ocultar lista de Mi música" else "Mostrar lista de Mi música"
    }

    private fun refreshActionIcons() {
        if (!::favoriteButton.isInitialized) return
        val isFavorite = currentTrackUri?.toString()?.let { favoriteUris.contains(it) } == true
        favoriteButton.setImageResource(if (isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite)
        favoriteButton.imageTintList = android.content.res.ColorStateList.valueOf(if (isFavorite) accentColor else Color.LTGRAY)
        favoriteButton.contentDescription = if (isFavorite) "Quitar de favoritos" else "Añadir a favoritos"
        repeatButton.setImageResource(if (repeatMode == 2) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeatButton.imageTintList = android.content.res.ColorStateList.valueOf(if (repeatMode == 0) Color.LTGRAY else accentColor)
        repeatButton.contentDescription = when (repeatMode) { 1 -> "Repetir lista"; 2 -> "Repetir canción"; else -> "Repetición desactivada" }
        shuffleButton.imageTintList = android.content.res.ColorStateList.valueOf(if (shuffleEnabled) accentColor else Color.LTGRAY)
        shuffleButton.contentDescription = if (shuffleEnabled) "Reproducción aleatoria activada" else "Reproducción aleatoria desactivada"
    }

    private fun toggleFavorite() {
        val uri = currentTrackUri ?: run { toast("Primero selecciona una canción."); return }
        val key = uri.toString()
        if (!favoriteUris.add(key)) favoriteUris.remove(key)
        getSharedPreferences("dark_music_player", MODE_PRIVATE).edit()
            .putStringSet("favorites", favoriteUris.toSet()).apply()
        refreshActionIcons()
        toast(if (favoriteUris.contains(key)) "Añadida a favoritos." else "Quitada de favoritos.")
    }

    private fun showTrackInfo() {
        val uri = currentTrackUri ?: run { toast("No hay ninguna canción seleccionada."); return }
        val retriever = MediaMetadataRetriever()
        val details = StringBuilder("Título: $currentTrackName")
        try {
            retriever.setDataSource(this, uri)
            details.append("\nArtista: ").append(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Desconocido")
            details.append("\nÁlbum: ").append(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "Desconocido")
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (duration != null) details.append("\nDuración: ").append(formatTime(duration.toInt()))
        } catch (_: Exception) {
            details.append("\nNo se pudo leer toda la información del archivo.")
        } finally { try { retriever.release() } catch (_: Exception) {} }
        android.app.AlertDialog.Builder(this).setTitle("Información de la canción")
            .setMessage(details.toString()).setPositiveButton("Cerrar", null).show()
    }

    private fun addCurrentToQueue() {
        val uri = currentTrackUri ?: run { toast("Primero selecciona una canción."); return }
        if (playbackQueue.any { it.first == uri }) { toast("La canción ya está en la cola."); return }
        playbackQueue.add(uri to currentTrackName)
        toast("Añadida a la cola (${playbackQueue.size}).")
    }

    private val accentColor: Int
        get() = settingsPrefs.getInt("interface_accent", Color.rgb(235, 45, 105))

    private fun showInterfaceColorPicker() {
        val initialHsv = FloatArray(3)
        Color.colorToHSV(accentColor, initialHsv)
        var hue = initialHsv[0]
        val preview = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.HSVToColor(floatArrayOf(hue, 0.82f, 0.95f)))
                cornerRadius = dp(18).toFloat()
            }
        }
        val hueBar = SeekBar(this).apply {
            max = 359
            progress = hue.toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
            thumbTintList = android.content.res.ColorStateList.valueOf(accentColor)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    hue = value.toFloat()
                    preview.background = GradientDrawable().apply {
                        setColor(Color.HSVToColor(floatArrayOf(hue, 0.82f, 0.95f)))
                        cornerRadius = dp(18).toFloat()
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(8))
            addView(TextView(this@MainActivity).apply {
                text = "Elige un color para toda la interfaz"
                setTextColor(Color.WHITE); textSize = 14f
            })
            addView(preview, LinearLayout.LayoutParams(-1, dp(74)).apply {
                topMargin = dp(16); bottomMargin = dp(12)
            })
            addView(hueBar)
            addView(TextView(this@MainActivity).apply {
                text = "Desliza para elegir el tono"
                setTextColor(Color.LTGRAY); textSize = 12f
            })
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Color de interfaz")
            .setView(panel)
            .setNegativeButton("RANDOM", null)
            .setPositiveButton("ACEPTAR", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                hue = (0..359).random().toFloat()
                hueBar.progress = hue.toInt()
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosen = Color.HSVToColor(floatArrayOf(hue, 0.82f, 0.95f))
                settingsPrefs.edit().putInt("interface_accent", chosen).apply()
                dialog.dismiss()
                recreate()
            }
        }
        dialog.show()
    }

    private fun showPlayerOptions(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add("Ecualizador").setOnMenuItemClickListener { showEqualizerPanel(); true }
        menu.menu.add("Temporizador para dormir").setOnMenuItemClickListener { showSleepTimerDialog(); true }
        menu.menu.add("Escanear biblioteca").setOnMenuItemClickListener { refreshLibrary(); toast("Biblioteca actualizada."); true }
        menu.menu.add("Ajustes").setOnMenuItemClickListener { showPlayerSettings(); true }
        menu.menu.add("Color de interfaz").setOnMenuItemClickListener { showInterfaceColorPicker(); true }
        menu.menu.add("Ayuda e información").setOnMenuItemClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("DARK MUSIC")
                .setMessage("Reproductor y descargador de música.\n\nUsa el ecualizador para ajustar el sonido, el temporizador para detener la reproducción automáticamente y Escanear para actualizar tus carpetas.")
                .setPositiveButton("Entendido", null).show()
            true
        }
        menu.menu.add("Cerrar aplicación").setOnMenuItemClickListener {
            finish()
            true
        }
        menu.show()
    }

    private fun showSleepTimerDialog() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            hint = "Minutos"
            setText("30")
            setSelection(text.length)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "La música se pausará al terminar el tiempo."
                setTextColor(Color.LTGRAY); textSize = 14f
            })
            addView(input, LinearLayout.LayoutParams(-1, dp(52)))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Temporizador para dormir")
            .setView(content)
            .setPositiveButton("Iniciar") { _, _ ->
                val minutes = input.text.toString().toIntOrNull()
                if (minutes == null || minutes !in 1..720) {
                    toast("Introduce entre 1 y 720 minutos.")
                } else {
                    sleepTimerTask?.let { settingsHandler.removeCallbacks(it) }
                    sleepTimerTask = Runnable {
                        mediaPlayer?.let { player ->
                            if (player.isPlaying) player.pause()
                            if (::playPauseButton.isInitialized) {
                                playPauseButton.setImageResource(R.drawable.ic_play)
                                playPauseButton.contentDescription = "Reproducir"
                            }
                            updateMediaNotification()
                        }
                        toast("Temporizador terminado. Música pausada.")
                        sleepTimerTask = null
                    }
                    settingsHandler.postDelayed(sleepTimerTask!!, minutes * 60_000L)
                    toast("Temporizador activado: $minutes min.")
                }
            }
            .setNeutralButton("Cancelar temporizador") { _, _ ->
                sleepTimerTask?.let { settingsHandler.removeCallbacks(it) }
                sleepTimerTask = null
                toast("Temporizador cancelado.")
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun showPlayerSettings() {
        val keepScreen = android.widget.CheckBox(this).apply {
            text = "Mantener pantalla encendida durante la reproducción"
            setTextColor(Color.WHITE)
            isChecked = settingsPrefs.getBoolean("keep_screen_on", false)
        }
        val themeLabels = arrayOf(
            "Color de carátula (sin movimiento)",
            "Olas animadas",
            "Gota central expansiva",
            "Aurora boreal",
            "Nebulosa cósmica"
        )
        val themeGroup = android.widget.RadioGroup(this).apply {
            orientation = android.widget.RadioGroup.VERTICAL
        }
        val selectedTheme = settingsPrefs.getInt("visual_theme", 0).coerceIn(0, 4)
        themeLabels.forEachIndexed { index, label ->
            val option = android.widget.RadioButton(this).apply {
                id = android.view.View.generateViewId()
                text = label
                tag = index
                setTextColor(Color.WHITE)
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setPadding(dp(4), dp(5), dp(4), dp(5))
            }
            themeGroup.addView(option)
            if (index == selectedTheme) themeGroup.check(option.id)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "Tema visual del reproductor"
                textSize = 14f
                setTextColor(Color.LTGRAY)
                setPadding(0, 0, 0, dp(4))
            })
            addView(themeGroup)
            addView(keepScreen)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Ajustes del reproductor")
            .setView(content)
            .setPositiveButton("Guardar") { _, _ ->
                val checked = themeGroup.findViewById<android.widget.RadioButton>(themeGroup.checkedRadioButtonId)
                val theme = (checked?.tag as? Int) ?: selectedTheme
                settingsPrefs.edit()
                    .putBoolean("keep_screen_on", keepScreen.isChecked)
                    .putInt("visual_theme", theme)
                    .apply()
                if (keepScreen.isChecked) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                waveBackground?.setTheme(theme)
                toast("Tema visual actualizado.")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showMoreOptions(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add("Ver cola (${playbackQueue.size})").setOnMenuItemClickListener {
            val message = if (playbackQueue.isEmpty()) "La cola está vacía."
                else playbackQueue.mapIndexed { index, track -> "${index + 1}. ${track.second}" }.joinToString("\n")
            android.app.AlertDialog.Builder(this).setTitle("Cola de reproducción")
                .setMessage(message).setPositiveButton("Cerrar", null)
                .setNeutralButton("Vaciar cola") { _, _ -> playbackQueue.clear(); toast("Cola vaciada.") }.show()
            true
        }
        menu.menu.add("Ver favoritos").setOnMenuItemClickListener {
            val message = if (favoriteUris.isEmpty()) "Todavía no tienes favoritos."
                else favoriteUris.mapIndexed { index, key -> "${index + 1}. ${libraryNameForUri(key)}" }.joinToString("\n")
            android.app.AlertDialog.Builder(this).setTitle("Mis favoritos").setMessage(message)
                .setPositiveButton("Cerrar", null).show()
            true
        }
        menu.menu.add("Vaciar cola").setOnMenuItemClickListener {
            playbackQueue.clear(); toast("Cola vaciada."); true
        }
        menu.show()
    }

    private fun libraryNameForUri(uriText: String): String = runCatching {
        contentResolver.query(Uri.parse(uriText), arrayOf(MediaStore.Audio.Media.TITLE), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) ?: "Canción" else "Canción"
        } ?: "Canción"
    }.getOrDefault("Canción")

    private fun cycleRepeatMode() {
        repeatMode = (repeatMode + 1) % 3
        refreshActionIcons()
        toast(when (repeatMode) { 1 -> "Repetir lista activado."; 2 -> "Repetir canción activado."; else -> "Repetición desactivada." })
    }

    private fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        refreshActionIcons()
        toast(if (shuffleEnabled) "Reproducción aleatoria activada." else "Reproducción aleatoria desactivada.")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun formatTime(ms: Int): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        return String.format(java.util.Locale.getDefault(), "%d:%02d", total / 60, total % 60)
    }

    private fun loadTrackArtwork(uri: Uri) {
        Thread {
            try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(this, uri)
                val bytes = retriever.embeddedPicture
                retriever.release()
                if (bytes != null) {
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bitmap != null) runOnUiThread {
                        albumArt.setImageBitmap(bitmap)
                        applyCoverColors(bitmap)
                    }
                } else runOnUiThread {
                    albumArt.setImageResource(android.R.drawable.ic_media_play)
                    waveBackground?.setPalette(Color.rgb(35, 40, 48), Color.rgb(9, 11, 15))
                }
            } catch (_: Exception) {
                runOnUiThread { albumArt.setImageResource(android.R.drawable.ic_media_play) }
            }
        }.start()
    }

    private fun togglePlayback() {
        val player = mediaPlayer
        if (player == null) { nowPlaying.text = "Elige una canción de MI MÚSICA."; return }
        if (player.isPlaying) { player.pause(); playPauseButton.setImageResource(R.drawable.ic_play); playPauseButton.contentDescription = "Reproducir" }
        else { player.start(); playPauseButton.setImageResource(R.drawable.ic_pause); playPauseButton.contentDescription = "Pausar"; updateSeekBar() }
        updateMediaNotification()
    }

    private fun updateSeekBar() {
        val player = mediaPlayer ?: return
        if (player.isPlaying) {
            if (player.duration > 0) seekBar.progress = player.currentPosition * 1000 / player.duration
            playerHandler.postDelayed({ updateSeekBar() }, 500)
        }
    }

    private fun playAdjacentTrack(direction: Int) {
        if (folderPlaybackTracks.isNotEmpty()) {
            val size = folderPlaybackTracks.size
            val next = if (shuffleEnabled && size > 1) {
                folderPlaybackTracks.indices.filter { it != folderPlaybackIndex }.random()
            } else {
                val candidate = folderPlaybackIndex + direction
                if (candidate !in folderPlaybackTracks.indices) {
                    if (repeatMode == 1) (candidate + size) % size
                    else {
                        if (direction > 0) {
                            folderPlaybackTracks = emptyList()
                            folderPlaybackIndex = -1
                            playPauseButton.setImageResource(R.drawable.ic_play)
                            return
                        } else 0
                    }
                } else candidate
            }
            folderPlaybackIndex = next
            playTrack(folderPlaybackTracks[next].first, folderPlaybackTracks[next].second, keepFolderQueue = true)
            return
        }
        val tracks = libraryTracks.toList()
        if (tracks.isEmpty()) return
        if (direction > 0 && playbackQueue.isNotEmpty()) {
            val queued = playbackQueue.removeAt(0)
            playTrack(queued.first, queued.second)
            return
        }
        val current = tracks.indexOfFirst { it.first == currentTrackUri }
        val next = if (shuffleEnabled && tracks.size > 1) {
            tracks.indices.filter { it != current }.random()
        } else {
            val candidate = if (current < 0) 0 else current + direction
            if (candidate !in tracks.indices) {
                if (repeatMode == 1) (candidate + tracks.size) % tracks.size
                else { if (direction > 0) { playPauseButton.setImageResource(R.drawable.ic_play); return } else 0 }
            } else candidate
        }
        playTrack(tracks[next].first, tracks[next].second)
    }

    override fun onBackPressed() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressedAt <= 2000L) {
            lastBackPressedAt = 0L
            finish()
            return
        }
        lastBackPressedAt = now
        if (currentTabIndex > 0) {
            showTab(currentTabIndex - 1)
        } else {
            toast("Pulsa atrás otra vez para cerrar DARK MUSIC.")
        }
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                swipeDownX = event.x
                swipeDownY = event.y
                swipeStartedInLibraryCarousel = false
                if (currentTabIndex == 3) libraryCarouselView?.let { carousel ->
                    val location = IntArray(2)
                    carousel.getLocationOnScreen(location)
                    swipeStartedInLibraryCarousel = event.rawX >= location[0] && event.rawX <= location[0] + carousel.width &&
                        event.rawY >= location[1] && event.rawY <= location[1] + carousel.height
                }
            }
            android.view.MotionEvent.ACTION_UP -> {
                val dx = event.x - swipeDownX
                val dy = event.y - swipeDownY
                val contentHeight = window.decorView.height - dp(58)
                val horizontalSwipe = kotlin.math.abs(dx) > dp(72) &&
                    kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.25f &&
                    swipeDownY < contentHeight
                if (horizontalSwipe && !swipeStartedInLibraryCarousel) {
                    if (dx < 0) showTab((currentTabIndex + 1).coerceAtMost(4))
                    else showTab((currentTabIndex - 1).coerceAtLeast(0))
                    return true
                }
                swipeStartedInLibraryCarousel = false
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShare(intent)
        when (intent.action) {
            ACTION_MEDIA_PLAY -> if (mediaPlayer?.isPlaying != true) togglePlayback()
            ACTION_MEDIA_PAUSE -> if (mediaPlayer?.isPlaying == true) togglePlayback()
            ACTION_MEDIA_NEXT -> playAdjacentTrack(1)
            ACTION_MEDIA_PREVIOUS -> playAdjacentTrack(-1)
        }
    }

    override fun onDestroy() {
        playerHandler.removeCallbacksAndMessages(null)
        sleepTimerTask?.let { settingsHandler.removeCallbacks(it) }
        sleepTimerTask = null
        equalizer?.release()
        equalizer = null
        mediaSession?.release()
        mediaSession = null
        activeMediaSession = null
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(notificationId)
        titleScrollAnimator?.cancel()
        releaseAudioVisualizer()
        explorerSpeedReset = null
        explorerPulseAnimator?.cancel()
        videoMetaExecutor.shutdownNow()
        explorerPulseAnimator = null
        waveBackground?.stop()
        waveBackground = null
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }

    private fun publishDownloadedFile(source: File, displayName: String, mimeType: String, destinationUri: String?, isVideo: Boolean) {
        if (!destinationUri.isNullOrBlank()) {
            val tree = Uri.parse(destinationUri)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val created = DocumentsContract.createDocument(contentResolver, parent, mimeType, displayName)
                ?: error("No se pudo crear el archivo en la carpeta elegida.")
            try {
                contentResolver.openOutputStream(created, "w")?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: error("No se pudo escribir en la carpeta elegida.")
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(contentResolver, created) }
                throw e
            }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relative = if (isVideo) Environment.DIRECTORY_MOVIES + "/DARK MUSIC" else Environment.DIRECTORY_MUSIC + "/DARK MUSIC"
            val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values) ?: error("Android no permitió crear el archivo en $relative.")
            try {
                contentResolver.openOutputStream(uri)?.use { output -> source.inputStream().use { input -> input.copyTo(output) } }
                    ?: error("No se pudo escribir el archivo.")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null); throw e
            }
        } else {
            val base = Environment.getExternalStoragePublicDirectory(if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC)
            val folder = File(base, "DARK MUSIC")
            if (!folder.exists() && !folder.mkdirs()) error("No se pudo crear la carpeta DARK MUSIC.")
            source.copyTo(File(folder, displayName), overwrite = true)
        }
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}

class MediaNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controls = MainActivity.activeMediaSession?.controller?.transportControls ?: return
        when (intent.action) {
            "com.darkmusic.downloader.MEDIA_PLAY" -> controls.play()
            "com.darkmusic.downloader.MEDIA_PAUSE" -> controls.pause()
            "com.darkmusic.downloader.MEDIA_NEXT" -> controls.skipToNext()
            "com.darkmusic.downloader.MEDIA_PREVIOUS" -> controls.skipToPrevious()
        }
    }
}
