package com.cleantube.app.core.auth

import android.content.Context
import android.webkit.CookieManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cleantube.app.core.domain.AuthRepository
import com.cleantube.app.core.domain.LibraryRepository
import com.cleantube.app.core.model.VideoReaction
import com.cleantube.app.core.model.YouTubeAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

val Context.authDataStore: DataStore<Preferences> by preferencesDataStore(name = "cleantube_auth")

@Singleton
class AuthRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val innerTubeClient: InnerTubeClient,
    private val libraryRepository: LibraryRepository
) : AuthRepository {

    private val dataStore: DataStore<Preferences>
        get() = context.authDataStore

    override val account: Flow<YouTubeAccount> = dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            val signedIn = prefs[KEY_IS_SIGNED_IN] ?: false
            if (!signedIn) {
                YouTubeAccount(isSignedIn = false)
            } else {
                YouTubeAccount(
                    isSignedIn = true,
                    displayName = prefs[KEY_DISPLAY_NAME].orEmpty().ifBlank { "Conta YouTube" },
                    handle = prefs[KEY_HANDLE]?.takeIf { it.isNotBlank() },
                    email = prefs[KEY_EMAIL]?.takeIf { it.isNotBlank() },
                    avatarUrl = prefs[KEY_AVATAR_URL]?.takeIf { it.isNotBlank() }
                )
            }
        }

    override suspend fun getCookieHeader(): String? {
        return dataStore.data
            .catch { emit(emptyPreferences()) }
            .first()[KEY_COOKIE_HEADER]
            ?.takeIf { SapisidHashGenerator.hasAuthCookies(it) }
    }

    override suspend fun saveSessionAndFetchProfile(cookieHeader: String): Result<YouTubeAccount> {
        if (!SapisidHashGenerator.hasAuthCookies(cookieHeader)) {
            return Result.failure(IllegalArgumentException("Cookies de autenticação do YouTube ausentes"))
        }

        // Persist cookie first so immediate session state is active
        dataStore.edit { prefs ->
            prefs[KEY_COOKIE_HEADER] = cookieHeader
            prefs[KEY_IS_SIGNED_IN] = true
            if (prefs[KEY_DISPLAY_NAME].isNullOrBlank()) {
                prefs[KEY_DISPLAY_NAME] = "Conta YouTube"
            }
        }

        val profileResult = innerTubeClient.fetchAccountMenu(cookieHeader)
        val resolvedAccount = profileResult.getOrElse {
            YouTubeAccount(isSignedIn = true, displayName = "Conta YouTube")
        }

        dataStore.edit { prefs ->
            prefs[KEY_IS_SIGNED_IN] = true
            prefs[KEY_DISPLAY_NAME] = resolvedAccount.displayName.ifBlank { "Conta YouTube" }
            if (resolvedAccount.handle != null) prefs[KEY_HANDLE] = resolvedAccount.handle else prefs.remove(KEY_HANDLE)
            if (resolvedAccount.email != null) prefs[KEY_EMAIL] = resolvedAccount.email else prefs.remove(KEY_EMAIL)
            if (resolvedAccount.avatarUrl != null) prefs[KEY_AVATAR_URL] = resolvedAccount.avatarUrl else prefs.remove(KEY_AVATAR_URL)
        }

        // Best-effort initial sync of subscriptions into local Room DB
        runCatching { syncAccountSubscriptions() }
        return Result.success(resolvedAccount)
    }

    override suspend fun refreshProfile(): Result<YouTubeAccount> {
        val cookie = getCookieHeader()
            ?: return Result.failure(IllegalStateException("Não autenticado"))
        return innerTubeClient.fetchAccountMenu(cookie).onSuccess { acc ->
            dataStore.edit { prefs ->
                prefs[KEY_IS_SIGNED_IN] = true
                prefs[KEY_DISPLAY_NAME] = acc.displayName.ifBlank { "Conta YouTube" }
                if (acc.handle != null) prefs[KEY_HANDLE] = acc.handle else prefs.remove(KEY_HANDLE)
                if (acc.email != null) prefs[KEY_EMAIL] = acc.email else prefs.remove(KEY_EMAIL)
                if (acc.avatarUrl != null) prefs[KEY_AVATAR_URL] = acc.avatarUrl else prefs.remove(KEY_AVATAR_URL)
            }
        }
    }

    override suspend fun syncAccountSubscriptions(): Result<Int> {
        val cookie = getCookieHeader()
            ?: return Result.failure(IllegalStateException("Não autenticado"))
        return try {
            val channels = innerTubeClient.fetchSubscribedChannels(cookie).getOrThrow()
            channels.forEach { channel ->
                libraryRepository.subscribe(channel)
            }
            Result.success(channels.size)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun syncSubscribe(channelIdOrUrl: String, subscribe: Boolean) {
        val cookie = getCookieHeader() ?: return
        val channelId = extractChannelId(channelIdOrUrl) ?: return
        runCatching {
            if (subscribe) {
                innerTubeClient.subscribeChannel(cookie, channelId)
            } else {
                innerTubeClient.unsubscribeChannel(cookie, channelId)
            }
        }
    }

    override suspend fun syncReaction(videoId: String, reaction: VideoReaction) {
        val cookie = getCookieHeader() ?: return
        if (videoId.isBlank()) return
        runCatching {
            innerTubeClient.sendVideoReaction(cookie, videoId, reaction)
        }
    }

    override suspend fun signOut() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_COOKIE_HEADER)
            prefs[KEY_IS_SIGNED_IN] = false
            prefs.remove(KEY_DISPLAY_NAME)
            prefs.remove(KEY_HANDLE)
            prefs.remove(KEY_EMAIL)
            prefs.remove(KEY_AVATAR_URL)
        }
        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
        }
    }

    private fun extractChannelId(channelIdOrUrl: String): String? {
        val trimmed = channelIdOrUrl.trim()
        if (trimmed.startsWith("UC") && trimmed.length >= 20 && !trimmed.contains('/')) {
            return trimmed
        }
        val match = CHANNEL_ID_REGEX.find(trimmed)
        return match?.groupValues?.getOrNull(1)
    }

    companion object {
        private val KEY_IS_SIGNED_IN = booleanPreferencesKey("is_signed_in")
        private val KEY_COOKIE_HEADER = stringPreferencesKey("cookie_header")
        private val KEY_DISPLAY_NAME = stringPreferencesKey("display_name")
        private val KEY_HANDLE = stringPreferencesKey("handle")
        private val KEY_EMAIL = stringPreferencesKey("email")
        private val KEY_AVATAR_URL = stringPreferencesKey("avatar_url")
        private val CHANNEL_ID_REGEX = Regex("/channel/(UC[A-Za-z0-9_-]{20,})")
    }
}
