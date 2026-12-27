package com.mmusic

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mmusic.ui.AppRoot
import com.mmusic.ui.theme.MMusicTheme

class MainActivity : ComponentActivity() {

    companion object {
        /** Shared playlist deep link (ownerUid to playlistId) awaiting consumption. */
        var pendingPlaylistLink by mutableStateOf<Pair<String, String>?>(null)

        /** Shared song deep link (videoId to slug title) awaiting consumption. */
        var pendingSongLink by mutableStateOf<Pair<String, String>?>(null)

        /** True while the activity window is shown as a PiP (mini video) window. */
        var inPictureInPicture by mutableStateOf(false)

        /** Set by the video player while a video is loaded; enables PiP on Home. */
        var videoPipEligible by mutableStateOf(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Initialize Firebase only when real config values are provided
        // (BuildConfig fields filled from the project's google-services.json).
        if (BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
            BuildConfig.FIREBASE_PROJECT_ID.isNotBlank()
        ) {
            runCatching {
                com.google.firebase.FirebaseApp.initializeApp(
                    this,
                    com.google.firebase.FirebaseOptions.Builder()
                        .setApiKey(BuildConfig.FIREBASE_API_KEY)
                        .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                        .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                        .build(),
                )
            }
        }
        handleDeepLink(intent)
        // Allow the music UI (lock-screen lyrics page) to show over the keyguard.
        setShowWhenLocked(true)
        enableEdgeToEdge()
        setContent {
            MMusicTheme {
                AppRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        val segments = data.pathSegments
        when {
            // mmusic://playlist/{ownerUid}/{playlistId}
            data.scheme == "mmusic" && data.host == "playlist" && segments.size >= 2 -> {
                pendingPlaylistLink = segments[0] to segments[1]
            }
            // mmusic://laguid/{slug}/play/{videoId}
            data.scheme == "mmusic" && data.host == "laguid" && segments.size >= 3 && segments[1] == "play" -> {
                pendingSongLink = segments[2] to segments[0]
            }
            // https://m-outh.web.app/p/{ownerUid}/{playlistId} (verified app link,
            // tappable in chat apps; landing page as fallback)
            data.scheme == "https" && segments.size >= 3 && segments[0] == "p" -> {
                pendingPlaylistLink = segments[1] to segments[2]
            }
            // https://musicm.pages.dev/laguid/{slug}/play/{videoId} (verified app
            // link: opens the app and plays the song; web page is the fallback)
            data.scheme == "https" && segments.size >= 4 && segments[0] == "laguid" && segments[2] == "play" -> {
                pendingSongLink = segments[3] to segments[1]
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            // Restore the system bars when the video comes back full-screen.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.show(
                    android.view.WindowInsets.Type.systemBars(),
                )
            }
        }
        inPictureInPicture = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters PiP automatically (autoEnter). Older versions
        // need an explicit request when the user leaves the app with a video.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            videoPipEligible &&
            !isInPictureInPictureMode
        ) {
            runCatching {
                enterPictureInPictureMode(pipParams())
            }
        }
    }

    fun pipParams(autoEnter: Boolean = false): PictureInPictureParams =
        PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(autoEnter)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
}
