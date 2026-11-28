package io.github.ttvclient.app.auth

import android.content.Context
import io.github.ttvclient.api.Account
import io.github.ttvclient.api.TokenStore

class PrefsTokenStore(context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences("twitch_account", Context.MODE_PRIVATE)

    override fun load(): Account? {
        val access = prefs.getString(ACCESS, null) ?: return null
        val refresh = prefs.getString(REFRESH, null) ?: return null
        val userId = prefs.getString(USER_ID, null) ?: return null
        val login = prefs.getString(LOGIN, null) ?: return null
        return Account(access, refresh, userId, login, prefs.getStringSet(SCOPES, null).orEmpty())
    }

    override fun save(account: Account?) {
        prefs.edit().apply {
            if (account == null) clear()
            else putString(ACCESS, account.accessToken)
                .putString(REFRESH, account.refreshToken)
                .putString(USER_ID, account.userId)
                .putString(LOGIN, account.login)
                .putStringSet(SCOPES, account.scopes)
        }.commit() // refresh tokens are single use: losing the new one would sign the user out
    }

    private companion object {
        const val ACCESS = "access_token"
        const val REFRESH = "refresh_token"
        const val USER_ID = "user_id"
        const val LOGIN = "login"
        const val SCOPES = "scopes"
    }
}
