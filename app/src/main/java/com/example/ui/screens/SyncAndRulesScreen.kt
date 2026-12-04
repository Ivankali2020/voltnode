package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.SyncLogEntity
import com.example.domain.model.SubscriptionFeed
import com.example.ui.MainUiState
import com.example.ui.SyncBannerState
import com.example.ui.components.BrutalBadge
import com.example.ui.components.BrutalButton
import com.example.ui.components.BrutalCard
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.HazardRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SyncAndRulesScreen(
  uiState: MainUiState,
  onToggleAutoSync15m: (Boolean) -> Unit,
  onToggleAutoFailover: (Boolean) -> Unit,
  onToggleDarkTheme: (Boolean) -> Unit,
  onToggleTlsFragment: (Boolean) -> Unit,
  onToggleAntiDpiOnly: (Boolean) -> Unit,
  onSelectFeed: (SubscriptionFeed) -> Unit,
  onTriggerFullSync: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val brutal = LocalBrutalPalette.current

  LazyColumn(
    modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item(key = "sync_header") {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "15M SYNC & THEME",
          style = MaterialTheme.typography.headlineMedium,
          color = brutal.accentText,
        )
        Text(
          text = "SOURCE: github.com/barry-far/V2ray-Config",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    item(key = "automation_rules_card") {
      BrutalCard(
        backgroundColor = MaterialTheme.colorScheme.surface,
        borderColor = MaterialTheme.colorScheme.outline,
        shadowColor = brutal.hardShadow,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
          BrutalToggleRow(
            title = "Dark Mode (Void Black)",
            subtitle =
              if (uiState.isDarkTheme) "Void Black canvas with Electric Yellow blocks."
              else "Light Chalk-Paper canvas with Pure Black ink & borders.",
            checked = uiState.isDarkTheme,
            onCheckedChange = onToggleDarkTheme,
            testTag = "toggle_dark_theme",
          )

          BrutalToggleRow(
            title = "15-Minute Auto-Sync",
            subtitle = "WorkManager fetches fresh configs, checks TCP ping, and deletes -1ms nodes.",
            checked = uiState.autoSync15mEnabled,
            onCheckedChange = onToggleAutoSync15m,
            testTag = "toggle_auto_sync_15m",
          )

          BrutalToggleRow(
            title = "Keep Healthy Tunnel + Auto-Failover",
            subtitle =
              "Preserves your active server if alive; auto-switches to fastest node only if it hits -1ms.",
            checked = uiState.autoFailoverEnabled,
            onCheckedChange = onToggleAutoFailover,
            testTag = "toggle_auto_failover",
          )

          BrutalToggleRow(
            title = "Anti-DPI TLS Fragment",
            subtitle =
              "Splits TLS ClientHello packets (20-40B) to bypass Myanmar ISP SNI deep packet inspection.",
            checked = uiState.tlsFragmentEnabled,
            onCheckedChange = onToggleTlsFragment,
            testTag = "toggle_tls_fragment",
          )

          BrutalToggleRow(
            title = "Prioritize Reality & TLS-CDN",
            subtitle =
              "Prefers VLESS Reality & encrypted WS/gRPC nodes and filters out unencrypted configs.",
            checked = uiState.antiDpiOnlyEnabled,
            onCheckedChange = onToggleAntiDpiOnly,
            testTag = "toggle_anti_dpi_only",
          )

          BrutalButton(
            label = "RUN FULL SYNC & BENCHMARK NOW",
            onClick = onTriggerFullSync,
            enabled = uiState.syncState !is SyncBannerState.Running,
            fillWidth = true,
            backgroundColor = ElectricYellow,
            contentColor = PureBlack,
            borderColor = brutal.cardBorder,
            shadowColor = brutal.hardShadow,
            modifier = Modifier.fillMaxWidth().testTag("settings_full_sync_button"),
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                tint = PureBlack,
              )
            },
          )
        }
      }
    }

    item(key = "feed_selector_header") {
      Text(
        text = "BARRY-FAR SUBSCRIPTION FEED",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }

    items(SubscriptionFeed.entries, key = { it.name }) { feed ->
      val selected = uiState.selectedFeed == feed
        BrutalCard(
          backgroundColor = if (selected) ElectricYellow else MaterialTheme.colorScheme.surface,
          borderColor = if (selected) PureBlack else brutal.cardBorder,
          shadowColor = brutal.hardShadow,
          onClick = { onSelectFeed(feed) },
          modifier = Modifier.testTag("feed_option_${feed.name.lowercase()}"),
          contentPadding = PaddingValues(12.dp),
        ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = feed.label.uppercase(),
              style = MaterialTheme.typography.titleMedium,
              color = if (selected) PureBlack else MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = feed.description,
              style = MaterialTheme.typography.bodyLarge,
              color =
                if (selected) PureBlack.copy(alpha = 0.78f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = feed.path,
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFamily,
              color = if (selected) PureBlack else brutal.accentText,
            )
          }
          if (selected) {
            BrutalBadge(
              text = "ACTIVE",
              backgroundColor = PureBlack,
              contentColor = ElectricYellow,
            )
          }
        }
      }
    }

    item(key = "audit_log_header") {
      Text(
        text = "SYNC & PURGE AUDIT LOG",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }

    if (uiState.syncLogs.isEmpty()) {
      item(key = "empty_logs") {
        BrutalCard(
          backgroundColor = MaterialTheme.colorScheme.surface,
          borderColor = brutal.cardBorder,
          shadowColor = brutal.hardShadow,
        ) {
          Text(
            text = "No sync history recorded yet. Trigger a sync to inspect -1ms purge telemetry.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(uiState.syncLogs, key = { it.id }) { log ->
        SyncLogCard(log)
      }
    }
  }
}

@Composable
private fun BrutalToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  val brutal = LocalBrutalPalette.current
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .border(BorderStroke(2.dp, brutal.cardBorder))
        .clickable { onCheckedChange(!checked) }
        .minimumInteractiveComponentSize()
        .padding(12.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = PureBlack,
          checkedTrackColor = ElectricYellow,
          uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
          uncheckedTrackColor = MaterialTheme.colorScheme.background,
          uncheckedBorderColor = brutal.cardBorder,
        ),
    )
  }
}

@Composable
private fun SyncLogCard(log: SyncLogEntity) {
  val brutal = LocalBrutalPalette.current
  val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
  val formattedTime = remember(log.timestamp) { timeFormat.format(Date(log.timestamp)) }
  BrutalCard(
    backgroundColor = MaterialTheme.colorScheme.surface,
    borderColor = brutal.cardBorder,
    shadowColor = brutal.hardShadow,
    contentPadding = PaddingValues(12.dp),
  ) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          BrutalBadge(
            text = log.triggeredBy,
            backgroundColor = ElectricYellow,
            contentColor = PureBlack,
          )
          BrutalBadge(
            text = "${log.liveCount} LIVE",
            backgroundColor = SignalGreen,
            contentColor = PureBlack,
          )
          BrutalBadge(
            text = "-${log.purgedCount} DEAD",
            backgroundColor = HazardRed,
            contentColor = Color.White,
          )
        }
        Text(
          text = formattedTime,
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        text = "${log.feedName} • ${log.statusMessage} (${log.durationMs}ms)",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}
