package com.example.widgetmusique

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

object AllowedAppsStore {
    private const val PREFS = "MusicWidgetPrefs"
    private const val KEY_ALLOWED = "allowed_packages"
    private const val KEY_CONFIGURED = "allowed_packages_configured"

    val defaultBlocked = setOf(
        "com.twitter.android",
        "com.x.android"
    )

    fun isConfigured(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONFIGURED, false)
    }

    fun isAllowed(context: Context, packageName: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_CONFIGURED, false)) {
            return packageName !in defaultBlocked
        }
        val saved = prefs.getStringSet(KEY_ALLOWED, emptySet()) ?: emptySet()
        return packageName in saved
    }

    fun getSelectedPackages(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_ALLOWED, emptySet())?.toSet() ?: emptySet()
    }

    fun saveSelectedPackages(context: Context, packages: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CONFIGURED, true)
            .putStringSet(KEY_ALLOWED, packages.toSet())
            .apply()
    }
}

object SessionTracker {
    private val callbacks = mutableMapOf<MediaSession.Token, MediaController.Callback>()
    private val controllers = mutableMapOf<MediaSession.Token, MediaController>()
    private var lastFocusedToken: MediaSession.Token? = null

    private fun isPlayingState(state: Int?): Boolean {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
    }

    fun syncSessions(context: Context, list: List<MediaController>?) {
        val currentList = (list ?: emptyList()).filter {
            AllowedAppsStore.isAllowed(context, it.packageName)
        }
        val currentTokens = currentList.map { it.sessionToken }.toSet()

        val removedTokens = controllers.keys.filter { it !in currentTokens }
        for (token in removedTokens) {
            val cb = callbacks.remove(token)
            val ctrl = controllers.remove(token)
            if (cb != null && ctrl != null) {
                try {
                    ctrl.unregisterCallback(cb)
                } catch (_: Exception) {
                }
            }
            if (lastFocusedToken == token) {
                lastFocusedToken = null
            }
        }

        for (controller in currentList) {
            val token = controller.sessionToken
            if (!controllers.containsKey(token)) {
                controllers[token] = controller
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        if (isPlayingState(state?.state)) {
                            lastFocusedToken = token
                        }
                        evaluateAndSave(context)
                    }

                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        if (isPlayingState(controller.playbackState?.state)) {
                            lastFocusedToken = token
                        }
                        evaluateAndSave(context)
                    }

                    override fun onSessionDestroyed() {
                        callbacks.remove(token)
                        controllers.remove(token)
                        if (lastFocusedToken == token) {
                            lastFocusedToken = null
                        }
                        evaluateAndSave(context)
                    }
                }
                callbacks[token] = cb
                try {
                    controller.registerCallback(cb)
                } catch (_: Exception) {
                }
            }
        }

        val playingNow = currentList.firstOrNull { isPlayingState(it.playbackState?.state) }
        if (playingNow != null) {
            lastFocusedToken = playingNow.sessionToken
        }

        evaluateAndSave(context)
    }

    fun refreshFromSystem(context: Context) {
        try {
            val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(context, MusicListenerService::class.java)
            syncSessions(context, mgr.getActiveSessions(comp))
        } catch (_: Exception) {
            evaluateAndSave(context)
        }
    }

    fun getBestController(context: Context): MediaController? {
        if (controllers.isEmpty()) {
            try {
                val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val comp = ComponentName(context, MusicListenerService::class.java)
                val active = mgr.getActiveSessions(comp)
                if (active.isNotEmpty()) {
                    syncSessions(context, active)
                }
            } catch (_: Exception) {
            }
        }

        val list = controllers.values.filter {
            AllowedAppsStore.isAllowed(context, it.packageName)
        }
        if (list.isEmpty()) return null

        val playing = list.firstOrNull { isPlayingState(it.playbackState?.state) }
        if (playing != null) {
            lastFocusedToken = playing.sessionToken
            return playing
        }

        val focused = lastFocusedToken?.let { token ->
            controllers[token]?.takeIf { AllowedAppsStore.isAllowed(context, it.packageName) }
        }
        if (focused != null) return focused

        return null
    }

    fun evaluateAndSave(context: Context) {
        val prefs = context.getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)
        val best = getBestController(context)

        if (best != null) {
            val meta = best.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            val pkg = best.packageName
            val appName = resolveAppName(context, pkg)
            val isPlaying = isPlayingState(best.playbackState?.state)

            val prevPkg = prefs.getString("last_package", "")
            val pkgChanged = prevPkg != pkg

            prefs.edit().apply {
                putString("last_package", pkg)
                putString("last_app_name", appName)
                putBoolean("is_playing", isPlaying)

                if (!title.isNullOrBlank()) {
                    putString("last_title", title)
                } else if (pkgChanged) {
                    putString("last_title", appName)
                }

                if (!artist.isNullOrBlank()) {
                    putString("last_artist", artist)
                } else if (pkgChanged) {
                    putString("last_artist", if (isPlaying) "Lecture en cours" else "En pause")
                }
                apply()
            }
        } else {
            prefs.edit().putBoolean("is_playing", false).apply()
        }

        MusicWidgetProvider.updateAllWidgets(context)
    }

    fun resolveAppName(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            val part = packageName.substringAfterLast(".")
            if (part.isNotEmpty()) part.substring(0, 1).uppercase() + part.substring(1) else packageName
        }
    }

    fun clearAll() {
        for ((token, controller) in controllers) {
            val cb = callbacks[token]
            if (cb != null) {
                try {
                    controller.unregisterCallback(cb)
                } catch (_: Exception) {
                }
            }
        }
        callbacks.clear()
        controllers.clear()
        lastFocusedToken = null
    }
}

class MusicListenerService : NotificationListenerService() {

    private var mediaSessionManager: MediaSessionManager? = null

    private val sessionListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        SessionTracker.syncSessions(this, list)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, MusicListenerService::class.java)
        try {
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionListener, component)
            SessionTracker.syncSessions(this, mediaSessionManager?.getActiveSessions(component))
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshFromSystem()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshFromSystem()
    }

    private fun refreshFromSystem() {
        try {
            val mgr = mediaSessionManager ?: (getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
            val component = ComponentName(this, MusicListenerService::class.java)
            SessionTracker.syncSessions(this, mgr.getActiveSessions(component))
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionListener)
        SessionTracker.clearAll()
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
            val appName = prefs.getString("last_app_name", "Lecteur") ?: "Lecteur"
            val title = prefs.getString("last_title", "Aucune lecture") ?: "Aucune lecture"
            val artist = prefs.getString("last_artist", "Appuyez pour lancer") ?: "Appuyez pour lancer"
            val isPlaying = prefs.getBoolean("is_playing", false)

            val showAppName = prefs.getBoolean("show_app_name", true)
            val showPrev = prefs.getBoolean("show_prev", true)
            val showNext = prefs.getBoolean("show_next", true)

            val appNameColor = prefs.getInt("color_app_name", Color.parseColor("#BBFFFFFF"))
            val btnColor = prefs.getInt("color_buttons", Color.WHITE)
            val titleColor = prefs.getInt("color_title", Color.WHITE)
            val artistColor = prefs.getInt("color_artist", Color.parseColor("#E0E0E0"))

            val bgBaseColor = prefs.getInt("color_bg", Color.BLACK)
            val bgAlphaPct = prefs.getInt("bg_alpha", 0).coerceIn(0, 100)
            val alphaInt = (bgAlphaPct * 255) / 100
            val finalBgColor = Color.argb(
                alphaInt,
                Color.red(bgBaseColor),
                Color.green(bgBaseColor),
                Color.blue(bgBaseColor)
            )

            val cornerRadiusDp = prefs.getInt("corner_radius", 16).coerceIn(0, 50).toFloat()
            val btnSizeDp = prefs.getInt("btn_size", 40)
            val fontSizeSp = prefs.getInt("font_size", 15).toFloat()

            val views = RemoteViews(context.packageName, R.layout.widget_music).apply {
                setInt(R.id.widget_root, "setBackgroundColor", finalBgColor)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setBoolean(R.id.widget_root, "setClipToOutline", cornerRadiusDp > 0f)
                    setViewOutlinePreferredRadius(R.id.widget_root, cornerRadiusDp, TypedValue.COMPLEX_UNIT_DIP)
                }

                setViewVisibility(R.id.tv_app_name, if (showAppName) View.VISIBLE else View.GONE)
                setTextViewText(R.id.tv_app_name, appName)
                setTextColor(R.id.tv_app_name, appNameColor)
                setTextViewTextSize(R.id.tv_app_name, TypedValue.COMPLEX_UNIT_SP, (fontSizeSp - 4f).coerceAtLeast(9f))

                setTextViewText(R.id.tv_title, title)
                setTextViewText(R.id.tv_artist, artist)
                setTextColor(R.id.tv_title, titleColor)
                setTextColor(R.id.tv_artist, artistColor)
                setTextViewTextSize(R.id.tv_title, TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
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

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setViewLayoutWidth(R.id.btn_prev, btnSizeDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
                    setViewLayoutHeight(R.id.btn_prev, btnSizeDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)

                    val mainBtnSize = (btnSizeDp + 6).toFloat()
                    setViewLayoutWidth(R.id.btn_play_pause, mainBtnSize, TypedValue.COMPLEX_UNIT_DIP)
                    setViewLayoutHeight(R.id.btn_play_pause, mainBtnSize, TypedValue.COMPLEX_UNIT_DIP)

                    setViewLayoutWidth(R.id.btn_next, btnSizeDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
                    setViewLayoutHeight(R.id.btn_next, btnSizeDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
                }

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

        val controller = SessionTracker.getBestController(context)
        if (controller != null) {
            val isCurrentlyPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING ||
                controller.playbackState?.state == PlaybackState.STATE_BUFFERING

            when (action) {
                ACTION_PREV -> controller.transportControls.skipToPrevious()
                ACTION_NEXT -> controller.transportControls.skipToNext()
                ACTION_PLAY_PAUSE -> {
                    if (isCurrentlyPlaying) {
                        controller.transportControls.pause()
                        prefs.edit().putBoolean("is_playing", false).apply()
                    } else {
                        controller.transportControls.play()
                        prefs.edit().putBoolean("is_playing", true).apply()
                    }
                    updateAllWidgets(context)
                }
            }
        } else if (action == ACTION_PLAY_PAUSE) {
            val pkg = prefs.getString("last_package", null)
            if (pkg != null && AllowedAppsStore.isAllowed(context, pkg)) {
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
        }
    }
}

class MainActivity : AppCompatActivity() {

    private val palette = listOf(
        "Blanc" to Color.WHITE,
        "Noir" to Color.BLACK,
        "Gris" to Color.parseColor("#888888"),
        "Cyan" to Color.parseColor("#00E5FF"),
        "Vert" to Color.parseColor("#69F0AE"),
        "Jaune" to Color.parseColor("#FFD740"),
        "Rose" to Color.parseColor("#FF4081"),
        "Violet" to Color.parseColor("#B388FF")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("MusicWidgetPrefs", Context.MODE_PRIVATE)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 60)
        }

        val btnPerm = Button(this).apply {
            text = "1. Activer l'accès aux notifications"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        root.addView(btnPerm)

        val btnSelectApps = Button(this).apply {
            text = "2. Sélectionner les applis musique lues"
            setOnClickListener {
                showAllowedAppsDialog()
            }
        }
        root.addView(btnSelectApps)

        root.addView(makeSectionTitle("Affichage & Boutons"))

        val cbAppName = CheckBox(this).apply {
            text = "Afficher le nom de l'application (VLC, YouTube...)"
            isChecked = prefs.getBoolean("show_app_name", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_app_name", checked).apply()
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
            }
        }
        root.addView(cbAppName)

        val cbPrev = CheckBox(this).apply {
            text = "Afficher le bouton Précédent"
            isChecked = prefs.getBoolean("show_prev", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_prev", checked).apply()
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
            }
        }
        root.addView(cbPrev)

        val cbNext = CheckBox(this).apply {
            text = "Afficher le bouton Suivant"
            isChecked = prefs.getBoolean("show_next", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_next", checked).apply()
                MusicWidgetProvider.updateAllWidgets(this@MainActivity)
            }
        }
        root.addView(cbNext)

        val sizeLabel = TextView(this).apply {
            text = "Taille des boutons : ${prefs.getInt("btn_size", 40)} dp"
            setPadding(0, 20, 0, 8)
        }
        val seekSize = SeekBar(this).apply {
            max = 40
            progress = prefs.getInt("btn_size", 40) - 28
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val dp = p + 28
                    sizeLabel.text = "Taille des boutons : $dp dp"
                    prefs.edit().putInt("btn_size", dp).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(sizeLabel)
        root.addView(seekSize)

        val fontLabel = TextView(this).apply {
            text = "Taille de la police : ${prefs.getInt("font_size", 15)} sp"
            setPadding(0, 20, 0, 8)
        }
        val seekFont = SeekBar(this).apply {
            max = 12
            progress = prefs.getInt("font_size", 15) - 11
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val sp = p + 11
                    fontLabel.text = "Taille de la police : $sp sp"
                    prefs.edit().putInt("font_size", sp).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(fontLabel)
        root.addView(seekFont)

        root.addView(makeSectionTitle("Fond et transparence"))

        val alphaLabel = TextView(this).apply {
            text = "Opacité du fond : ${prefs.getInt("bg_alpha", 0)}% (0% = invisible)"
            setPadding(0, 12, 0, 8)
        }
        val seekAlpha = SeekBar(this).apply {
            max = 100
            progress = prefs.getInt("bg_alpha", 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    alphaLabel.text = "Opacité du fond : $p% (0% = invisible)"
                    prefs.edit().putInt("bg_alpha", p).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(alphaLabel)
        root.addView(seekAlpha)

        val cornerLabel = TextView(this).apply {
            val cur = prefs.getInt("corner_radius", 16)
            text = "Arrondi des angles : $cur dp (0 = angle droit, 50 = quart de cercle)"
            setPadding(0, 20, 0, 8)
        }
        val seekCorner = SeekBar(this).apply {
            max = 50
            progress = prefs.getInt("corner_radius", 16)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    cornerLabel.text = "Arrondi des angles : $p dp (0 = angle droit, 50 = quart de cercle)"
                    prefs.edit().putInt("corner_radius", p).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(cornerLabel)
        root.addView(seekCorner)

        root.addView(makeColorPicker("Couleur du fond", "color_bg", prefs))
        root.addView(makeColorPicker("Couleur des boutons", "color_buttons", prefs))
        root.addView(makeColorPicker("Couleur du nom de l'application", "color_app_name", prefs))
        root.addView(makeColorPicker("Couleur du titre", "color_title", prefs))
        root.addView(makeColorPicker("Couleur de l'artiste", "color_artist", prefs))

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun showAllowedAppsDialog() {
        val pm = packageManager

        val mediaPackages = queryIntentPackages(
            pm,
            Intent("android.media.browse.MediaBrowserService")
        )
        val launcherPackages = queryIntentPackages(
            pm,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        )

        val allPackages = (mediaPackages + launcherPackages)
            .filter { it != packageName }
            .distinct()

        val entries = allPackages.mapNotNull { pkg ->
            runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(appInfo).toString()
                Triple(pkg, label, pkg in mediaPackages)
            }.getOrNull()
        }.sortedWith(
            compareByDescending<Triple<String, String, Boolean>> { it.third }
                .thenBy { it.second.lowercase() }
        )

        val configured = AllowedAppsStore.isConfigured(this)
        val saved = AllowedAppsStore.getSelectedPackages(this)
        val checked = BooleanArray(entries.size) { index ->
            val (pkg, _, isMediaApp) = entries[index]
            if (configured) {
                pkg in saved
            } else {
                isMediaApp && pkg !in AllowedAppsStore.defaultBlocked
            }
        }

        val labels = entries.map { (pkg, label, isMediaApp) ->
            if (isMediaApp) "$label ($pkg)" else label
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Applis lues par le widget")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Enregistrer") { _, _ ->
                val selected = entries
                    .filterIndexed { index, _ -> checked[index] }
                    .map { it.first }
                    .toSet()
                AllowedAppsStore.saveSelectedPackages(this, selected)
                SessionTracker.refreshFromSystem(this)
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun queryIntentPackages(pm: PackageManager, intent: Intent): Set<String> {
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L)) +
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, 0) + pm.queryIntentActivities(intent, 0)
        }
        return resolved.mapNotNull {
            it.serviceInfo?.packageName ?: it.activityInfo?.packageName
        }.toSet()
    }

    private fun makeSectionTitle(title: String): TextView {
        return TextView(this).apply {
            text = title
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 40, 0, 12)
        }
    }

    private fun makeColorPicker(label: String, prefKey: String, prefs: SharedPreferences): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 8)
        }
        val tv = TextView(this).apply {
            text = label
            textSize = 14f
            setPadding(0, 0, 0, 8)
        }
        container.addView(tv)

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        palette.forEachIndexed { index, (name, colorVal) ->
            val btn = Button(this).apply {
                text = name
                textSize = 11f
                setBackgroundColor(colorVal)
                setTextColor(if (colorVal == Color.BLACK || colorVal == Color.parseColor("#888888")) Color.WHITE else Color.BLACK)
                layoutParams = LinearLayout.LayoutParams(0, 100, 1f).apply {
                    setMargins(4, 4, 4, 4)
                }
                setOnClickListener {
                    prefs.edit().putInt(prefKey, colorVal).apply()
                    MusicWidgetProvider.updateAllWidgets(this@MainActivity)
                }
            }
            if (index < 4) row1.addView(btn) else row2.addView(btn)
        }

        container.addView(row1)
        container.addView(row2)
        return container
    }
}
