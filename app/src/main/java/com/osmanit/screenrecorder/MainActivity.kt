package com.osmanit.screenrecorder

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.osmanit.screenrecorder.ads.Ads
import com.osmanit.screenrecorder.store.StoreReview
import com.osmanit.screenrecorder.store.StoreUpdates
import com.osmanit.screenrecorder.theme.ScreenRecorderTheme
import com.osmanit.screenrecorder.ui.AccessGate
import com.osmanit.screenrecorder.ui.MainAppNavigation
import com.osmanit.screenrecorder.usage.UsagePing

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the system bars keep light icons whatever the phone's own theme
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            ScreenRecorderTheme {
                Box(Modifier.fillMaxSize()) {
                    // Premium: shows the pay or update page instead of the app until both are settled. Play: nothing.
                    AccessGate {
                        MainAppNavigation()
                    }
                }
            }
        }
        // Asks for consent where it is required, then starts the ads SDK. Does nothing in an edition with no
        // ad units configured. Called before onStart on purpose: arriving here counts as opening the app.
        Ads.start(this)
        // Play edition only: offers a new version from inside the app instead of leaving it to arrive silently
        StoreUpdates.attach(this)
        // Play edition only: asks for a rating with Play's own sheet after a few saved recordings
        StoreReview.attach(this)
        // Premium edition only: at most once a day, tells the website this phone uses the app, so shared copies
        // count too. The Play edition sends nothing; Play Console counts its users.
        UsagePing.maybeSend(this)
        if (savedInstanceState == null) handleShortcut(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShortcut(intent)
    }

    private fun handleShortcut(intent: Intent?) {
        when (intent?.action) {
            ACTION_RECORD -> startActivity(CaptureActivity.recordIntent(this))
            ACTION_SCREENSHOT -> startActivity(CaptureActivity.screenshotIntent(this))
        }
    }

    private companion object {
        // Sent by the launcher shortcuts declared in res/xml/shortcuts.xml
        const val ACTION_RECORD = "com.osmanit.screenrecorder.action.RECORD"
        const val ACTION_SCREENSHOT = "com.osmanit.screenrecorder.action.SCREENSHOT_SHORTCUT"
    }
}
