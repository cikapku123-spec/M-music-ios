package com.mmusic.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.mmusic.MainActivity
import com.mmusic.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home-screen widget bound to the live [PlaybackService] media session.
 * Title/artist/cover and the play state update from the controller listener;
 * prev/toggle/next drive the same player as the in-app mini player.
 */
class MMusicWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        ensureController(context)
        refreshAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE -> withController(context) { player ->
                if (player.isPlaying) player.pause() else player.play()
            }
            ACTION_NEXT -> withController(context) { it.seekToNextMediaItem() }
            ACTION_PREV -> withController(context) { it.seekToPreviousMediaItem() }
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "com.mmusic.widget.TOGGLE"
        private const val ACTION_NEXT = "com.mmusic.widget.NEXT"
        private const val ACTION_PREV = "com.mmusic.widget.PREV"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var future: ListenableFuture<MediaController>? = null
        private var controller: MediaController? = null
        private var listening = false

        private var appContextRef: Context? = null

        private val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val ctx = appContextRef ?: return
                refreshAll(ctx)
            }
        }

        private fun ensureController(context: Context) {
            val appContext = context.applicationContext
            appContextRef = appContext
            if (controller != null) return
            if (future == null) {
                val token = SessionToken(
                    appContext,
                    ComponentName(appContext, PlaybackService::class.java),
                )
                future = MediaController.Builder(appContext, token).buildAsync()
            }
            future?.addListener({
                runCatching {
                    val built = future?.get() ?: return@runCatching
                    controller = built
                    if (!listening) {
                        built.addListener(listener)
                        listening = true
                    }
                    refreshAll(appContext)
                }
            }, MoreExecutors.directExecutor())
        }

        private inline fun withController(context: Context, crossinline action: (MediaController) -> Unit) {
            val current = controller
            if (current != null) {
                action(current)
            } else {
                ensureController(context)
                future?.addListener({
                    runCatching { future?.get() }.getOrNull()?.let { action(it) }
                }, MoreExecutors.directExecutor())
            }
        }

        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, MMusicWidget::class.java)
            )
            if (ids.isEmpty()) return
            val player = controller
            scope.launch {
                val views = buildViews(appContext, player)
                for (id in ids) {
                    manager.updateAppWidget(id, views)
                }
            }
        }

        private suspend fun buildViews(context: Context, player: MediaController?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_mmusic)
            val metadata = player?.mediaMetadata
            val title = metadata?.title?.toString()?.takeIf { it.isNotBlank() }
                ?: "M-Music"
            val artist = metadata?.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: "Ketuk untuk membuka"
            views.setTextViewText(R.id.widgetTitle, title)
            views.setTextViewText(R.id.widgetArtist, artist)
            views.setImageViewResource(
                R.id.widgetToggle,
                if (player?.isPlaying == true) R.drawable.ic_pause_custom
                else R.drawable.ic_play_custom,
            )

            val artwork = metadata?.artworkUri
            val bitmap: Bitmap? = if (artwork != null) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val result = SingletonImageLoader.get(context).execute(
                            ImageRequest.Builder(context)
                                .data(artwork.toString())
                                .size(160)
                                .allowHardware(false)
                                .build()
                        )
                        result.image?.toBitmap()
                    }.getOrNull()
                }
            } else {
                null
            }
            if (bitmap != null) {
                views.setImageViewBitmap(R.id.widgetCover, bitmap)
            } else {
                views.setImageViewResource(R.id.widgetCover, R.drawable.ic_mm_artwork)
            }

            fun broadcast(action: String, slot: Int): PendingIntent {
                val intent = Intent(context, MMusicWidget::class.java).setAction(action)
                return PendingIntent.getBroadcast(
                    context, slot, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            views.setOnClickPendingIntent(R.id.widgetPrev, broadcast(ACTION_PREV, 1))
            views.setOnClickPendingIntent(R.id.widgetToggle, broadcast(ACTION_TOGGLE, 2))
            views.setOnClickPendingIntent(R.id.widgetNext, broadcast(ACTION_NEXT, 3))

            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                ),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, open)
            views.setOnClickPendingIntent(R.id.widgetCover, open)
            return views
        }
    }
}
