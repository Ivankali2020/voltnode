package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.domain.model.ServerNode
import com.example.ui.MainUiState
import com.example.ui.SyncBannerState
import com.example.ui.components.BrutalBadge
import com.example.ui.components.BrutalBorderWidth
import com.example.ui.components.BrutalButton
import com.example.ui.components.BrutalCard
import com.example.ui.components.BrutalShadowOffset
import com.example.ui.components.LatencyBadge
import com.example.ui.components.StatusDot
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.HazardRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalGreen
import com.example.vpn.TunnelState

@Composable
fun ConnectDashboardScreen(
  uiState: MainUiState,
  onConnectFastest: () -> Unit,
  onConnectServer: (ServerNode) -> Unit,
  onInspectServer: (ServerNode) -> Unit,
  onDisconnect: () -> Unit,
  onReprobePool: () -> Unit,
  onOpenCustomImport: () -> Unit,
  onPingHeroServer: (ServerNode) -> Unit,
  onDismissFailoverNote: () -> Unit,
  onSetMaxPing: (Int) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val brutal = LocalBrutalPalette.current
  val fastestFive = remember(uiState.allServers) {
    uiState.allServers.sortedBy { it.latencyMs }.take(5)
  }

  LazyColumn(
    modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    if (uiState.failoverNote.isNotBlank()) {
      item(key = "failover_banner") {
        BrutalCard(
          backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
          borderColor = MaterialTheme.colorScheme.outline,
          shadowColor = brutal.hardShadow,
          contentPadding = PaddingValues(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = null,
                tint = brutal.accentText,
              )
              Text(
                text = uiState.failoverNote,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            IconButton(
              onClick = onDismissFailoverNote,
              modifier = Modifier.testTag("dismiss_failover_banner"),
            ) {
              Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Dismiss failover alert",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }

    item(key = "hero_connection_card") {
      HeroConnectionPanel(
        uiState = uiState,
        onConnectFastest = onConnectFastest,
        onDisconnect = onDisconnect,
        onReprobePool = onReprobePool,
        onOpenCustomImport = onOpenCustomImport,
        onPingHeroServer = onPingHeroServer,
        onSetMaxPing = onSetMaxPing,
      )
    }

    item(key = "sync_progress_block") {
      AnimatedVisibility(visible = uiState.syncState is SyncBannerState.Running) {
        val running = uiState.syncState as? SyncBannerState.Running
        if (running != null) {
          SyncProgressCard(running)
        }
      }
    }

    if (uiState.syncState is SyncBannerState.Failed) {
      item(key = "sync_failed_notice") {
        val failed = uiState.syncState
        BrutalCard(
          backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
          borderColor = HazardRed,
          shadowColor = brutal.hardShadow,
          contentPadding = PaddingValues(12.dp),
        ) {
          Text(
            text = "PROBE ERROR: ${failed.message}",
            style = MaterialTheme.typography.bodyMedium,
            color = HazardRed,
          )
        }
      }
    }

    item(key = "add_custom_config_cta") {
      BrutalCard(
        backgroundColor = MaterialTheme.colorScheme.surface,
        borderColor = brutal.cardBorder,
        shadowColor = brutal.hardShadow,
        onClick = onOpenCustomImport,
        modifier = Modifier.testTag("dashboard_add_custom_button"),
        contentPadding = PaddingValues(16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = "ADD CUSTOM CONFIG",
              style = MaterialTheme.typography.titleMedium,
              color = brutal.accentText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "Scan QR or paste URI",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Box(
            modifier =
              Modifier.size(40.dp)
                .background(ElectricYellow)
                .border(BrutalBorderWidth, PureBlack),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Default.QrCodeScanner,
              contentDescription = "Import custom config from QR or clipboard",
              tint = PureBlack,
            )
          }
        }
      }
    }

    if (fastestFive.isNotEmpty()) {
      item(key = "fastest_servers_header") {
        Row(
          modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "FASTEST SERVERS",
            style = MaterialTheme.typography.labelLarge,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = brutal.accentText,
          )
          Text(
            text = "TOP ${fastestFive.size}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      items(fastestFive, key = { it.id }) { node ->
        val isActive =
          (uiState.tunnelState as? TunnelState.Connected)?.server?.id == node.id ||
            (uiState.tunnelState as? TunnelState.Connecting)?.server?.id == node.id
        BrutalServerRowCard(
          node = node,
          isActive = isActive,
          onSelect = { onConnectServer(node) },
          onInspect = { onInspectServer(node) },
        )
      }
    }
  }
}

@Composable
private fun HeroConnectionPanel(
  uiState: MainUiState,
  onConnectFastest: () -> Unit,
  onDisconnect: () -> Unit,
  onReprobePool: () -> Unit,
  onOpenCustomImport: () -> Unit,
  onPingHeroServer: (ServerNode) -> Unit,
  onSetMaxPing: (Int) -> Unit,
) {
  val brutal = LocalBrutalPalette.current
  val tunnel = uiState.tunnelState
  val isConnected = tunnel is TunnelState.Connected
  val isConnecting = tunnel is TunnelState.Connecting

  var connectTapCount by remember { mutableIntStateOf(0) }
  val heroScale = remember { Animatable(1f) }
  val boltSpin = remember { Animatable(0f) }

  LaunchedEffect(connectTapCount) {
    if (connectTapCount > 0) {
      launch {
        heroScale.snapTo(0.97f)
        heroScale.animateTo(1.02f, spring(dampingRatio = 0.5f, stiffness = 900f))
        heroScale.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 600f))
      }
      launch {
        boltSpin.snapTo(0f)
        boltSpin.animateTo(360f, tween(durationMillis = 360, easing = FastOutSlowInEasing))
      }
    }
  }

  LaunchedEffect(tunnel is TunnelState.Connected) {
    if (tunnel is TunnelState.Connected) {
      heroScale.animateTo(1.018f, spring(dampingRatio = 0.5f, stiffness = 750f))
      heroScale.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 550f))
    }
  }

  val infiniteTransition = rememberInfiniteTransition(label = "tunnel_pulse")
  val pulseScale by
    infiniteTransition.animateFloat(
      initialValue = 0.88f,
      targetValue = 1.22f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "status_dot_pulse",
    )
  val connectingIconRotation by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 900, easing = LinearEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "connecting_spin",
    )

  val cardBg by
    animateColorAsState(
      targetValue = if (isConnected) ElectricYellow else MaterialTheme.colorScheme.surface,
      animationSpec = tween(durationMillis = 260),
      label = "hero_card_bg",
    )
  val cardBorder by
    animateColorAsState(
      targetValue = if (isConnected) PureBlack else MaterialTheme.colorScheme.outline,
      animationSpec = tween(durationMillis = 260),
      label = "hero_card_border",
    )
  val cardShadow = brutal.hardShadow
  val primaryInk = if (isConnected) PureBlack else MaterialTheme.colorScheme.onSurface
  val secondaryInk =
    if (isConnected) PureBlack.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant

  BrutalCard(
    backgroundColor = cardBg,
    borderColor = cardBorder,
    shadowColor = cardShadow,
    borderWidth = BrutalBorderWidth,
    shadowOffset = BrutalShadowOffset,
    modifier =
      Modifier.graphicsLayer {
          scaleX = heroScale.value
          scaleY = heroScale.value
        }
        .testTag("hero_connection_card"),
  ) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val dotColor =
            when (tunnel) {
              is TunnelState.Connected -> SignalGreen
              is TunnelState.Connecting -> ElectricYellow
              is TunnelState.Error -> HazardRed
              is TunnelState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
            }
          Box(
            modifier =
              Modifier.graphicsLayer {
                val s = if (isConnecting || isConnected) pulseScale else 1f
                scaleX = s
                scaleY = s
              }
          ) {
            StatusDot(color = dotColor, size = 10.dp)
          }
          Text(
            text =
              when (tunnel) {
                is TunnelState.Connected -> "TUNNEL ACTIVE"
                is TunnelState.Connecting -> "ESTABLISHING..."
                is TunnelState.Error -> "TUNNEL ERROR"
                is TunnelState.Disconnected -> "STANDBY"
              },
            style = MaterialTheme.typography.labelLarge,
            fontFamily = JetBrainsMonoFamily,
            color = primaryInk,
          )
        }

        if (tunnel is TunnelState.Connected) {
          SessionTimerBadge(connectedSinceMs = tunnel.connectedSinceMs)
        } else {
          BrutalBadge(
            text = if (uiState.antiDpiOnlyEnabled) "ANTI-DPI" else "LOCAL POOL",
            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = brutal.accentText,
            borderColor = brutal.cardBorder,
          )
        }
      }

      AnimatedContent(
        targetState = tunnel,
        transitionSpec = {
          (fadeIn(tween(200)) + slideInVertically(tween(220)) { it / 6 })
            .togetherWith(fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 6 })
        },
        label = "hero_tunnel_content",
      ) { animatedTunnel ->
        when (animatedTunnel) {
          is TunnelState.Connected -> {
            val srv = animatedTunnel.server
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = srv.remark.ifBlank { srv.host }.uppercase(),
                  style = MaterialTheme.typography.headlineLarge,
                  color = PureBlack,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${srv.protocol.label} • ${srv.host}:${srv.port}",
                  style = MaterialTheme.typography.bodyMedium,
                  color = secondaryInk,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Spacer(modifier = Modifier.width(8.dp))
              LatencyBadge(
                latencyMs = animatedTunnel.liveLatencyMs,
                isChecking = uiState.isPingingHeroNode,
                onClick = { onPingHeroServer(srv) },
                modifier = Modifier.testTag("hero_latency_badge"),
              )
            }
          }
          is TunnelState.Connecting -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "PROBING ${animatedTunnel.server.remark.ifBlank { animatedTunnel.server.host }.uppercase()}",
                style = MaterialTheme.typography.headlineMedium,
                color = brutal.accentText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${animatedTunnel.server.protocol.label} • ${animatedTunnel.server.host}:${animatedTunnel.server.port}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(8.dp).border(1.5.dp, PureBlack),
                color = ElectricYellow,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
              )
            }
          }
          is TunnelState.Error -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = "CONNECTION INTERRUPTED",
                style = MaterialTheme.typography.headlineMedium,
                color = HazardRed,
              )
              Text(
                text = animatedTunnel.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
          is TunnelState.Disconnected -> {
            val target = uiState.fastestOverall
            if (target != null) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val pingCap = if (uiState.maxPingMs > 0) " (<${uiState.maxPingMs}MS)" else ""
                Text(
                  text = "FASTEST FACEBOOK NODE$pingCap",
                  style = MaterialTheme.typography.labelMedium,
                  color = brutal.accentText,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = target.remark.ifBlank { target.host }.uppercase(),
                      style = MaterialTheme.typography.headlineLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${target.protocol.label} • ${target.host}:${target.port}",
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Spacer(modifier = Modifier.width(8.dp))
                  LatencyBadge(
                    latencyMs = target.latencyMs,
                    isChecking = uiState.isPingingHeroNode,
                    onClick = { onPingHeroServer(target) },
                    modifier = Modifier.testTag("hero_latency_badge"),
                  )
                }
              }
            } else {
              val hiddenAboveLimit = (uiState.totalFacebookVerifiedCount - uiState.allServers.size).coerceAtLeast(0)
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hiddenAboveLimit > 0 && uiState.maxPingMs > 0) {
                  Text(
                    text = "0 UNDER <${uiState.maxPingMs}MS",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text =
                      "$hiddenAboveLimit Facebook-working server(s) are >= ${uiState.maxPingMs}ms. Tap below to widen ping limit.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.maxPingMs < 250) {
                      BrutalButton(
                        label = "SHOW <250MS",
                        onClick = { onSetMaxPing(250) },
                        backgroundColor = ElectricYellow,
                        contentColor = PureBlack,
                        borderColor = PureBlack,
                        shadowColor = brutal.hardShadow,
                        modifier = Modifier.testTag("hero_try_250ms_button"),
                      )
                    }
                    BrutalButton(
                      label = "ALL FB OK",
                      onClick = { onSetMaxPing(0) },
                      backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                      contentColor = MaterialTheme.colorScheme.onSurface,
                      borderColor = brutal.cardBorder,
                      shadowColor = brutal.hardShadow,
                      modifier = Modifier.testTag("hero_show_all_fb_button"),
                    )
                  }
                } else {
                  Text(
                    text = "NO SERVERS ADDED",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  val syncMsg =
                    when (val s = uiState.syncState) {
                      is SyncBannerState.Completed ->
                        if (s.liveCount == 0)
                          "0 servers passed verification. Import a V2Ray URI, QR code, or subscription URL."
                        else "Import your V2Ray URI, QR code, or subscription URL to benchmark and connect."
                      else -> "Import your V2Ray URI, QR code, or subscription URL to benchmark and connect."
                    }
                  Text(
                    text = syncMsg,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        when {
          isConnected -> {
            BrutalButton(
              label = "DISCONNECT",
              onClick = onDisconnect,
              fillWidth = true,
              backgroundColor = HazardRed,
              contentColor = Color.White,
              borderColor = PureBlack,
              shadowColor = PureBlack,
              modifier = Modifier.weight(1f).testTag("disconnect_button"),
              leadingIcon = {
                Icon(
                  imageVector = Icons.Default.PowerSettingsNew,
                  contentDescription = null,
                  tint = Color.White,
                )
              },
            )
          }
          isConnecting -> {
            BrutalButton(
              label = "CONNECTING...",
              onClick = onDisconnect,
              fillWidth = true,
              backgroundColor = ElectricYellow,
              contentColor = PureBlack,
              borderColor = PureBlack,
              shadowColor = brutal.hardShadow,
              modifier = Modifier.weight(1f).testTag("disconnect_button"),
              leadingIcon = {
                Icon(
                  imageVector = Icons.Default.Sync,
                  contentDescription = null,
                  tint = PureBlack,
                  modifier =
                    Modifier.graphicsLayer { rotationZ = connectingIconRotation },
                )
              },
            )
          }
          else -> {
            val target = uiState.fastestOverall
            BrutalButton(
              label = "CONNECT FASTEST",
              onClick = {
                connectTapCount++
                onConnectFastest()
              },
              enabled = target != null,
              fillWidth = true,
              backgroundColor = ElectricYellow,
              contentColor = PureBlack,
              borderColor = PureBlack,
              shadowColor = brutal.hardShadow,
              modifier = Modifier.weight(1f).testTag("connect_fastest_button"),
              leadingIcon = {
                Icon(
                  imageVector = Icons.Default.Bolt,
                  contentDescription = null,
                  tint = PureBlack,
                  modifier =
                    Modifier.graphicsLayer {
                      rotationZ = boltSpin.value
                    },
                )
              },
            )
          }
        }

        val hasAnyServers = uiState.allServers.isNotEmpty() || uiState.totalFacebookVerifiedCount > 0
        if (hasAnyServers) {
          BrutalButton(
            label = "RE-PROBE",
            onClick = onReprobePool,
            enabled = uiState.syncState !is SyncBannerState.Running,
            backgroundColor =
              if (isConnected) PureBlack else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (isConnected) ElectricYellow else brutal.accentText,
            borderColor = if (isConnected) PureBlack else brutal.cardBorder,
            shadowColor = if (isConnected) PureBlack else brutal.hardShadow,
            modifier = Modifier.testTag("hero_reprobe_button"),
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = "Re-probe saved servers now",
                tint = if (isConnected) ElectricYellow else brutal.accentText,
              )
            },
          )
        } else {
          BrutalButton(
            label = "IMPORT",
            onClick = onOpenCustomImport,
            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = brutal.accentText,
            borderColor = brutal.cardBorder,
            shadowColor = brutal.hardShadow,
            modifier = Modifier.testTag("hero_import_button"),
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.QrCodeScanner,
                contentDescription = "Import V2Ray config or QR",
                tint = brutal.accentText,
              )
            },
          )
        }
      }
    }
  }
}

@Composable
private fun SyncProgressCard(running: SyncBannerState.Running) {
  val brutal = LocalBrutalPalette.current
  BrutalCard(
    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
    borderColor = MaterialTheme.colorScheme.outline,
    shadowColor = brutal.hardShadow,
    contentPadding = PaddingValues(12.dp),
  ) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = running.stage,
          style = MaterialTheme.typography.labelLarge,
          fontFamily = JetBrainsMonoFamily,
          color = brutal.accentText,
        )
        running.progress?.let { p ->
          Text(
            text = "${p.completed}/${p.total}",
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFamily,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      val progressFraction =
        running.progress?.let { p ->
          if (p.total > 0) p.completed.toFloat() / p.total.toFloat() else null
        }
      if (progressFraction != null) {
        LinearProgressIndicator(
          progress = { progressFraction },
          modifier = Modifier.fillMaxWidth().height(8.dp).border(1.dp, PureBlack),
          color = ElectricYellow,
          trackColor = MaterialTheme.colorScheme.background,
        )
        Text(
          text = "LIVE: ${running.progress.liveCount}  •  PURGED (-1MS): ${running.progress.purgedCount}",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth().height(8.dp).border(1.dp, PureBlack),
          color = ElectricYellow,
          trackColor = MaterialTheme.colorScheme.background,
        )
      }
    }
  }
}

@Composable
private fun SessionTimerBadge(connectedSinceMs: Long) {
  val nowMs by rememberTickingNow(active = true)
  val elapsedSec = ((nowMs - connectedSinceMs) / 1000L).coerceAtLeast(0L)
  BrutalBadge(
    text = formatDuration(elapsedSec),
    backgroundColor = PureBlack,
    contentColor = ElectricYellow,
  )
}

@Composable
private fun rememberTickingNow(active: Boolean) =
  produceState(initialValue = System.currentTimeMillis(), key1 = active) {
    if (!active) return@produceState
    while (true) {
      delay(1000L)
      value = System.currentTimeMillis()
    }
  }

@Composable
fun BrutalServerRowCard(
  node: ServerNode,
  isActive: Boolean,
  onSelect: () -> Unit,
  onInspect: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val brutal = LocalBrutalPalette.current
  BrutalCard(
    modifier = modifier.testTag("server_card_${node.id.take(8)}"),
    backgroundColor = if (isActive) ElectricYellow else MaterialTheme.colorScheme.surface,
    borderColor = if (isActive) PureBlack else brutal.cardBorder,
    shadowColor = brutal.hardShadow,
    borderWidth = BrutalBorderWidth,
    shadowOffset = BrutalShadowOffset,
    onClick = onSelect,
    contentPadding = PaddingValues(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier =
            Modifier.size(40.dp)
              .background(if (isActive) PureBlack else MaterialTheme.colorScheme.surfaceVariant)
              .border(BrutalBorderWidth, if (isActive) PureBlack else brutal.cardBorder),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Default.Bolt,
            contentDescription = null,
            tint = if (isActive) ElectricYellow else brutal.accentText,
            modifier = Modifier.size(20.dp),
          )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (isActive) {
              Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Active node",
                tint = PureBlack,
                modifier = Modifier.size(16.dp),
              )
            }
            Text(
              text = node.remark,
              style = MaterialTheme.typography.titleMedium,
              color = if (isActive) PureBlack else MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            BrutalBadge(
              text = node.protocol.label,
              backgroundColor = if (isActive) PureBlack else MaterialTheme.colorScheme.surfaceVariant,
              contentColor = if (isActive) ElectricYellow else brutal.accentText,
              borderColor = if (isActive) PureBlack else brutal.cardBorder,
            )
            Text(
              text = "${node.host}:${node.port}",
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFamily,
              color =
                if (isActive) PureBlack.copy(alpha = 0.78f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        LatencyBadge(latencyMs = node.latencyMs)
        IconButton(
          onClick = onInspect,
          modifier = Modifier.testTag("inspect_server_${node.id.take(8)}"),
        ) {
          Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "Inspect server configuration",
            tint = if (isActive) PureBlack else brutal.accentText,
          )
        }
      }
    }
  }
}

fun formatDuration(totalSeconds: Long): String {
  val safe = totalSeconds.coerceAtLeast(0L)
  val h = safe / 3600L
  val m = (safe % 3600L) / 60L
  val s = safe % 60L
  return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
