package com.example.widgetmusique

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

object AppNameResolver {
    fun resolve(context: Context, packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Lecteur multimédia"
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        } catch (e: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}

class MusicListenerService : NotificationListenerService() {

    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null

    private val sessionListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateActiveController(controllers)
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            saveAndRefresh()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            saveAndRefresh()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, MusicListenerService::class.java)
        try {
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionListener, component)
            updateActiveController(mediaSessionManager?.getActiveSessions(component))
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    private fun updateActiveController(controllers: List<MediaController>?) {
        activeController?.unregisterCallback(controllerCallback)
        activeController = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull()

        activeController?.registerCallback(controllerCallback)
        saveAndRefresh()
    }

    private fun saveAndRefresh() {
        val prefs = getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)
        val controller = activeController

        if (controller != null) {
            val metadata = controller.metadata
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
            val pkg = controller.packageName
            val appLabel = AppNameResolver.resolve(this, pkg)

            prefs.edit().apply {
                if (!title.isNullOrBlank()) putString("last_title", title)
                if (!artist.isNullOrBlank()) putString("last_artist", artist)
                if (!pkg.isNullOrBlank()) {
                    putString("last_package", pkg)
                    putString("last_app_name", appLabel)
                }
                putBoolean("is_playing", isPlaying)
                apply()
            }
        } else {
            prefs.edit().putBoolean("is_playing", false).apply()
        }

        MusicWidgetProvider.updateAllWidgets(this)
    }

    override fun onDestroy() {
        activeController?.unregisterCallback(controllerCallback)
        mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionListener)
        super.onDestroy()
    }
}

class MusicWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_PREV = "com.example.widgetmusique.ACTION_PREV"
        const val ACTION_PLAY_PAUSE = "com.example.widgetmusique.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.widgetmusique.ACTION_NEXT"
        const val ACTION_OPEN_APP = "com.example.widgetmusique.ACTION_OPEN_APP"

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MusicWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val prefs = context.getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)
            val title = prefs.getString("last_title", "Aucune lecture") ?: "Aucune lecture"
            val artist = prefs.getString("last_artist", "Appuyez pour lancer") ?: "Appuyez pour lancer"
            val savedPkg = prefs.getString("last_package", null)
            val appName = prefs.getString("last_app_name", null)
                ?: AppNameResolver.resolve(context, savedPkg)
            val isPlaying = prefs.getBoolean("is_playing", false)

            val showPrev = prefs.getBoolean("show_prev", true)
            val showNext = prefs.getBoolean("show_next", true)
            val showAppName = prefs.getBoolean("show_app_name", true)
            val btnSizeDp = prefs.getInt("btn_size_dp", 42)
            val fontSizeSp = prefs.getInt("font_size_sp", 15).toFloat()

            val btnColor = prefs.getInt("btn_color", Color.WHITE)
            val titleColor = prefs.getInt("title_color", Color.WHITE)
            val artistColor = prefs.getInt("artist_color", Color.parseColor("#E0E0E0"))
            val appColor = prefs.getInt("app_color", Color.parseColor("#B0B0B0"))

            val bgColor = prefs.getInt("bg_color", Color.BLACK)
            val bgOpacityPct = prefs.getInt("bg_opacity_pct", 0)
            val bgAlpha = ((bgOpacityPct.coerceIn(0, 100) * 255) / 100)

            val density = context.resources.displayMetrics.density
            val btnSizePx = (btnSizeDp * density).toInt()
            val playSizePx = ((btnSizeDp + 4) * density).toInt()

            val views = RemoteViews(context.packageName, R.layout.widget_music).apply {
                setInt(R.id.iv_background, "setColorFilter", bgColor)
                setInt(R.id.iv_background, "setImageAlpha", bgAlpha)

                setTextViewText(R.id.tv_app_name, appName)
                setTextColor(R.id.tv_app_name, appColor)
                setTextViewTextSize(R.id.tv_app_name, TypedValue.COMPLEX_UNIT_SP, (fontSizeSp - 4f).coerceAtLeast(9f))
                setViewVisibility(R.id.tv_app_name, if (showAppName) View.VISIBLE else View.GONE)

                setTextViewText(R.id.tv_title, title)
                setTextColor(R.id.tv_title, titleColor)
                setTextViewTextSize(R.id.tv_title, TypedValue.COMPLEX_UNIT_SP, fontSizeSp)

                setTextViewText(R.id.tv_artist, artist)
                setTextColor(R.id.tv_artist, artistColor)
                setTextViewTextSize(R.id.tv_artist, TypedValue.COMPLEX_UNIT_SP, (fontSizeSp - 2f).coerceAtLeast(10f))

                setImageViewResource(
                    R.id.btn_play_pause,
                    if (isPlaying) R.drawable.ic_pause_hd else R.drawable.ic_play_hd
                )

                setInt(R.id.btn_prev, "setColorFilter", btnColor)
                setInt(R.id.btn_play_pause, "setColorFilter", btnColor)
                setInt(R.id.btn_next, "setColorFilter", btnColor)

                setViewVisibility(R.id.btn_prev, if (showPrev) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.btn_next, if (showNext) View.VISIBLE else View.GONE)

                setInt(R.id.btn_prev, "setMinimumWidth", btnSizePx)
                setInt(R.id.btn_prev, "setMinimumHeight", btnSizePx)
                setInt(R.id.btn_play_pause, "setMinimumWidth", playSizePx)
                setInt(R.id.btn_play_pause, "setMinimumHeight", playSizePx)
                setInt(R.id.btn_next, "setMinimumWidth", btnSizePx)
                setInt(R.id.btn_next, "setMinimumHeight", btnSizePx)

                setOnClickPendingIntent(R.id.btn_prev, getPendingIntent(context, ACTION_PREV, 1))
                setOnClickPendingIntent(R.id.btn_play_pause, getPendingIntent(context, ACTION_PLAY_PAUSE, 2))
                setOnClickPendingIntent(R.id.btn_next, getPendingIntent(context, ACTION_NEXT, 3))
                setOnClickPendingIntent(R.id.text_container, getPendingIntent(context, ACTION_OPEN_APP, 4))
            }

            manager.updateAppWidget(widgetId, views)
        }

        private fun getPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MusicWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in listOf(ACTION_PREV, ACTION_PLAY_PAUSE, ACTION_NEXT, ACTION_OPEN_APP)) return

        val prefs = context.getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)

        if (action == ACTION_OPEN_APP) {
            val pkg = prefs.getString("last_package", null)
            val launchIntent = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
            }
            return
        }

        val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(context, MusicListenerService::class.java)

        try {
            val controllers = sessionManager.getActiveSessions(component)
            val controller = controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: controllers.firstOrNull()

            if (controller != null) {
                when (action) {
                    ACTION_PREV -> controller.transportControls.skipToPrevious()
                    ACTION_NEXT -> controller.transportControls.skipToNext()
                    ACTION_PLAY_PAUSE -> {
                        if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                            controller.transportControls.pause()
                        } else {
                            controller.transportControls.play()
                        }
                    }
                }
            } else if (action == ACTION_PLAY_PAUSE) {
                val pkg = prefs.getString("last_package", null)
                val keyDown = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
                val keyUp = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
                context.sendBroadcast(keyDown)
                context.sendBroadcast(keyUp)
            }
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }
}

class MainActivity : AppCompatActivity() {

    private val colorPalette = listOf(
        "Blanc" to Color.WHITE,
        "Noir" to Color.BLACK,
        "Gris clair" to Color.parseColor("#CCCCCC"),
        "Cyan" to Color.parseColor("#00E5FF"),
        "Vert" to Color.parseColor("#1DB954"),
        "Rouge" to Color.parseColor("#FF5252"),
        "Jaune" to Color.parseColor("#FFD740"),
        "Violet" to Color.parseColor("#B388FF")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 44, 44, 60)
        }

        val permTitle = TextView(this).apply {
            text = "1. Autorisation système"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 8)
        }

        val permHint = TextView(this).apply {
            text = "Activez l'accès aux notifications pour détecter la musique et le nom du lecteur (Spotify, VLC, YouTube, Samsung Music, Pulsar...)."
            textSize = 13.5f
            setPadding(0, 0, 0, 12)
        }

        val btnPerm = Button(this).apply {
            text = "Ouvrir les réglages d'accès aux notifications"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        val displayTitle = TextView(this).apply {
            text = "2. Affichage et Boutons"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 36, 0, 12)
        }

        val cbAppName = CheckBox(this).apply {
            text = "Afficher le nom de l'application multimédia"
            isChecked = prefs.getBoolean("show_app_name", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_app_name", checked).apply()
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
            }
        }

        val cbPrev = CheckBox(this).apply {
            text = "Afficher le bouton Précédent"
            isChecked = prefs.getBoolean("show_prev", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_prev", checked).apply()
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
            }
        }

        val cbNext = CheckBox(this).apply {
            text = "Afficher le bouton Suivant"
            isChecked = prefs.getBoolean("show_next", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_next", checked).apply()
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
            }
        }

        val currentBtnSize = prefs.getInt("btn_size_dp", 42)
        val labelBtnSize = TextView(this).apply {
            text = "Taille des boutons : ${currentBtnSize}dp"
            setPadding(0, 16, 0, 4)
        }
        val seekBtnSize = SeekBar(this).apply {
            max = 40
            progress = (currentBtnSize - 28).coerceIn(0, 40)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 28
                    labelBtnSize.text = "Taille des boutons : ${value}dp"
                    prefs.edit().putInt("btn_size_dp", value).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val currentFontSize = prefs.getInt("font_size_sp", 15)
        val labelFontSize = TextView(this).apply {
            text = "Taille de la police : ${currentFontSize}sp"
            setPadding(0, 16, 0, 4)
        }
        val seekFontSize = SeekBar(this).apply {
            max = 12
            progress = (currentFontSize - 11).coerceIn(0, 12)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 11
                    labelFontSize.text = "Taille de la police : ${value}sp"
                    prefs.edit().putInt("font_size_sp", value).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val bgTitle = TextView(this).apply {
            text = "3. Fond et Transparence"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 36, 0, 12)
        }

        val currentOpacity = prefs.getInt("bg_opacity_pct", 0)
        val labelOpacity = TextView(this).apply {
            text = "Opacité du fond : ${currentOpacity}% (0% = transparent)"
            setPadding(0, 8, 0, 4)
        }
        val seekOpacity = SeekBar(this).apply {
            max = 100
            progress = currentOpacity.coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    labelOpacity.text = "Opacité du fond : ${progress}% (0% = transparent)"
                    prefs.edit().putInt("bg_opacity_pct", progress).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val colorsTitle = TextView(this).apply {
            text = "4. Couleurs des éléments"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 36, 0, 8)
        }

        root.addView(permTitle)
        root.addView(permHint)
        root.addView(btnPerm)
        root.addView(displayTitle)
        root.addView(cbAppName)
        root.addView(cbPrev)
        root.addView(cbNext)
        root.addView(labelBtnSize)
        root.addView(seekBtnSize)
        root.addView(labelFontSize)
        root.addView(seekFontSize)
        root.addView(bgTitle)
        root.addView(labelOpacity)
        root.addView(seekOpacity)
        root.addView(createColorPickerRow("Couleur du fond :", "bg_color", prefs))
        root.addView(colorsTitle)
        root.addView(createColorPickerRow("Couleur des boutons :", "btn_color", prefs))
        root.addView(createColorPickerRow("Couleur du nom de l'appli :", "app_color", prefs))
        root.addView(createColorPickerRow("Couleur du titre :", "title_color", prefs))
        root.addView(createColorPickerRow("Couleur de l'artiste :", "artist_color", prefs))

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun createColorPickerRow(label: String, prefKey: String, prefs: android.content.SharedPreferences): LinearLayout {
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 12, 0, 8)
        }
        val tv = TextView(this).apply {
            text = label
            setPadding(0, 0, 0, 6)
        }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        colorPalette.forEachIndexed { index, (name, colorVal) ->
            val btn = Button(this).apply {
                text = name
                textSize = 11f
                setPadding(8, 4, 8, 4)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = 6
                }
                setOnClickListener {
                    prefs.edit().putInt(prefKey, colorVal).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
            }
            if (index < 4) row1.addView(btn) else row2.addView(btn)
        }

        section.addView(tv)
        section.addView(row1)
        section.addView(row2)
        return section
    }
}
