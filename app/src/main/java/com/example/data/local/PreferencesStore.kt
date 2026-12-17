package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.voltDataStore: DataStore<Preferences> by preferencesDataStore(name = "volt_prefs")

class PreferencesStore(private val context: Context) {

  private object Keys {
    val ACTIVE_SERVER_ID = stringPreferencesKey("active_server_id")
    val AUTO_FAILOVER = booleanPreferencesKey("auto_failover")
    val VPN_CONNECTED = booleanPreferencesKey("vpn_connected")
    val CONNECTED_SINCE_MS = longPreferencesKey("connected_since_ms")
    val LAST_FAILOVER_NOTE = stringPreferencesKey("last_failover_note")
    val IS_DARK_THEME = booleanPreferencesKey("is_dark_theme")
    val MAX_PING_MS = intPreferencesKey("max_ping_ms")
    val TLS_FRAGMENT_ENABLED = booleanPreferencesKey("tls_fragment_enabled")
    val ANTI_DPI_ONLY = booleanPreferencesKey("anti_dpi_only")
  }

  val activeServerId: Flow<String?> = context.voltDataStore.data.map { it[Keys.ACTIVE_SERVER_ID] }

  val autoFailoverEnabled: Flow<Boolean> =
    context.voltDataStore.data.map { it[Keys.AUTO_FAILOVER] ?: true }

  val isVpnConnected: Flow<Boolean> =
    context.voltDataStore.data.map { it[Keys.VPN_CONNECTED] ?: false }

  val connectedSinceMs: Flow<Long> =
    context.voltDataStore.data.map { it[Keys.CONNECTED_SINCE_MS] ?: 0L }

  val lastFailoverNote: Flow<String> =
    context.voltDataStore.data.map { it[Keys.LAST_FAILOVER_NOTE] ?: "" }

  val isDarkTheme: Flow<Boolean> =
    context.voltDataStore.data.map { it[Keys.IS_DARK_THEME] ?: true }

  val maxPingMs: Flow<Int> =
    context.voltDataStore.data.map { prefs ->
      val saved = prefs[Keys.MAX_PING_MS]
      if (saved == null || saved == 150) 0 else saved
    }

  val tlsFragmentEnabled: Flow<Boolean> =
    context.voltDataStore.data.map { it[Keys.TLS_FRAGMENT_ENABLED] ?: true }

  val antiDpiOnlyEnabled: Flow<Boolean> =
    context.voltDataStore.data.map { it[Keys.ANTI_DPI_ONLY] ?: true }

  suspend fun getActiveServerIdOnce(): String? = activeServerId.first()

  suspend fun isVpnConnectedOnce(): Boolean = isVpnConnected.first()

  suspend fun isAutoFailoverOnce(): Boolean = autoFailoverEnabled.first()

  suspend fun getMaxPingMsOnce(): Int = maxPingMs.first()

  suspend fun isTlsFragmentEnabledOnce(): Boolean = tlsFragmentEnabled.first()

  suspend fun isAntiDpiOnlyOnce(): Boolean = antiDpiOnlyEnabled.first()

  suspend fun setActiveServerId(id: String?) {
    context.voltDataStore.edit { prefs ->
      if (id == null) prefs.remove(Keys.ACTIVE_SERVER_ID) else prefs[Keys.ACTIVE_SERVER_ID] = id
    }
  }

  suspend fun setAutoFailoverEnabled(enabled: Boolean) {
    context.voltDataStore.edit { it[Keys.AUTO_FAILOVER] = enabled }
  }

  suspend fun setVpnConnectionState(connected: Boolean, serverId: String?, sinceMs: Long) {
    context.voltDataStore.edit { prefs ->
      prefs[Keys.VPN_CONNECTED] = connected
      prefs[Keys.CONNECTED_SINCE_MS] = if (connected) sinceMs else 0L
      if (serverId != null) {
        prefs[Keys.ACTIVE_SERVER_ID] = serverId
      }
    }
  }

  suspend fun setLastFailoverNote(note: String) {
    context.voltDataStore.edit { it[Keys.LAST_FAILOVER_NOTE] = note }
  }

  suspend fun setDarkTheme(isDark: Boolean) {
    context.voltDataStore.edit { it[Keys.IS_DARK_THEME] = isDark }
  }

  suspend fun setMaxPingMs(maxPingMs: Int) {
    context.voltDataStore.edit { it[Keys.MAX_PING_MS] = maxPingMs }
  }

  suspend fun setTlsFragmentEnabled(enabled: Boolean) {
    context.voltDataStore.edit { it[Keys.TLS_FRAGMENT_ENABLED] = enabled }
  }

  suspend fun setAntiDpiOnlyEnabled(enabled: Boolean) {
    context.voltDataStore.edit { it[Keys.ANTI_DPI_ONLY] = enabled }
  }
}
