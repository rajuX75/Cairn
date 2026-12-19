package com.cairn.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.UserSettings
import com.cairn.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.cairnSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cairn_settings",
)

@Singleton
class DataStoreSettingsRepository @Inject constructor(private val dataStore: DataStore<Preferences>) :
    SettingsRepository {

    override fun observeSettings(): Flow<UserSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
            val themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.DARK)
            UserSettings(
                themeMode = themeMode,
                wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: true,
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                idleUnloadMinutes = prefs[Keys.IDLE_UNLOAD_MINUTES] ?: DEFAULT_IDLE_UNLOAD_MINUTES,
                dynamicColorEnabled = prefs[Keys.DYNAMIC_COLOR] ?: false,
                telemetryOptIn = prefs[Keys.TELEMETRY_OPT_IN] ?: false,
                batterySaverThrottle = prefs[Keys.BATTERY_SAVER_THROTTLE] ?: true,
            )
        }

    override suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = themeMode.name }
    }

    override suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY] = wifiOnly }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    override suspend fun setIdleUnloadMinutes(minutes: Int) {
        dataStore.edit { it[Keys.IDLE_UNLOAD_MINUTES] = minutes.coerceIn(1, 60) }
    }

    override suspend fun setDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setBatterySaverThrottle(enabled: Boolean) {
        dataStore.edit { it[Keys.BATTERY_SAVER_THROTTLE] = enabled }
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val IDLE_UNLOAD_MINUTES = intPreferencesKey("idle_unload_minutes")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        val TELEMETRY_OPT_IN = booleanPreferencesKey("telemetry_opt_in")
        val BATTERY_SAVER_THROTTLE = booleanPreferencesKey("battery_saver_throttle")
    }

    companion object {
        private const val DEFAULT_IDLE_UNLOAD_MINUTES = 10
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {
    @Provides
    @Singleton
    fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.cairnSettingsDataStore
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsBindingsModule {
    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: DataStoreSettingsRepository): SettingsRepository
}
