package app.flump.klickdock

import android.app.Activity
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import org.json.JSONObject

/**
 * Google sign-in for Drive sync. It only ever asks for the app's own hidden Drive folder.
 * Google matches the app by its package name and signing certificate, so there is no client id or secret in the code.
 * The syncing itself is in web/js/06-sync.js.
 */
class DriveAuth(private val act: Activity, private val reply: (String, String) -> Unit) {
    companion object { const val REQUEST = 4350 }

    private var waiting: String? = null

    private val request: AuthorizationRequest
        get() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.appdata"))).build()

    /** With interactive false it never puts a screen up, it just says sign-in is needed. */
    fun token(id: String, interactive: Boolean) {
        try {
            Identity.getAuthorizationClient(act).authorize(request)
                .addOnSuccessListener { r ->
                    val screen = r.pendingIntent
                    when {
                        !r.hasResolution() -> done(id, r)
                        !interactive || screen == null -> fail(id, "signin")
                        else -> try {
                            waiting?.let { fail(it, "cancelled") }
                            waiting = id
                            act.startIntentSenderForResult(screen.intentSender, REQUEST, null, 0, 0, 0)
                        } catch (e: Exception) { waiting = null; fail(id, "Couldn’t open Google sign-in") }
                    }
                }
                .addOnFailureListener { e -> fail(id, say(e)) }
        } catch (e: Exception) { fail(id, say(e)) }
    }

    fun result(resultCode: Int, data: Intent?) {
        val id = waiting ?: return
        waiting = null
        if (resultCode != Activity.RESULT_OK) { fail(id, "cancelled"); return }
        try { done(id, Identity.getAuthorizationClient(act).getAuthorizationResultFromIntent(data)) } catch (e: Exception) { fail(id, say(e)) }
    }

    /** Drops a token Drive has refused, so the next ask gets a new one. Not for the main thread. */
    fun clear(token: String) {
        try { GoogleAuthUtil.clearToken(act, token) } catch (e: Exception) { }
    }

    private fun done(id: String, r: AuthorizationResult) {
        val t = r.accessToken
        if (t.isNullOrEmpty()) fail(id, "Google didn’t give access") else reply(id, JSONObject().put("t", t).toString())
    }

    // code 10 means Google doesn't know this package and signing certificate yet
    private fun say(e: Exception): String =
        if (e is ApiException && e.statusCode == 10) "Google doesn’t recognise this app yet. A new setup can take a few hours."
        else "Google sign-in failed" + (if (e is ApiException) " (code " + e.statusCode + ")" else "")

    private fun fail(id: String, why: String) = reply(id, JSONObject().put("err", why).toString())
}
