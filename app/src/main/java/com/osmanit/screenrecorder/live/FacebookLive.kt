package com.osmanit.screenrecorder.live

import android.content.Context
import androidx.annotation.WorkerThread
import com.facebook.AccessToken
import com.facebook.FacebookSdk
import com.facebook.login.LoginManager
import com.osmanit.screenrecorder.R
import org.json.JSONObject

/** A place a live video can go: the signed-in person's own profile ([pageToken] null) or a Page they manage. */
data class FacebookTarget(val id: String, val name: String, val pageToken: String?) {
    val isProfile: Boolean get() = pageToken == null
}

enum class FacebookPrivacy(val apiValue: String) { EVERYONE("EVERYONE"), FRIENDS("ALL_FRIENDS"), ONLY_ME("SELF") }

/**
 * Signs in with Facebook Login and creates a live video through the Graph API, which hands back the RTMPS address and
 * key. The SDK's auto start is switched off in the manifest, so nothing of it runs until someone taps Connect.
 */
object FacebookLive {

    private const val GRAPH = "https://graph.facebook.com/v23.0"

    /** publish_video for the profile; the pages_* trio to list managed Pages and go live on them. */
    val PERMISSIONS = listOf("publish_video", "pages_show_list", "pages_read_engagement", "pages_manage_posts")

    fun isConfigured(context: Context): Boolean =
        context.getString(R.string.facebook_app_id).isNotBlank() && context.getString(R.string.facebook_client_token).isNotBlank()

    /** Safe to call repeatedly; must run before any LoginManager or AccessToken use. */
    fun ensureInitialized(context: Context) {
        if (FacebookSdk.isInitialized()) return
        FacebookSdk.setApplicationId(context.getString(R.string.facebook_app_id))
        FacebookSdk.setClientToken(context.getString(R.string.facebook_client_token))
        FacebookSdk.setAutoLogAppEventsEnabled(false)
        FacebookSdk.setAdvertiserIDCollectionEnabled(false)
        @Suppress("DEPRECATION") // The documented manual start when auto-initialisation is off
        FacebookSdk.sdkInitialize(context.applicationContext)
    }

    /** The current sign-in, if it is still valid and allows going live on the profile. */
    fun currentToken(): AccessToken? =
        AccessToken.getCurrentAccessToken()?.takeIf { !it.isExpired && "publish_video" in it.permissions }

    fun signOut() = LoginManager.getInstance().logOut()

    @WorkerThread
    fun targets(token: AccessToken, profileLabel: String): List<FacebookTarget> {
        val profile = FacebookTarget(token.userId, profileLabel, pageToken = null)
        if ("pages_show_list" !in token.permissions) return listOf(profile)
        // The token rides in the Authorization header, not the address, so it can't turn up in a logged URL
        val pages = LiveApiHttp.get("$GRAPH/me/accounts?fields=id,name,access_token&limit=100", bearer = token.token)
            .optJSONArray("data")
        val managed = (0 until (pages?.length() ?: 0)).mapNotNull { i ->
            val page = pages!!.optJSONObject(i) ?: return@mapNotNull null
            val pageToken = page.optString("access_token").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            FacebookTarget(page.optString("id"), page.optString("name"), pageToken)
        }
        return listOf(profile) + managed
    }

    /** Creates a live video that goes on air as soon as the stream arrives. Privacy applies to the profile only. */
    @WorkerThread
    fun createLiveVideo(token: AccessToken, target: FacebookTarget, title: String, privacy: FacebookPrivacy): LiveEndpoint {
        val fields = buildMap {
            put("status", "LIVE_NOW")
            put("title", title)
            put("access_token", target.pageToken ?: token.token)
            if (target.isProfile) put("privacy", JSONObject().put("value", privacy.apiValue).toString())
        }
        val video = LiveApiHttp.postForm("$GRAPH/${target.id}/live_videos", fields)
        val url = video.optString("secure_stream_url").ifBlank { video.optString("stream_url") }
        return splitStreamUrl(url) ?: throw LiveApiException("Facebook returned no stream address")
    }

    /**
     * Facebook gives one URL, rtmps://live-api-s.facebook.com:443/rtmp/<key>; streaming software takes it as a server
     * (everything through /rtmp/) and a key (the rest, query string included).
     */
    fun splitStreamUrl(url: String): LiveEndpoint? {
        val marker = url.indexOf("/rtmp/")
        if (marker < 0) return null
        val key = url.substring(marker + "/rtmp/".length)
        if (key.isBlank()) return null
        return LiveEndpoint(serverUrl = url.substring(0, marker + "/rtmp/".length), streamKey = key)
    }
}
