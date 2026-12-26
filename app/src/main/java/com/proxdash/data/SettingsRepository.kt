package com.proxdash.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "settings")

enum class OrientationChoice { LANDSCAPE, REVERSE_LANDSCAPE, PORTRAIT, AUTO_ROTATE }
enum class ThemeChoice { LIGHT, DARK, AMOLED, SYSTEM }
enum class PaletteChoice { VERY_PERI, ULTRA_VIOLET, CLASSIC_BLUE, VIVA_MAGENTA, MOCHA_MOUSSE, MATRIX, MATERIAL_YOU }
enum class BackgroundChoice { OFF, STATIC, SUBTLE, FULL }
enum class EffectsChoice { AUTO, FULL, REDUCED, MINIMAL }
enum class AnimationChoice { FULL, REDUCED, OFF }

data class AppSettings(
    val orientation: OrientationChoice = OrientationChoice.LANDSCAPE,
    val keepScreenOn: Boolean = true,
    val immersive: Boolean = true,
    val dimAfterMinutes: Int = 0,
    val refreshSeconds: Int = 5,
    val theme: ThemeChoice = ThemeChoice.LIGHT,
    val palette: PaletteChoice = PaletteChoice.VERY_PERI,
    val background: BackgroundChoice = BackgroundChoice.SUBTLE,
    val effects: EffectsChoice = EffectsChoice.AUTO,
    val animations: AnimationChoice = AnimationChoice.FULL,
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            orientation = prefs.enumOrDefault(ORIENTATION, OrientationChoice.LANDSCAPE),
            keepScreenOn = prefs[KEEP_SCREEN_ON] ?: true,
            immersive = prefs[IMMERSIVE] ?: true,
            dimAfterMinutes = (prefs[DIM_AFTER_MINUTES] ?: 0).coerceIn(0, 60),
            refreshSeconds = (prefs[REFRESH_SECONDS] ?: 5).coerceIn(2, 60),
            theme = prefs.enumOrDefault(THEME, ThemeChoice.LIGHT),
            palette = prefs.enumOrDefault(PALETTE, PaletteChoice.VERY_PERI),
            background = prefs.enumOrDefault(BACKGROUND, BackgroundChoice.SUBTLE),
            effects = prefs.enumOrDefault(EFFECTS, EffectsChoice.AUTO),
            animations = prefs.enumOrDefault(ANIMATIONS, AnimationChoice.FULL),
        )
    }

    suspend fun setOrientation(value: OrientationChoice) = store.edit { it[ORIENTATION] = value.name }
    suspend fun setKeepScreenOn(value: Boolean) = store.edit { it[KEEP_SCREEN_ON] = value }
    suspend fun setImmersive(value: Boolean) = store.edit { it[IMMERSIVE] = value }
    suspend fun setDimAfterMinutes(value: Int) = store.edit { it[DIM_AFTER_MINUTES] = value.coerceIn(0, 60) }
    suspend fun setRefreshSeconds(value: Int) = store.edit { it[REFRESH_SECONDS] = value.coerceIn(2, 60) }
    suspend fun setTheme(value: ThemeChoice) = store.edit { it[THEME] = value.name }
    suspend fun setPalette(value: PaletteChoice) = store.edit { it[PALETTE] = value.name }
    suspend fun setBackground(value: BackgroundChoice) = store.edit { it[BACKGROUND] = value.name }
    suspend fun setEffects(value: EffectsChoice) = store.edit { it[EFFECTS] = value.name }
    suspend fun setAnimations(value: AnimationChoice) = store.edit { it[ANIMATIONS] = value.name }

    private inline fun <reified T : Enum<T>> Preferences.enumOrDefault(key: Preferences.Key<String>, default: T): T =
        this[key]?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

    private companion object {
        val ORIENTATION = stringPreferencesKey("orientation")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val IMMERSIVE = booleanPreferencesKey("immersive")
        val DIM_AFTER_MINUTES = intPreferencesKey("dim_after_minutes")
        val REFRESH_SECONDS = intPreferencesKey("refresh_seconds")
        val THEME = stringPreferencesKey("theme")
        val PALETTE = stringPreferencesKey("palette")
        val BACKGROUND = stringPreferencesKey("background")
        val EFFECTS = stringPreferencesKey("effects")
        val ANIMATIONS = stringPreferencesKey("animations")
    }
}
