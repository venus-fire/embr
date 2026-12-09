package dev.venus.ember.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Where the user token lives. The file name matches the exclusion already
 * declared in res/xml/data_extraction_rules.xml, so cloud backup and device
 * transfer both skip it. It is plain SharedPreferences: the token is a bearer
 * credential for her own account, and on a device with no other apps holding
 * the key there is nothing here that encryption would protect from the device
 * owner. Say so rather than implying it is encrypted.
 */
class CredentialStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): Session? {
        val token = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        val secret = prefs.getString(KEY_SECRET, null)?.takeIf { it.isNotBlank() } ?: return null
        return Session(
            token = token,
            tokenSecret = secret,
            userName = prefs.getString(KEY_USER, "").orEmpty(),
            blogName = prefs.getString(KEY_BLOG, "").orEmpty(),
        )
    }

    fun save(session: Session) {
        prefs.edit()
            .putString(KEY_TOKEN, session.token)
            .putString(KEY_SECRET, session.tokenSecret)
            .putString(KEY_USER, session.userName)
            .putString(KEY_BLOG, session.blogName)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val FILE = "ember_credentials"
        const val KEY_TOKEN = "oauth_token"
        const val KEY_SECRET = "oauth_token_secret"
        const val KEY_USER = "user_name"
        const val KEY_BLOG = "blog_name"
    }
}

data class Session(
    val token: String,
    val tokenSecret: String,
    val userName: String = "",
    val blogName: String = "",
)
