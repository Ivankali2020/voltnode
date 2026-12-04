package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.ServerNode
import com.example.ui.ServerSortColumn
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.HazardRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.WarmAmber

@Composable
fun BrutalServerTable(
  servers: List<ServerNode>,
  activeServerId: String?,
  sortColumn: ServerSortColumn,
  sortAscending: Boolean,
  onToggleSort: (ServerSortColumn) -> Unit,
  onSelectServer: (ServerNode) -> Unit,
  onInspectServer: (ServerNode) -> Unit,
  modifier: Modifier = Modifier,
) {
  val brutal = LocalBrutalPalette.current
  val gridBorder = if (brutal.isDark) ElectricYellow else PureBlack
  val cellDivider = MaterialTheme.colorScheme.outlineVariant

  Box(modifier = modifier.fillMaxWidth().padding(end = BrutalShadowOffset, bottom = BrutalShadowOffset)) {
    Box(
      modifier =
        Modifier.matchParentSize()
          .offset(x = BrutalShadowOffset, y = BrutalShadowOffset)
          .background(brutal.hardShadow)
    )

    Column(
      modifier =
        Modifier.fillMaxWidth()
          .background(MaterialTheme.colorScheme.surface)
          .border(BorderStroke(BrutalBorderWidth, gridBorder))
          .testTag("server_table_container")
    ) {
      // Pinned Electric Yellow Sortable Header Row
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(ElectricYellow),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TableHeaderCell(
          title = "REG",
          column = ServerSortColumn.REGION,
          activeColumn = sortColumn,
          ascending = sortAscending,
          onClick = { onToggleSort(ServerSortColumn.REGION) },
          modifier = Modifier.width(64.dp).testTag("table_sort_region"),
        )
        VerticalDivider(thickness = 1.5.dp, color = PureBlack, modifier = Modifier.fillMaxHeight())
        TableHeaderCell(
          title = "PROTO",
          column = ServerSortColumn.PROTOCOL,
          activeColumn = sortColumn,
          ascending = sortAscending,
          onClick = { onToggleSort(ServerSortColumn.PROTOCOL) },
          modifier = Modifier.width(66.dp).testTag("table_sort_protocol"),
        )
        VerticalDivider(thickness = 1.5.dp, color = PureBlack, modifier = Modifier.fillMaxHeight())
        TableHeaderCell(
          title = "HOST / NODE",
          column = ServerSortColumn.HOST,
          activeColumn = sortColumn,
          ascending = sortAscending,
          onClick = { onToggleSort(ServerSortColumn.HOST) },
          modifier = Modifier.weight(1f).testTag("table_sort_host"),
        )
        VerticalDivider(thickness = 1.5.dp, color = PureBlack, modifier = Modifier.fillMaxHeight())
        TableHeaderCell(
          title = "PING",
          column = ServerSortColumn.LATENCY,
          activeColumn = sortColumn,
          ascending = sortAscending,
          onClick = { onToggleSort(ServerSortColumn.LATENCY) },
          modifier = Modifier.width(72.dp).testTag("table_sort_latency"),
        )
        VerticalDivider(thickness = 1.5.dp, color = PureBlack, modifier = Modifier.fillMaxHeight())
        Box(
          modifier = Modifier.width(44.dp).padding(vertical = 10.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "CFG",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = PureBlack,
          )
        }
      }

      HorizontalDivider(thickness = BrutalBorderWidth, color = PureBlack)

      // Virtualized LazyColumn rows for 60/120fps scrolling even with 200+ servers
      LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
        contentPadding = PaddingValues(0.dp),
      ) {
        itemsIndexed(servers, key = { _, node -> node.id }) { index, node ->
          BrutalServerTableRow(
            index = index,
            isLast = index == servers.lastIndex,
            node = node,
            isActive = activeServerId == node.id,
            cellDivider = cellDivider,
            accentText = brutal.accentText,
            onSelect = { onSelectServer(node) },
            onInspect = { onInspectServer(node) },
          )
        }
      }
    }
  }
}

@Composable
private fun BrutalServerTableRow(
  index: Int,
  isLast: Boolean,
  node: ServerNode,
  isActive: Boolean,
  cellDivider: Color,
  accentText: Color,
  onSelect: () -> Unit,
  onInspect: () -> Unit,
) {
  val rowBg =
    when {
      isActive -> ElectricYellow
      index % 2 == 0 -> MaterialTheme.colorScheme.surface
      else -> MaterialTheme.colorScheme.surfaceVariant
    }
  val rowInk = if (isActive) PureBlack else MaterialTheme.colorScheme.onSurface
  val subInk =
    if (isActive) PureBlack.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant

  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .height(IntrinsicSize.Min)
          .background(rowBg)
          .clickable(onClick = onSelect)
          .minimumInteractiveComponentSize()
          .testTag("table_row_${node.id.take(8)}"),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.width(64.dp).padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = GeoRegionHelper.flagEmojiFor(node.countryCode),
          style = MaterialTheme.typography.bodyLarge,
        )
        Text(
          text = node.countryCode,
          style = MaterialTheme.typography.labelMedium,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = rowInk,
          maxLines = 1,
        )
      }
      VerticalDivider(thickness = 1.dp, color = cellDivider, modifier = Modifier.fillMaxHeight())

      Box(
        modifier = Modifier.width(66.dp).padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        Text(
          text = node.protocol.label,
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = if (isActive) PureBlack else accentText,
          maxLines = 1,
        )
      }
      VerticalDivider(thickness = 1.dp, color = cellDivider, modifier = Modifier.fillMaxHeight())

      Column(
        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = if (node.isCustom) "[CUSTOM] ${node.remark}" else node.remark,
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = rowInk,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${node.host}:${node.port}",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = subInk,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      VerticalDivider(thickness = 1.dp, color = cellDivider, modifier = Modifier.fillMaxHeight())

      Box(
        modifier = Modifier.width(72.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
      ) {
        val (pingBg, pingFg) =
          when {
            node.latencyMs < 120 -> SignalGreen to PureBlack
            node.latencyMs < 280 -> WarmAmber to PureBlack
            else -> HazardRed to Color.White
          }
        Box(
          modifier =
            Modifier.background(pingBg)
              .border(1.dp, PureBlack)
              .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
          Text(
            text = "${node.latencyMs}ms",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = pingFg,
            maxLines = 1,
          )
        }
      }
      VerticalDivider(thickness = 1.dp, color = cellDivider, modifier = Modifier.fillMaxHeight())

      Box(
        modifier = Modifier.width(44.dp),
        contentAlignment = Alignment.Center,
      ) {
        IconButton(
          onClick = onInspect,
          modifier = Modifier.size(40.dp).testTag("table_inspect_${node.id.take(8)}"),
        ) {
          Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "Inspect server configuration",
            tint = if (isActive) PureBlack else accentText,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }

    if (!isLast) {
      HorizontalDivider(thickness = 1.dp, color = cellDivider)
    }
  }
}

@Composable
private fun RowScope.TableHeaderCell(
  title: String,
  column: ServerSortColumn,
  activeColumn: ServerSortColumn,
  ascending: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isSelected = column == activeColumn
  Row(
    modifier =
      modifier
        .clickable(onClick = onClick)
        .minimumInteractiveComponentSize()
        .padding(horizontal = 6.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelSmall,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.Bold,
      color = PureBlack,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    if (isSelected) {
      Icon(
        imageVector = if (ascending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
        contentDescription = if (ascending) "Sorted ascending" else "Sorted descending",
        tint = PureBlack,
        modifier = Modifier.size(12.dp),
      )
    }
  }
}
