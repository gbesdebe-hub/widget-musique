package com.example.widgetmusique

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 100, 60, 60)
        }

        val info = TextView(this).apply {
            text = "1. Autorisez l'accès aux notifications pour Widget Musique.\n" +
                   "2. Ajoutez le widget sur votre écran d'accueil (Nova Launcher) ou écran de verrouillage (LockStar).\n\n" +
                   "(Sur Android 15, allez d'abord dans Paramètres > Applis > Widget Musique > 3 points en haut > Autoriser les paramètres restreints)."
            textSize = 16f
        }

        val btn = Button(this).apply {
            text = "Ouvrir les réglages d'accès"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        layout.addView(info)
        layout.addView(btn)
        setContentView(layout)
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

            val views = RemoteViews(context.packageName, R.layout.widget_music).apply {
                setTextViewText(R.id.tv_title, title)
                setTextViewText(R.id.tv_artist, artist)
                setImageViewResource(
                    R.id.btn_play_pause,
                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                )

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
