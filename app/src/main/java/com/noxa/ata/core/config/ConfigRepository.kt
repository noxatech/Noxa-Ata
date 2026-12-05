package com.noxa.ata.core.config

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.noxaConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "noxa_ata_config"
)

class ConfigRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dataStore = appContext.noxaConfigDataStore

    private val compactJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val prettyJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        prettyPrint = true
    }

    val configFlow: Flow<AppConfig> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            decodeOrDefault(prefs[KEY_APP_CONFIG_JSON])
        }

    suspend fun getCurrent(): AppConfig = configFlow.first()

    suspend fun save(config: AppConfig): AppConfig {
        val clean = config.sanitized()
        dataStore.edit { prefs ->
            prefs[KEY_APP_CONFIG_JSON] = compactJson.encodeToString(AppConfig.serializer(), clean)
        }
        return clean
    }

    suspend fun update(transform: (AppConfig) -> AppConfig): AppConfig {
        var result = AppConfig()
        dataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[KEY_APP_CONFIG_JSON])
            result = transform(current).sanitized()
            prefs[KEY_APP_CONFIG_JSON] = compactJson.encodeToString(AppConfig.serializer(), result)
        }
        return result
    }

    suspend fun resetToDefaults(): AppConfig = save(AppConfig())

    fun exportToJson(config: AppConfig): String =
        prettyJson.encodeToString(AppConfig.serializer(), config.sanitized())

    suspend fun importFromJson(rawJson: String): Result<AppConfig> = runCatching {
        val parsed = compactJson.decodeFromString(AppConfig.serializer(), rawJson).sanitized()
        save(parsed)
    }

    private fun decodeOrDefault(raw: String?): AppConfig {
        if (raw.isNullOrBlank()) return AppConfig().sanitized()
        return runCatching {
            compactJson.decodeFromString(AppConfig.serializer(), raw).sanitized()
        }.getOrElse {
            AppConfig().sanitized()
        }
    }

    companion object {
        private val KEY_APP_CONFIG_JSON = stringPreferencesKey("app_config_json_v1")
    }
}
