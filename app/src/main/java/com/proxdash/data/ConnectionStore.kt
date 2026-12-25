package com.proxdash.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore

private val Context.connectionStore by preferencesDataStore(name = "connection")

enum class AuthMode { TOKEN, PASSWORD }
enum class AddressMode { AUTOMATIC, LOCAL, REMOTE }
enum class EndpointKind { LOCAL, REMOTE }
enum class TlsMode { SYSTEM, PINNED, INSECURE }
enum class ServerKind { PROXMOX, LINUX }

data class ServerConfig(
    val completed: Boolean = false,
    val displayName: String = "Proxmox",
    val localAddress: String = "",
    val remoteAddress: String = "",
    val addressMode: AddressMode = AddressMode.AUTOMATIC,
    val authMode: AuthMode = AuthMode.TOKEN,
    val tokenId: String = "",
    val username: String = "",
    val realm: String = "pam",
    val nodeName: String = "",
    val tlsMode: TlsMode = TlsMode.PINNED,
    val localFingerprint: String = "",
    val remoteFingerprint: String = "",
    val lastActive: EndpointKind? = null,
    val kind: ServerKind = ServerKind.PROXMOX,
    val sshFingerprint: String = "",
)

class ConnectionStore(context: Context) {
    private val store = context.applicationContext.connectionStore
    private val vault = CredentialVault(context.applicationContext)

    val config: Flow<ServerConfig> = store.data.map { prefs ->
        ServerConfig(
            completed = prefs[COMPLETED] ?: false,
            displayName = prefs[DISPLAY_NAME] ?: "Proxmox",
            localAddress = prefs[LOCAL_ADDRESS] ?: "",
            remoteAddress = prefs[REMOTE_ADDRESS] ?: "",
            addressMode = enumValue(prefs[ADDRESS_MODE], AddressMode.AUTOMATIC),
            authMode = enumValue(prefs[AUTH_MODE], AuthMode.TOKEN),
            tokenId = prefs[TOKEN_ID] ?: "",
            username = prefs[USERNAME] ?: "",
            realm = prefs[REALM] ?: "pam",
            nodeName = prefs[NODE_NAME] ?: "",
            tlsMode = enumValue(prefs[TLS_MODE], TlsMode.PINNED),
            localFingerprint = prefs[LOCAL_FINGERPRINT] ?: "",
            remoteFingerprint = prefs[REMOTE_FINGERPRINT] ?: "",
            lastActive = prefs[LAST_ACTIVE]?.let { enumValueOrNull<EndpointKind>(it) },
            kind = enumValue(prefs[SERVER_KIND], ServerKind.PROXMOX),
            sshFingerprint = prefs[SSH_FINGERPRINT] ?: "",
        )
    }

    /** SavedState receives ciphertext only; AndroidKeyStore retains the local decryption key. */
    fun sealDraftSecret(value: String): String = if (value.isBlank()) "" else vault.seal(value)

    fun openDraftSecret(value: String): String = if (value.isBlank()) "" else vault.unseal(value)

    suspend fun secretFor(draft: ServerConfig): String? {
        val saved = config.first()
        if (!sameCredentialScope(saved, draft)) return null
        return vault.read()
    }

    suspend fun save(draft: ServerConfig, newSecret: String?) {
        val saved = config.first()
        val replacement = newSecret?.takeIf { it.isNotBlank() }
        if (replacement == null && !sameCredentialScope(saved, draft)) {
            throw IllegalArgumentException("Enter the credential again when changing the server or account.")
        }
        if (replacement != null) vault.write(replacement)
        store.edit { prefs ->
            prefs[COMPLETED] = true
            prefs[DISPLAY_NAME] = draft.displayName.trim()
            prefs[LOCAL_ADDRESS] = draft.localAddress.trim()
            prefs[REMOTE_ADDRESS] = draft.remoteAddress.trim()
            prefs[ADDRESS_MODE] = draft.addressMode.name
            prefs[AUTH_MODE] = draft.authMode.name
            prefs[TOKEN_ID] = draft.tokenId.trim()
            prefs[USERNAME] = draft.username.trim()
            prefs[REALM] = draft.realm.trim()
            prefs[NODE_NAME] = draft.nodeName.trim()
            prefs[TLS_MODE] = draft.tlsMode.name
            prefs[LOCAL_FINGERPRINT] = draft.localFingerprint
            prefs[REMOTE_FINGERPRINT] = draft.remoteFingerprint
            prefs[SERVER_KIND] = draft.kind.name
            prefs[SSH_FINGERPRINT] = draft.sshFingerprint.trim()
            draft.lastActive?.let { prefs[LAST_ACTIVE] = it.name }
        }
    }

    suspend fun recordActive(kind: EndpointKind) {
        store.edit { it[LAST_ACTIVE] = kind.name }
    }

    suspend fun setAddressMode(mode: AddressMode) {
        store.edit { it[ADDRESS_MODE] = mode.name }
    }

    private fun sameCredentialScope(a: ServerConfig, b: ServerConfig): Boolean =
        a.completed && a.kind == b.kind && a.localAddress.trim() == b.localAddress.trim() &&
            a.remoteAddress.trim() == b.remoteAddress.trim() && a.authMode == b.authMode &&
            a.tokenId.trim() == b.tokenId.trim() && a.username.trim() == b.username.trim() &&
            a.realm.trim() == b.realm.trim()

    private inline fun <reified T : Enum<T>> enumValue(raw: String?, default: T): T =
        raw?.let { enumValueOrNull<T>(it) } ?: default

    private inline fun <reified T : Enum<T>> enumValueOrNull(raw: String): T? =
        enumValues<T>().firstOrNull { it.name == raw }

    private companion object {
        val COMPLETED = booleanPreferencesKey("completed")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val LOCAL_ADDRESS = stringPreferencesKey("local_address")
        val REMOTE_ADDRESS = stringPreferencesKey("remote_address")
        val ADDRESS_MODE = stringPreferencesKey("address_mode")
        val AUTH_MODE = stringPreferencesKey("auth_mode")
        val TOKEN_ID = stringPreferencesKey("token_id")
        val USERNAME = stringPreferencesKey("username")
        val REALM = stringPreferencesKey("realm")
        val NODE_NAME = stringPreferencesKey("node_name")
        val TLS_MODE = stringPreferencesKey("tls_mode")
        val LOCAL_FINGERPRINT = stringPreferencesKey("local_fingerprint")
        val REMOTE_FINGERPRINT = stringPreferencesKey("remote_fingerprint")
        val LAST_ACTIVE = stringPreferencesKey("last_active")
        val SERVER_KIND = stringPreferencesKey("server_kind")
        val SSH_FINGERPRINT = stringPreferencesKey("ssh_fingerprint")
    }
}

/** Only ciphertext and its random IV leave AndroidKeyStore. */
private class CredentialVault(context: Context) {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val alias = "proxdash.credentials.v1"

    fun write(value: String) {
        check(prefs.edit().putString("secret", seal(value)).commit()) {
            "Could not save the encrypted credential."
        }
    }

    fun read(): String? {
        val stored = prefs.getString("secret", null) ?: return null
        return unseal(stored)
    }

    fun seal(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encoded = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(encoded, Base64.NO_WRAP)
    }

    fun unseal(stored: String): String {
        val encoded = Base64.decode(stored, Base64.NO_WRAP)
        require(encoded.size > 12) { "Stored credential is damaged." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, encoded.copyOfRange(0, 12)))
        return String(cipher.doFinal(encoded.copyOfRange(12, encoded.size)), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
