package com.proxdash.data

import android.content.Context
import org.json.JSONObject
import java.util.UUID

enum class AppPreset(val title: String) {
    CRAFTY("Crafty Controller"), JELLYFIN("Jellyfin"), IMMICH("Immich"),
    NAVIDROME("Navidrome"), WEB("Custom web link")
}

data class RegisteredApp(
    val id: String = UUID.randomUUID().toString(),
    val preset: AppPreset,
    val name: String,
    val localAddress: String,
    val remoteAddress: String = "",
    val guestKey: String = "",
    val favorite: Boolean = false,
    val healthCheck: Boolean = false,
    val username: String = "",
    val encryptedSecret: String = "",
    val icon: String = "",
    val localFingerprint: String = "",
    val remoteFingerprint: String = "",
) {
    fun address(mode: AddressMode, active: EndpointKind?): String = when (mode) {
        AddressMode.LOCAL -> localAddress
        AddressMode.REMOTE -> remoteAddress
        AddressMode.AUTOMATIC -> if (active == EndpointKind.REMOTE && remoteAddress.isNotBlank()) remoteAddress else localAddress
    }

    fun candidates(mode: AddressMode): List<String> = when (mode) {
        AddressMode.LOCAL -> listOf(localAddress)
        AddressMode.REMOTE -> listOf(remoteAddress)
        AddressMode.AUTOMATIC -> listOf(localAddress, remoteAddress)
    }.filter { it.isNotBlank() }.distinct()
}

class AppRegistry(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("registered_apps", Context.MODE_PRIVATE)

    fun all(): List<RegisteredApp> = prefs.all.mapNotNull { (id, raw) ->
        if (raw !is String) return@mapNotNull null
        runCatching {
            val json = JSONObject(raw)
            val preset = runCatching { AppPreset.valueOf(json.optString("preset", "WEB")) }.getOrDefault(AppPreset.WEB)
            RegisteredApp(
                id = id, preset = preset, name = json.getString("name"),
                localAddress = json.optString("local", json.optString("address")),
                remoteAddress = json.optString("remote"), guestKey = json.optString("guest"),
                favorite = json.optBoolean("favorite"), healthCheck = json.optBoolean("health"),
                username = json.optString("username"), encryptedSecret = json.optString("secret"),
                icon = json.optString("icon"), localFingerprint = json.optString("localPin", json.optString("pin")),
                remoteFingerprint = json.optString("remotePin"),
            )
        }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun save(app: RegisteredApp) {
        val json = JSONObject().put("preset", app.preset.name).put("name", app.name)
            .put("local", app.localAddress).put("remote", app.remoteAddress)
            .put("guest", app.guestKey).put("favorite", app.favorite)
            .put("health", app.healthCheck).put("username", app.username)
            .put("secret", app.encryptedSecret).put("icon", app.icon)
            .put("localPin", app.localFingerprint).put("remotePin", app.remoteFingerprint)
        check(prefs.edit().putString(app.id, json.toString()).commit()) { "Could not save app." }
    }

    fun remove(id: String) { check(prefs.edit().remove(id).commit()) { "Could not remove app." } }
}
