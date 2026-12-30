package io.github.eltonmaster.fastshopper.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class Settings(
    val serverUrl: String?,
    val token: String?,
    val userName: String?,
    val defaultListId: String?,
) {
    val isConfigured: Boolean get() = !serverUrl.isNullOrBlank() && !token.isNullOrBlank()
}

class SettingsStore(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)

    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val TOKEN = stringPreferencesKey("token_encrypted")
        val USER_NAME = stringPreferencesKey("user_name")
        val DEFAULT_LIST = stringPreferencesKey("default_list_id")
        val THEME = stringPreferencesKey("theme_mode")
        val AUTO_CLEAR_DELAY = stringPreferencesKey("auto_clear_delay")
        val NOTIFY_CHANGES = booleanPreferencesKey("notify_changes")
        val NOTIFY_HINT_DONE = booleanPreferencesKey("notify_hint_done")
        val SWIPE_TO_CHECK = booleanPreferencesKey("swipe_to_check")
        val SWIPE_HINT_DONE = booleanPreferencesKey("swipe_hint_done")
    }

    val settings: Flow<Settings> = dataStore.data.map { prefs ->
        Settings(
            serverUrl = prefs[Keys.SERVER_URL],
            token = prefs[Keys.TOKEN]?.let { TokenCipher.decrypt(it) },
            userName = prefs[Keys.USER_NAME],
            defaultListId = prefs[Keys.DEFAULT_LIST],
        )
    }.distinctUntilChanged() // changing the theme shouldn't look like a login change

    val themeMode: Flow<ThemeMode> = dataStore.data
        .map { prefs -> ThemeMode.fromKey(prefs[Keys.THEME]) }
        .distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[Keys.THEME] = mode.key }
    }

    val autoClearDelay: Flow<AutoClearDelay> = dataStore.data
        .map { prefs -> AutoClearDelay.fromKey(prefs[Keys.AUTO_CLEAR_DELAY]) }
        .distinctUntilChanged()

    suspend fun setAutoClearDelay(delay: AutoClearDelay) {
        dataStore.edit { prefs -> prefs[Keys.AUTO_CLEAR_DELAY] = delay.key }
    }

    suspend fun saveLogin(serverUrl: String, token: String, userName: String?) {
        dataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = serverUrl
            prefs[Keys.TOKEN] = TokenCipher.encrypt(token)
            if (userName != null) prefs[Keys.USER_NAME] = userName else prefs.remove(Keys.USER_NAME)
        }
    }

    suspend fun setDefaultList(listId: String?) {
        dataStore.edit { prefs ->
            if (listId != null) prefs[Keys.DEFAULT_LIST] = listId else prefs.remove(Keys.DEFAULT_LIST)
        }
    }

    /**
     * Forgets the login and list choices; the theme, auto-clear delay and swipe settings are phone
     * preferences and stay.
     */
    suspend fun clear() {
        dataStore.edit { prefs ->
            val theme = prefs[Keys.THEME]
            val autoClearDelay = prefs[Keys.AUTO_CLEAR_DELAY]
            val swipeToCheck = prefs[Keys.SWIPE_TO_CHECK]
            val swipeHintDone = prefs[Keys.SWIPE_HINT_DONE]
            prefs.clear()
            if (theme != null) prefs[Keys.THEME] = theme
            if (autoClearDelay != null) prefs[Keys.AUTO_CLEAR_DELAY] = autoClearDelay
            if (swipeToCheck != null) prefs[Keys.SWIPE_TO_CHECK] = swipeToCheck
            if (swipeHintDone != null) prefs[Keys.SWIPE_HINT_DONE] = swipeHintDone
        }
    }

    // ---- Swipe to check ----------------------------------------------------------------------

    /** Whether swiping an open item to the right checks it off. On until you turn it off. */
    val swipeToCheck: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[Keys.SWIPE_TO_CHECK] ?: true }
        .distinctUntilChanged()

    suspend fun setSwipeToCheck(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.SWIPE_TO_CHECK] = enabled }
    }

    /** Whether the explanation shown at the first right swipe was answered. */
    val swipeHintDone: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[Keys.SWIPE_HINT_DONE] ?: false }
        .distinctUntilChanged()

    suspend fun setSwipeHintDone() {
        dataStore.edit { prefs -> prefs[Keys.SWIPE_HINT_DONE] = true }
    }

    // ---- Change notifications ----------------------------------------------------------------

    /** Background notifications when someone changes a list. Off until you turn them on. */
    val notifyChanges: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[Keys.NOTIFY_CHANGES] ?: false }
        .distinctUntilChanged()

    suspend fun setNotifyChanges(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.NOTIFY_CHANGES] = enabled }
    }

    /** Whether the "turn on notifications?" hint was answered (turned on or dismissed). */
    val notifyHintDone: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[Keys.NOTIFY_HINT_DONE] ?: false }
        .distinctUntilChanged()

    suspend fun setNotifyHintDone() {
        dataStore.edit { prefs -> prefs[Keys.NOTIFY_HINT_DONE] = true }
    }
}
