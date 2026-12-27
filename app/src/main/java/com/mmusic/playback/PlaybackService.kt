package com.mmusic.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.collect.ImmutableList
import com.mmusic.MainActivity
import com.mmusic.R

/**
 * Background playback host. Media3 takes care of the foreground notification
 * and the media controls on the lock screen.
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var audioCache: SimpleCache? = null
    private var audioFx: AudioFxController? = null

    override fun onCreate() {
        super.onCreate()

        // Small icon = M logo (instead of Media3's system music-note icon),
        // and logo artwork whenever the song has no cover of its own.
        setMediaNotificationProvider(MmNotificationProvider(this))

        // On-disk audio cache (size from Pemutaran settings, LRU): a song
        // already streamed once replays from disk instead of the network.
        val cacheMb = getSharedPreferences("mmusic_settings", MODE_PRIVATE)
            .getInt("audio_cache_mb", 200)
            .coerceIn(10, 1000)
        audioCache = SimpleCache(
            File(cacheDir, "audio_cache"),
            LeastRecentlyUsedCacheEvictor(cacheMb.toLong() * 1024 * 1024),
        )

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(createDataSourceFactory()))
            // Start playing after ~1s buffered instead of Media3's default 2.5s
            // (and 2s instead of 5s after a rebuffer). The long minimum buffer is
            // kept so steady playback still has plenty of read-ahead.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ 50_000,
                        /* maxBufferMs = */ 50_000,
                        /* bufferForPlaybackMs = */ 1_000,
                        /* bufferForPlaybackAfterRebufferMs = */ 2_000,
                    )
                    .build()
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        // EQ / bass / virtualizer attached to this player's audio session.
        audioFx = AudioFxController(applicationContext).also { fx ->
            fx.start()
            player.addListener(object : androidx.media3.common.Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    fx.bind(audioSessionId)
                }
            })
            fx.bind(runCatching { player.audioSessionId }.getOrDefault(0))
        }

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    /**
     * Adds the headers the extractor returned for a signed YouTube URL, without
     * blocking playback (a plain map lookup, no network).
     */
    private fun createDataSourceFactory(): DataSource.Factory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)

        val resolvingFactory = ResolvingDataSource.Factory(httpFactory) { dataSpec ->
            val headers = StreamHeaders.forUrl(dataSpec.uri.toString())
            if (headers.isEmpty()) dataSpec else dataSpec.withRequestHeaders(headers)
        }

        val cache = audioCache
        val httpChainFactory: DataSource.Factory = if (cache != null) {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(resolvingFactory)
        } else {
            resolvingFactory
        }
        // Local files (content:// / file://) must NOT go through the HTTP
        // factory: route by scheme so device songs play while streamed
        // songs still use the cache + signed-URL headers.
        val localFactory = DefaultDataSource.Factory(this)
        return DataSource.Factory { SchemeDataSource(httpChainFactory, localFactory) }
    }

    /** Picks the HTTP/cache chain for http(s) URIs, local chain otherwise. */
    private class SchemeDataSource(
        private val httpFactory: DataSource.Factory,
        private val localFactory: DataSource.Factory,
    ) : DataSource {
        private var delegate: DataSource? = null
        private val listeners = mutableListOf<TransferListener>()

        override fun addTransferListener(transferListener: TransferListener) {
            listeners += transferListener
            delegate?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            val scheme = dataSpec.uri.scheme
            val source = if (scheme == "http" || scheme == "https") {
                httpFactory.createDataSource()
            } else {
                localFactory.createDataSource()
            }
            listeners.forEach { source.addTransferListener(it) }
            delegate = source
            return source.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate?.read(buffer, offset, length) ?: -1

        override fun close() {
            delegate?.close()
            delegate = null
        }

        override fun getUri(): android.net.Uri? = delegate?.uri
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        audioFx?.release()
        audioFx = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        runCatching { audioCache?.release() }
        audioCache = null
        super.onDestroy()
    }

    /** Default media notification with the M logo as its small icon, and the
     *  logo as large icon whenever the current song has no artwork. */
    private class MmNotificationProvider(context: Context) : MediaNotification.Provider {
        private val delegate = DefaultMediaNotificationProvider(context).apply {
            setSmallIcon(R.drawable.ic_stat_mm)
        }
        private val fallbackArt: Bitmap? =
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_mm_artwork)
                ?.let { Bitmap.createScaledBitmap(it, 256, 256, true) }

        override fun createNotification(
            mediaSession: MediaSession,
            buttonList: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            callback: MediaNotification.Provider.Callback,
        ): MediaNotification {
            val result = delegate.createNotification(mediaSession, buttonList, actionFactory, callback)
            if (result.notification.largeIcon == null) {
                result.notification.largeIcon = fallbackArt
            }
            return result
        }

        override fun handleCustomCommand(
            mediaSession: MediaSession,
            action: String,
            extras: Bundle,
        ): Boolean = delegate.handleCustomCommand(mediaSession, action, extras)
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
