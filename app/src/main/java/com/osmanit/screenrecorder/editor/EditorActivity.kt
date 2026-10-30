package com.osmanit.screenrecorder.editor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import com.osmanit.screenrecorder.theme.ScreenRecorderTheme

class EditorActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the system bars keep light icons whatever the phone's own theme
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val source = intent.data ?: return finish()
        setContent {
            ScreenRecorderTheme {
                EditorScreen(source = source, onClose = ::finish)
            }
        }
    }

    companion object {
        fun intent(context: Context, uri: Uri): Intent =
            Intent(context, EditorActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
