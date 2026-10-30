package com.osmanit.screenrecorder.live

import androidx.annotation.WorkerThread
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Where the encoder should send a live stream, as a platform handed it out. */
data class LiveEndpoint(val serverUrl: String, val streamKey: String)

enum class YouTubePrivacy(val apiValue: String) { PUBLIC("public"), UNLISTED("unlisted"), PRIVATE("private") }

/**
 * Creates a ready-to-run YouTube live event with the YouTube Data API: a stream (which carries the key), a
 * broadcast (what viewers see) and the binding between them. The broadcast starts by itself when video arrives and
 * ends when it stops, so the app never has to drive YouTube's live state machine.
 */
object YouTubeLive {

    const val SCOPE = "https://www.googleapis.com/auth/youtube"
    private const val API = "https://www.googleapis.com/youtube/v3"

    /** YouTube's answer when the channel hasn't been enabled for live streaming yet (or is still in its 24 h wait). */
    const val REASON_NOT_ENABLED = "liveStreamingNotEnabled"

    @WorkerThread
    fun createEvent(accessToken: String, title: String, privacy: YouTubePrivacy): LiveEndpoint {
        val stream = LiveApiHttp.postJson(
            "$API/liveStreams?part=snippet,cdn,contentDetails",
            accessToken,
            JSONObject()
                .put("snippet", JSONObject().put("title", title))
                .put(
                    "cdn",
                    JSONObject().put("ingestionType", "rtmp").put("resolution", "variable").put("frameRate", "variable"),
                ),
        )
        val ingestion = stream.optJSONObject("cdn")?.optJSONObject("ingestionInfo")
        val endpoint = LiveEndpoint(
            serverUrl = ingestion?.optString("ingestionAddress").orEmpty(),
            streamKey = ingestion?.optString("streamName").orEmpty(),
        )
        if (endpoint.serverUrl.isBlank() || endpoint.streamKey.isBlank()) throw LiveApiException("YouTube returned no stream key")

        val broadcast = LiveApiHttp.postJson(
            "$API/liveBroadcasts?part=snippet,status,contentDetails",
            accessToken,
            JSONObject()
                .put("snippet", JSONObject().put("title", title).put("scheduledStartTime", isoNow()))
                .put(
                    "status",
                    JSONObject().put("privacyStatus", privacy.apiValue).put("selfDeclaredMadeForKids", false),
                )
                .put("contentDetails", JSONObject().put("enableAutoStart", true).put("enableAutoStop", true)),
        )

        LiveApiHttp.postJson(
            "$API/liveBroadcasts/bind?part=id,contentDetails&id=${broadcast.getString("id")}&streamId=${stream.getString("id")}",
            accessToken,
            null,
        )
        return endpoint
    }

    private fun isoNow(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date())
}
