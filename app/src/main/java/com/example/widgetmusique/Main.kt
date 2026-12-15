package com.example.widgetmusique

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val colorPalette = listOf(
        "Blanc" to "#FFFFFF",
        "Noir" to "#000000",
        "Gris clair" to "#CCCCCC",
        "Bleu ciel" to "#4FC3F7",
        "Vert menthe" to "#81C784",
        "Rouge corail" to "#E57373",
        "Or / Jaune" to "#FFD54F",
        "Violet" to "#BA68C8"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 70, 50, 70)
        }

        // Section 1 : Permissions
        val headerPerm = TextView(this).apply {
            text = "1. Configuration système"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 12)
        }

        val info = TextView(this).apply {
            text = "Autorisez l'accès aux notifications pour détecter VLC, Samsung Music, Pulsar, YouTube, etc."
            textSize = 14f
            setPadding(0, 0, 0, 16)
        }

        val btnPerm = Button(this).apply {
            text = "Ouvrir les réglages d'accès"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        // Section 2 : Fond et Transparence
        val headerBg = TextView(this).apply {
            text = "2. Fond et transparence"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 44, 0, 12)
        }

        var selectedBgColor = prefs.getString("bg_color", "#000000") ?: "#000000"
        val bgColorLabel = TextView(this).apply {
            text = "Couleur du fond ($selectedBgColor) :"
            textSize = 15f
            setPadding(0, 8, 0, 8)
        }
        val bgColorRow = createColorPickerRow(colorPalette) { hex ->
            selectedBgColor = hex
            bgColorLabel.text = "Couleur du fond ($hex) :"
        }

        val currentAlpha = prefs.getInt("bg_alpha", 0) // 0% = transparent par défaut
        val bgAlphaLabel = TextView(this).apply {
            text = "Opacité du fond : ${currentAlpha}% (0% = invisible)"
            textSize = 15f
            setPadding(0, 20, 0, 8)
        }
        val seekBgAlpha = SeekBar(this).apply {
            max = 100
            progress = currentAlpha.coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    bgAlphaLabel.text = "Opacité du fond : ${p}% (0% = invisible)"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        // Section 3 : Boutons et Police
        val headerBtn = TextView(this).apply {
            text = "3. Boutons et taille de police"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 44, 0, 12)
        }

        val switchPrev = Switch(this).apply {
            text = "Afficher le bouton Précédent"
            isChecked = prefs.getBoolean("show_prev", true)
            setPadding(0, 10, 0, 10)
        }

        val switchNext = Switch(this).apply {
            text = "Afficher le bouton Suivant"
            isChecked = prefs.getBoolean("show_next", true)
            setPadding(0, 10, 0, 16)
        }

        val currentBtnSize = prefs.getInt("btn_size", 44)
        val sizeLabel = TextView(this).apply {
            text = "Taille des boutons : ${currentBtnSize}dp"
            textSize = 15f
        }
        val seekSize = SeekBar(this).apply {
            max = 40 // 28dp à 68dp
            progress = (currentBtnSize - 28).coerceIn(0, 40)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    sizeLabel.text = "Taille des boutons : ${p + 28}dp"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val currentFontSize = prefs.getInt("title_size", 16)
        val fontLabel = TextView(this).apply {
            text = "Taille de la police (Titre) : ${currentFontSize}sp"
            textSize = 15f
            setPadding(0, 16, 0, 0)
        }
        val seekFont = SeekBar(this).apply {
            max = 14 // 12sp à 26sp
            progress = (currentFontSize - 12).coerceIn(0, 14)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    fontLabel.text = "Taille de la police (Titre) : ${p + 12}sp"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        // Section 4 : Couleurs des éléments
        val headerColor = TextView(this).apply {
            text = "4. Couleurs des boutons et textes"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 44, 0, 12)
        }

        var selectedBtnColor = prefs.getString("btn_color", "#FFFFFF") ?: "#FFFFFF"
        var selectedTitleColor = prefs.getString("title_color", "#FFFFFF") ?: "#FFFFFF"
        var selectedArtistColor = prefs.getString("artist_color", "#E0E0E0") ?: "#E0E0E0"

        val btnColorTitle = TextView(this).apply {
            text = "Couleur des boutons ($selectedBtnColor) :"
            textSize = 15f
            setPadding(0, 8, 0, 8)
        }
        val btnColorRow = createColorPickerRow(colorPalette) { hex ->
            selectedBtnColor = hex
            btnColorTitle.text = "Couleur des boutons ($hex) :"
        }

        val titleColorLabel = TextView(this).apply {
            text = "Couleur du titre ($selectedTitleColor) :"
            textSize = 15f
            setPadding(0, 20, 0, 8)
        }
        val titleColorRow = createColorPickerRow(colorPalette) { hex ->
            selectedTitleColor = hex
            titleColorLabel.text = "Couleur du titre ($hex) :"
        }

        val artistColorLabel = TextView(this).apply {
            text = "Couleur de l'artiste ($selectedArtistColor) :"
            textSize = 15f
            setPadding(0, 20, 0, 8)
        }
        val artistColorRow = createColorPickerRow(colorPalette) { hex ->
            selectedArtistColor = hex
            artistColorLabel.text = "Couleur de l'artiste ($hex) :"
        }

        // Bouton Appliquer
        val btnSave = Button(this).apply {
            text = "Appliquer au widget"
            setPadding(0, 32, 0, 32)
            setOnClickListener {
                prefs.edit().apply {
                    putString("bg_color", selectedBgColor)
                    putInt("bg_alpha", seekBgAlpha.progress)
                    putBoolean("show_prev", switchPrev.isChecked)
                    putBoolean("show_next", switchNext.isChecked)
                    putInt("btn_size", seekSize.progress + 28)
                    putInt("title_size", seekFont.progress + 12)
                    putString("btn_color", selectedBtnColor)
                    putString("title_color", selectedTitleColor)
                    putString("artist_color", selectedArtistColor)
                    apply()
                }
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                Toast.makeText(this@MainActivity, "Widget mis à jour !", Toast.LENGTH_SHORT).show()
            }
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 40)
        }

        root.addView(headerPerm)
        root.addView(info)
        root.addView(btnPerm)
        root.addView(headerBg)
        root.addView(bgColorLabel)
        root.addView(bgColorRow)
        root.addView(bgAlphaLabel)
        root.addView(seekBgAlpha)
        root.addView(headerBtn)
        root.addView(switchPrev)
        root.addView(switchNext)
        root.addView(sizeLabel)
        root.addView(seekSize)
        root.addView(fontLabel)
        root.addView(seekFont)
        root.addView(headerColor)
        root.addView(btnColorTitle)
        root.addView(btnColorRow)
        root.addView(titleColorLabel)
        root.addView(titleColorRow)
        root.addView(artistColorLabel)
        root.addView(artistColorRow)
        root.addView(spacer)
        root.addView(btnSave)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun createColorPickerRow(
        palette: List<Pair<String, String>>,
        onSelect: (String) -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            for ((_, hex) in palette) {
                val swatch = Button(this@MainActivity).apply {
                    val sizePx = (36 * resources.displayMetrics.density).toInt()
                    layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                        setMargins(6, 0, 6, 0)
                    }
                    setBackgroundColor(Color.parseColor(hex))
                    setOnClickListener { onSelect(hex) }
                }
                addView(swatch)
            }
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

            prefs.edit().apply {
                if (!title.isNullOrBlank()) putString("last_title", title)
                if (!artist.isNullOrBlank()) putString("last_artist", artist)
                putString("last_package", controller.packageName)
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
            val isPlaying = prefs.getBoolean("is_playing", false)

            val showPrev = prefs.getBoolean("show_prev", true)
            val showNext = prefs.getBoolean("show_next", true)
            val btnSizeDp = prefs.getInt("btn_size", 44)
            val titleSizeSp = prefs.getInt("title_size", 16).toFloat()
            val artistSizeSp = (titleSizeSp - 2.5f).coerceAtLeast(10f)

            val density = context.resources.displayMetrics.density
            val btnSizePx = (btnSizeDp * density).toInt()
            val playSizePx = ((btnSizeDp + 4) * density).toInt()

            val btnColor = parseSafeColor(prefs.getString("btn_color", "#FFFFFF"), Color.WHITE)
            val titleColor = parseSafeColor(prefs.getString("title_color", "#FFFFFF"), Color.WHITE)
            val artistColor = parseSafeColor(prefs.getString("artist_color", "#E0E0E0"), Color.LTGRAY)

            val bgColor = parseSafeColor(prefs.getString("bg_color", "#000000"), Color.BLACK)
            val bgAlphaPercent = prefs.getInt("bg_alpha", 0).coerceIn(0, 100)
            val bgAlpha255 = (bgAlphaPercent * 255) / 100

            val views = RemoteViews(context.packageName, R.layout.widget_music).apply {
                // Gestion du fond coloré et de sa transparence
                if (bgAlphaPercent == 0) {
                    setViewVisibility(R.id.widget_bg_view, View.GONE)
                } else {
                    setViewVisibility(R.id.widget_bg_view, View.VISIBLE)
                    setInt(R.id.widget_bg_view, "setColorFilter", bgColor)
                    setInt(R.id.widget_bg_view, "setImageAlpha", bgAlpha255)
                }

                // Textes et tailles nettes
                setTextViewText(R.id.tv_title, title)
                setTextViewText(R.id.tv_artist, artist)
                setTextColor(R.id.tv_title, titleColor)
                setTextColor(R.id.tv_artist, artistColor)
                setTextViewTextSize(R.id.tv_title, TypedValue.COMPLEX_UNIT_SP, titleSizeSp)
                setTextViewTextSize(R.id.tv_artist, TypedValue.COMPLEX_UNIT_SP, artistSizeSp)

                // Icônes vectorielles HD sans flou de mise à l'échelle
                setImageViewResource(
                    R.id.btn_play_pause,
                    if (isPlaying) R.drawable.ic_pause_hd else R.drawable.ic_play_hd
                )

                setInt(R.id.btn_prev, "setColorFilter", btnColor)
                setInt(R.id.btn_play_pause, "setColorFilter", btnColor)
                setInt(R.id.btn_next, "setColorFilter", btnColor)

                setViewVisibility(R.id.btn_prev, if (showPrev) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.btn_next, if (showNext) View.VISIBLE else View.GONE)

                setViewLayoutWidth(R.id.btn_prev, btnSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                setViewLayoutHeight(R.id.btn_prev, btnSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                setViewLayoutWidth(R.id.btn_play_pause, playSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                setViewLayoutHeight(R.id.btn_play_pause, playSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                setViewLayoutWidth(R.id.btn_next, btnSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                setViewLayoutHeight(R.id.btn_next, btnSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)

                setOnClickPendingIntent(R.id.btn_prev, getPendingIntent(context, ACTION_PREV, 1))
                setOnClickPendingIntent(R.id.btn_play_pause, getPendingIntent(context, ACTION_PLAY_PAUSE, 2))
                setOnClickPendingIntent(R.id.btn_next, getPendingIntent(context, ACTION_NEXT, 3))
                setOnClickPendingIntent(R.id.text_container, getPendingIntent(context, ACTION_OPEN_APP, 4))
            }

            manager.updateAppWidget(widgetId, views)
        }

        private fun parseSafeColor(hex: String?, fallback: Int): Int {
            return try {
                Color.parseColor(hex)
            } catch (e: Exception) {
                fallback
            }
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
