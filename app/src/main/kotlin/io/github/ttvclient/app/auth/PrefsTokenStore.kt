package io.github.ttvclient.app.auth

import android.content.Context
import io.github.ttvclient.api.Account
import io.github.ttvclient.api.TokenStore

/**
 * Keeps the account in app-private SharedPreferences. Other apps can't read it, and
 * `allowBackup="false"` keeps it out of cloud backups.
 */
class PrefsTokenStore(context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences("twitch_account", Context.MODE_PRIVATE)

    override fun load(): Account? {
        val access = prefs.getString(ACCESS, null) ?: return null
        val refresh = prefs.getString(REFRESH, null) ?: return null
        val userId = prefs.getString(USER_ID, null) ?: return null
        val login = prefs.getString(LOGIN, null) ?: return null
        return Account(access, refresh, userId, login)
    }

    override fun save(account: Account?) {
        prefs.edit().apply {
            if (account == null) clear()
            else putString(ACCESS, account.accessToken)
                .putString(REFRESH, account.refreshToken)
                .putString(USER_ID, account.userId)
                .putString(LOGIN, account.login)
        }.commit() // refresh tokens are single use: losing the new one would sign the user out
    }

    private companion object {
        const val ACCESS = "access_token"
        const val REFRESH = "refresh_token"
        const val USER_ID = "user_id"
        const val LOGIN = "login"
    }
}
