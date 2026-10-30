package com.osmanit.screenrecorder.recording

import android.net.Uri
import android.provider.MediaStore

enum class MediaKind(val mimeType: String, val directory: String, val extension: String, val prefix: String) {
    // Same values as Environment.DIRECTORY_MOVIES/PICTURES, which aren't compile-time constants
    VIDEO("video/mp4", "Movies", "mp4", "ScreenRecord"),
    SCREENSHOT("image/png", "Pictures", "png", "Screenshot"),

    // Animated exports from the editor live beside the screenshots, just with their own type
    GIF("image/gif", "Pictures", "gif", "Screenshot");

    /** Folder relative to shared storage, e.g. "Movies/ScreenRecorder". */
    val relativeDir: String get() = "$directory/$APP_FOLDER"

    val collection: Uri
        get() = when (this) {
            VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            SCREENSHOT, GIF -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

    companion object {
        const val APP_FOLDER = "ScreenRecorder"
    }
}
