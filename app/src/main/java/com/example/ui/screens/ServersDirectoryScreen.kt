package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.ServerNode
import com.example.domain.model.V2RayProtocol
import com.example.ui.MainUiState
import com.example.ui.ServerSortColumn
import com.example.ui.ServerViewMode
import com.example.ui.SyncBannerState
import com.example.ui.components.BrutalBorderWidth
import com.example.ui.components.BrutalButton
import com.example.ui.components.BrutalCard
import com.example.ui.components.BrutalServerTable
import com.example.ui.components.BrutalShadowOffset
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack
import com.example.vpn.TunnelState

@Composable
fun ServersDirectoryScreen(
  uiState: MainUiState,
  onSelectRegion: (String) -> Unit,
  onSelectProtocol: (V2RayProtocol?) -> Unit,
  onSearchChange: (String) -> Unit,
  onConnectServer: (ServerNode) -> Unit,
  onInspectServer: (ServerNode) -> Unit,
  onReprobePool: () -> Unit,
  onOpenCustomImport: () -> Unit,
  onSetViewMode: (ServerViewMode) -> Unit,
  onToggleSort: (ServerSortColumn) -> Unit,
  onSetMaxPing: (Int) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val brutal = LocalBrutalPalette.current
  var showFilterModal by remember { mutableStateOf(false) }

  val activeFilterCount =
    (if (uiState.selectedRegionCode != "ALL") 1 else 0) +
      (if (uiState.selectedProtocol != null) 1 else 0) +
      (if (uiState.maxPingMs > 0) 1 else 0) +
      (if (uiState.sortColumn != ServerSortColumn.LATENCY || !uiState.sortAscending) 1 else 0)

  if (showFilterModal) {
    ServerFilterModal(
      uiState = uiState,
      onSelectRegion = onSelectRegion,
      onSelectProtocol = onSelectProtocol,
      onSetViewMode = onSetViewMode,
      onToggleSort = onToggleSort,
      onSetMaxPing = onSetMaxPing,
      onResetFilters = {
        onSelectRegion("ALL")
        onSelectProtocol(null)
        onSearchChange("")
        onSetMaxPing(0)
      },
      onDismiss = { showFilterModal = false },
    )
  }

  Column(
    modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
  ) {
    // Integrated Header Search Bar (replaces default top app bar on Servers page)
    Column(
      modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
    ) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = uiState.searchQuery,
          onValueChange = onSearchChange,
          placeholder = {
            Text(
              text = "Search country, host, or remark...",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.Search,
              contentDescription = "Search servers",
              tint = brutal.accentText,
            )
          },
          trailingIcon = {
            if (uiState.searchQuery.isNotEmpty()) {
              IconButton(onClick = { onSearchChange("") }) {
                Icon(
                  imageVector = Icons.Default.Clear,
                  contentDescription = "Clear search",
                  tint = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(0.dp),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.outline,
              unfocusedBorderColor = brutal.cardBorder,
              focusedContainerColor = MaterialTheme.colorScheme.background,
              unfocusedContainerColor = MaterialTheme.colorScheme.background,
              focusedTextColor = MaterialTheme.colorScheme.onSurface,
              unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
              cursorColor = brutal.accentText,
            ),
          modifier = Modifier.weight(1f).testTag("server_search_input"),
        )

        HeaderSquareActionButton(
          icon = Icons.Default.Tune,
          contentDescription = "Open filter options",
          isHighlighted = activeFilterCount > 0,
          badgeCount = activeFilterCount,
          onClick = { showFilterModal = true },
          modifier = Modifier.testTag("server_filter_modal_button"),
        )

        HeaderSquareActionButton(
          icon = Icons.Default.QrCodeScanner,
          contentDescription = "Import custom config via QR or clipboard",
          isHighlighted = true,
          onClick = onOpenCustomImport,
          modifier = Modifier.testTag("servers_add_custom_button"),
        )

        val isPingingAll = uiState.syncState is SyncBannerState.Running
        HeaderSquareActionButton(
          icon = if (isPingingAll) Icons.Default.Refresh else Icons.Default.Speed,
          contentDescription = if (isPingingAll) "Pinging live servers" else "Re-ping live servers",
          enabled = !isPingingAll && (uiState.allServers.isNotEmpty() || uiState.totalFacebookVerifiedCount > 0),
          isHighlighted = isPingingAll,
          isLoading = isPingingAll,
          onClick = onReprobePool,
          modifier = Modifier.testTag("reprobe_pool_button"),
        )
      }
      HorizontalDivider(thickness = BrutalBorderWidth, color = MaterialTheme.colorScheme.outline)
    }

    // Minimal 1-line summary bar
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      val pingLabel = if (uiState.maxPingMs > 0) "<${uiState.maxPingMs}MS" else "ALL FB"
      val summaryParts = buildList {
        add("${uiState.filteredServers.size} FB OK")
        add(pingLabel)
        if (uiState.selectedRegionCode != "ALL") add(uiState.selectedRegionCode)
        uiState.selectedProtocol?.let { add(it.label) }
        add(uiState.sortColumn.name + if (uiState.sortAscending) " ↑" else " ↓")
      }
      Text(
        text = summaryParts.joinToString(" • "),
        style = MaterialTheme.typography.labelMedium,
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Bold,
        color = brutal.accentText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )

      if (activeFilterCount > 0 || uiState.searchQuery.isNotBlank()) {
        Box(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clickable {
                onSelectRegion("ALL")
                onSelectProtocol(null)
                onSearchChange("")
                onSetMaxPing(0)
              }
              .testTag("clear_filters_chip"),
          contentAlignment = Alignment.Center,
        ) {
          Box(
            modifier =
              Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.5.dp, brutal.cardBorder)
                .padding(horizontal = 8.dp, vertical = 4.dp),
          ) {
            Text(
              text = "RESET",
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFamily,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }

    val runningSync = uiState.syncState as? SyncBannerState.Running
    AnimatedVisibility(
      visible = runningSync != null,
      enter = fadeIn() + expandVertically(),
      exit = fadeOut() + shrinkVertically(),
    ) {
      val stage = runningSync?.stage ?: "TESTING PING"
      val progress = runningSync?.progress
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp)
            .background(ElectricYellow)
            .border(BrutalBorderWidth, PureBlack)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("servers_ping_loading_banner"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = stage,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = PureBlack,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Text(
            text =
              if (progress != null) "${progress.completed}/${progress.total} • ${progress.liveCount} OK"
              else "STARTING...",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = PureBlack,
          )
        }
        if (progress != null && progress.total > 0) {
          LinearProgressIndicator(
            progress = { (progress.completed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).border(1.5.dp, PureBlack),
            color = PureBlack,
            trackColor = MaterialTheme.colorScheme.surface,
          )
        } else {
          LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(8.dp).border(1.5.dp, PureBlack),
            color = PureBlack,
            trackColor = MaterialTheme.colorScheme.surface,
          )
        }
      }
    }

    if (uiState.filteredServers.isEmpty()) {
      Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        BrutalCard(
          backgroundColor = MaterialTheme.colorScheme.surface,
          borderColor = brutal.cardBorder,
          shadowColor = brutal.hardShadow,
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val limitText =
              if (uiState.maxPingMs > 0) "FACEBOOK <${uiState.maxPingMs}MS" else "FACEBOOK OK"
            Text(
              text = "NO $limitText SERVERS",
              style = MaterialTheme.typography.titleMedium,
              color = brutal.accentText,
            )
            val hiddenByPingCount = uiState.totalFacebookVerifiedCount - uiState.allServers.size
            if (hiddenByPingCount > 0 && uiState.maxPingMs > 0) {
              Text(
                text =
                  "$hiddenByPingCount Facebook-working node(s) measured >= ${uiState.maxPingMs}ms. Widen ping limit or tap Re-Ping.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (uiState.maxPingMs < 250) {
                  BrutalButton(
                    label = "TRY <250MS",
                    onClick = { onSetMaxPing(250) },
                    backgroundColor = ElectricYellow,
                    contentColor = PureBlack,
                    borderColor = brutal.cardBorder,
                    shadowColor = brutal.hardShadow,
                    modifier = Modifier.testTag("empty_try_250ms_button"),
                  )
                }
                BrutalButton(
                  label = "ALL FB OK",
                  onClick = { onSetMaxPing(0) },
                  backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                  contentColor = MaterialTheme.colorScheme.onSurface,
                  borderColor = brutal.cardBorder,
                  shadowColor = brutal.hardShadow,
                  modifier = Modifier.testTag("empty_show_all_fb_button"),
                )
              }
            } else {
              Text(
                text =
                  "Only nodes verified to open Facebook through Xray" +
                    (if (uiState.maxPingMs > 0) " under ${uiState.maxPingMs}ms" else "") +
                    " are shown. Tap Re-Ping, Sync, or adjust filters.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    } else if (uiState.serverViewMode == ServerViewMode.TABLE) {
      val activeId =
        (uiState.tunnelState as? TunnelState.Connected)?.server?.id
          ?: (uiState.tunnelState as? TunnelState.Connecting)?.server?.id
      BrutalServerTable(
        servers = uiState.filteredServers,
        activeServerId = activeId,
        sortColumn = uiState.sortColumn,
        sortAscending = uiState.sortAscending,
        onToggleSort = onToggleSort,
        onSelectServer = onConnectServer,
        onInspectServer = onInspectServer,
        modifier =
          Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp).padding(bottom = 12.dp),
      )
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(uiState.filteredServers, key = { it.id }) { node ->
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
}

@Composable
private fun HeaderSquareActionButton(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  contentDescription: String,
  isHighlighted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  isLoading: Boolean = false,
  badgeCount: Int = 0,
) {
  val brutal = LocalBrutalPalette.current
  val bg =
    when {
      isLoading -> ElectricYellow
      !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
      isHighlighted -> ElectricYellow
      else -> MaterialTheme.colorScheme.surfaceVariant
    }
  val fg =
    when {
      isLoading -> PureBlack
      !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
      isHighlighted -> PureBlack
      else -> brutal.accentText
    }
  val border = if ((isHighlighted && enabled) || isLoading) PureBlack else brutal.cardBorder

  val rotationAngle =
    if (isLoading) {
      val transition = rememberInfiniteTransition(label = "ping_all_spin")
      val angle by
        transition.animateFloat(
          initialValue = 0f,
          targetValue = 360f,
          animationSpec =
            infiniteRepeatable(
              animation = tween(durationMillis = 750, easing = LinearEasing),
              repeatMode = RepeatMode.Restart,
            ),
          label = "ping_all_angle",
        )
      angle
    } else {
      0f
    }

  Box(
    modifier =
      modifier
        .size(48.dp)
        .background(bg)
        .border(BrutalBorderWidth, border)
        .clickable(enabled = enabled, onClick = onClick)
        .minimumInteractiveComponentSize(),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescription,
      tint = fg,
      modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = rotationAngle },
    )
    if (badgeCount > 0) {
      Box(
        modifier =
          Modifier.align(Alignment.TopEnd)
            .padding(2.dp)
            .size(18.dp)
            .background(PureBlack)
            .border(1.dp, ElectricYellow),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = badgeCount.toString(),
          style = MaterialTheme.typography.labelSmall,
          fontSize = 10.sp,
          lineHeight = 10.sp,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = ElectricYellow,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerFilterModal(
  uiState: MainUiState,
  onSelectRegion: (String) -> Unit,
  onSelectProtocol: (V2RayProtocol?) -> Unit,
  onSetViewMode: (ServerViewMode) -> Unit,
  onToggleSort: (ServerSortColumn) -> Unit,
  onSetMaxPing: (Int) -> Unit,
  onResetFilters: () -> Unit,
  onDismiss: () -> Unit,
) {
  val brutal = LocalBrutalPalette.current

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .widthIn(max = 440.dp)
          .padding(horizontal = 20.dp)
          .padding(end = BrutalShadowOffset, bottom = BrutalShadowOffset),
    ) {
      Box(
        modifier =
          Modifier.matchParentSize()
            .offset(x = BrutalShadowOffset, y = BrutalShadowOffset)
            .background(brutal.hardShadow)
      )

      Column(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = 600.dp)
            .background(MaterialTheme.colorScheme.surface)
            .border(BrutalBorderWidth, brutal.cardBorder)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Modal Header
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "FILTER & VIEW",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = brutal.accentText,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Box(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .clickable(onClick = onResetFilters)
                  .testTag("modal_reset_filters"),
              contentAlignment = Alignment.Center,
            ) {
              Box(
                modifier =
                  Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.5.dp, brutal.cardBorder)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
              ) {
                Text(
                  text = "RESET",
                  style = MaterialTheme.typography.labelSmall,
                  fontFamily = JetBrainsMonoFamily,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
            IconButton(
              onClick = onDismiss,
              modifier = Modifier.size(48.dp).testTag("modal_close_filters"),
            ) {
              Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close filters",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        HorizontalDivider(thickness = BrutalBorderWidth, color = MaterialTheme.colorScheme.outline)

        Column(
          modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          // Layout Mode (Default Cards / Table)
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterSectionLabel("LAYOUT MODE")
            ViewModeSwitch(
              current = uiState.serverViewMode,
              onSelect = onSetViewMode,
              modifier = Modifier.fillMaxWidth(),
            )
          }

          // Protocol Filter
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterSectionLabel("PROTOCOL")
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilterChipBox(
                label = "ALL",
                selected = uiState.selectedProtocol == null,
                onClick = { onSelectProtocol(null) },
                modifier = Modifier.testTag("proto_chip_all"),
              )
              V2RayProtocol.entries.forEach { proto ->
                FilterChipBox(
                  label = proto.label,
                  selected = uiState.selectedProtocol == proto,
                  onClick = { onSelectProtocol(proto) },
                  modifier = Modifier.testTag("proto_chip_${proto.name.lowercase()}"),
                )
              }
            }
          }

          // Facebook Max Ping Limit
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterSectionLabel("FACEBOOK PING LIMIT")
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(
                0 to "ALL FB OK",
                150 to "< 150MS",
                250 to "< 250MS",
                500 to "< 500MS",
              ).forEach { (limitMs, label) ->
                FilterChipBox(
                  label = label,
                  selected = uiState.maxPingMs == limitMs,
                  onClick = { onSetMaxPing(limitMs) },
                  modifier = Modifier.testTag("ping_limit_chip_$limitMs"),
                )
              }
            }
          }

          // Sort Column
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterSectionLabel("SORT ORDER")
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              ServerSortColumn.entries.forEach { col ->
                val isSelected = uiState.sortColumn == col
                FilterChipBox(
                  label = col.name,
                  selected = isSelected,
                  onClick = { onToggleSort(col) },
                  trailingIcon =
                    if (isSelected) {
                      {
                        Icon(
                          imageVector =
                            if (uiState.sortAscending) Icons.Default.ArrowUpward
                            else Icons.Default.ArrowDownward,
                          contentDescription = null,
                          tint = PureBlack,
                          modifier = Modifier.size(14.dp),
                        )
                      }
                    } else null,
                  modifier = Modifier.testTag("sort_chip_${col.name.lowercase()}"),
                )
              }
            }
          }

          // Region Filter
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterSectionLabel("COUNTRY / REGION")
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilterChipBox(
                label = "🌐 ALL (${uiState.allServers.size})",
                selected = uiState.selectedRegionCode == "ALL",
                onClick = { onSelectRegion("ALL") },
                modifier = Modifier.testTag("region_chip_all"),
              )
              uiState.regionBuckets.forEach { bucket ->
                val flag = GeoRegionHelper.flagEmojiFor(bucket.countryCode)
                FilterChipBox(
                  label = "$flag ${bucket.countryCode} • ${bucket.count}",
                  selected = uiState.selectedRegionCode == bucket.countryCode,
                  onClick = { onSelectRegion(bucket.countryCode) },
                  modifier =
                    Modifier.testTag("region_chip_${bucket.countryCode.lowercase()}"),
                )
              }
            }
          }
        }

        BrutalButton(
          label = "SHOW ${uiState.filteredServers.size} SERVERS",
          onClick = onDismiss,
          fillWidth = true,
          backgroundColor = ElectricYellow,
          contentColor = PureBlack,
          borderColor = brutal.cardBorder,
          shadowColor = brutal.hardShadow,
          modifier = Modifier.fillMaxWidth().testTag("modal_apply_filters"),
        )
      }
    }
  }
}

@Composable
private fun FilterSectionLabel(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelMedium,
    fontFamily = JetBrainsMonoFamily,
    fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
private fun FilterChipBox(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  trailingIcon: (@Composable () -> Unit)? = null,
) {
  val brutal = LocalBrutalPalette.current
  Row(
    modifier =
      modifier
        .background(if (selected) ElectricYellow else MaterialTheme.colorScheme.surfaceVariant)
        .border(BorderStroke(BrutalBorderWidth, if (selected) PureBlack else brutal.cardBorder))
        .clickable(onClick = onClick)
        .minimumInteractiveComponentSize()
        .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.Bold,
      color = if (selected) PureBlack else MaterialTheme.colorScheme.onSurface,
    )
    if (trailingIcon != null) trailingIcon()
  }
}

@Composable
fun ViewModeSwitch(
  current: ServerViewMode,
  onSelect: (ServerViewMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  val brutal = LocalBrutalPalette.current
  Row(
    modifier = modifier.border(BrutalBorderWidth, brutal.cardBorder),
  ) {
    val cardsSelected = current == ServerViewMode.CARDS
    Box(
      modifier =
        Modifier.weight(1f)
          .height(48.dp)
          .background(if (cardsSelected) ElectricYellow else MaterialTheme.colorScheme.surfaceVariant)
          .clickable { onSelect(ServerViewMode.CARDS) }
          .minimumInteractiveComponentSize()
          .padding(horizontal = 10.dp)
          .testTag("view_mode_cards"),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = "CARDS",
        style = MaterialTheme.typography.labelMedium,
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Bold,
        color = if (cardsSelected) PureBlack else MaterialTheme.colorScheme.onSurface,
      )
    }
    Box(
      modifier =
        Modifier.weight(1f)
          .height(48.dp)
          .background(if (!cardsSelected) ElectricYellow else MaterialTheme.colorScheme.surfaceVariant)
          .clickable { onSelect(ServerViewMode.TABLE) }
          .minimumInteractiveComponentSize()
          .padding(horizontal = 10.dp)
          .testTag("view_mode_table"),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = "TABLE",
        style = MaterialTheme.typography.labelMedium,
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Bold,
        color = if (!cardsSelected) PureBlack else MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}
