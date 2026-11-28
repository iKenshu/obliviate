package io.github.ttvclient.api

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

data class Account(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val login: String,
    /** Scopes the token was granted. Empty for accounts saved before scopes were recorded. */
    val scopes: Set<String> = emptySet(),
) {
    val canSendChat: Boolean get() = HelixClient.SCOPE_WRITE_CHAT in scopes
}

/** Where the account survives restarts (SharedPreferences on Android). */
interface TokenStore {
    fun load(): Account?
    fun save(account: Account?)
}

class InMemoryTokenStore(private var account: Account? = null) : TokenStore {
    override fun load() = account
    override fun save(account: Account?) { this.account = account }
}

/** No account, or Twitch rejected it and the user has to sign in again. */
class SignedOutException : IOException("signed out")

/** An API call got HTTP 401; [TwitchSession.authorized] refreshes and retries once. */
class UnauthorizedException : IOException("HTTP 401")

/**
 * Holds the account and keeps its access token usable: validates it at startup and hourly
 * (Twitch requires this), refreshes on 401, and signs out when the refresh token is rejected.
 */
class TwitchSession(
    private val id: TwitchIdClient,
    private val store: TokenStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val _account = MutableStateFlow(store.load())
    val account: StateFlow<Account?> = _account.asStateFlow()

    @Volatile private var validatedAt = 0L

    /** Finishes sign-in with tokens from the device flow. */
    suspend fun signIn(tokens: TokenPair): Account {
        val info = id.validate(tokens.accessToken) ?: throw IOException("new token did not validate")
        val account = Account(tokens.accessToken, tokens.refreshToken, info.userId, info.login, info.scopes)
        mutex.withLock { set(account) }
        validatedAt = clock()
        return account
    }

    /** Revokes the token (best effort, so it works offline) and forgets the account. */
    suspend fun signOut() {
        _account.value?.let { runCatching { id.revoke(it.accessToken) } }
        mutex.withLock { set(null) }
    }

    /** Runs [block] with a valid account; on [UnauthorizedException] refreshes and retries once. */
    suspend fun <T> authorized(block: suspend (Account) -> T): T {
        val account = current()
        return try {
            block(account)
        } catch (e: UnauthorizedException) {
            block(refreshAfter(account))
        }
    }

    private suspend fun current(): Account {
        val account = _account.value ?: throw SignedOutException()
        if (clock() - validatedAt < VALIDATE_EVERY_MS) return account
        id.validate(account.accessToken)?.let { info ->
            validatedAt = clock()
            // Accounts saved before scopes were recorded learn them here.
            return if (info.scopes == account.scopes) account else mutex.withLock { account.copy(scopes = info.scopes).also(::set) }
        }
        return refreshAfter(account)
    }

    private suspend fun refreshAfter(stale: Account): Account = mutex.withLock {
        val now = _account.value ?: throw SignedOutException()
        if (now.accessToken != stale.accessToken) return@withLock now
        val fresh = try {
            id.refresh(now.refreshToken)
        } catch (e: RefreshRejectedException) {
            set(null)
            throw SignedOutException()
        }
        now.copy(accessToken = fresh.accessToken, refreshToken = fresh.refreshToken).also {
            set(it)
            validatedAt = clock()
        }
    }

    private fun set(account: Account?) {
        store.save(account)
        _account.value = account
    }

    companion object {
        const val VALIDATE_EVERY_MS = 60 * 60 * 1000L
    }
}
