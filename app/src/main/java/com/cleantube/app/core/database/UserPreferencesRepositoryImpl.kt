package com.cleantube.app.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cleantube.app.core.domain.PreferencesRepository
import com.cleantube.app.core.model.AppSettings
import com.cleantube.app.core.model.ShortsDeepLinkBehavior
import com.cleantube.app.core.model.ThemeMode
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

val Context.cleanTubeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cleantube_settings"
)

@Singleton
class UserPreferencesRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>
) : PreferencesRepository {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_QUALITY_HEIGHT = intPreferencesKey("default_quality_height")
        val AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
        val STRICT_SHORT_DURATION_FILTER_ENABLED =
            booleanPreferencesKey("strict_short_duration_filter_enabled")
        val SHORTS_DEEP_LINK_BEHAVIOR = stringPreferencesKey("shorts_deep_link_behavior")
        val HIDE_COMMENTS = booleanPreferencesKey("hide_comments")
        val HIDE_RECOMMENDATIONS = booleanPreferencesKey("hide_recommendations")
    }

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeMode = prefs[Keys.THEME_MODE]
                ?.let { raw -> ThemeMode.entries.firstOrNull { it.name == raw } }
                ?: ThemeMode.DARK

            val shortsBehavior = prefs[Keys.SHORTS_DEEP_LINK_BEHAVIOR]
                ?.let { raw -> ShortsDeepLinkBehavior.entries.firstOrNull { it.name == raw } }
                ?: ShortsDeepLinkBehavior.OPEN_IN_NORMAL_PLAYER

            AppSettings(
                themeMode = themeMode,
                defaultQualityHeight = prefs[Keys.DEFAULT_QUALITY_HEIGHT] ?: 720,
                autoplayEnabled = prefs[Keys.AUTOPLAY_ENABLED] ?: true,
                strictShortDurationFilterEnabled =
                    prefs[Keys.STRICT_SHORT_DURATION_FILTER_ENABLED] ?: false,
                shortsDeepLinkBehavior = shortsBehavior,
                hideComments = prefs[Keys.HIDE_COMMENTS] ?: false,
                hideRecommendations = prefs[Keys.HIDE_RECOMMENDATIONS] ?: false
            )
        }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    override suspend fun setDefaultQualityHeight(height: Int) {
        dataStore.edit { it[Keys.DEFAULT_QUALITY_HEIGHT] = height }
    }

    override suspend fun setAutoplayEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTOPLAY_ENABLED] = enabled }
    }

    override suspend fun setStrictShortDurationFilterEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.STRICT_SHORT_DURATION_FILTER_ENABLED] = enabled }
    }

    override suspend fun setShortsDeepLinkBehavior(behavior: ShortsDeepLinkBehavior) {
        dataStore.edit { it[Keys.SHORTS_DEEP_LINK_BEHAVIOR] = behavior.name }
    }

    override suspend fun setHideComments(hidden: Boolean) {
        dataStore.edit { it[Keys.HIDE_COMMENTS] = hidden }
    }

    override suspend fun setHideRecommendations(hidden: Boolean) {
        dataStore.edit { it[Keys.HIDE_RECOMMENDATIONS] = hidden }
    }
}
