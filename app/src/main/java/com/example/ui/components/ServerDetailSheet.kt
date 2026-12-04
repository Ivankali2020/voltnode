package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.ServerNode
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.HazardRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDetailSheet(
  server: ServerNode,
  xrayJson: String,
  onDismiss: () -> Unit,
  onConnect: (ServerNode) -> Unit,
  onDeleteCustom: (() -> Unit)? = null,
  onCopiedMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val brutal = LocalBrutalPalette.current

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    shape = RoundedCornerShape(0.dp),
    dragHandle = null,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .border(BorderStroke(2.dp, MaterialTheme.colorScheme.outline))
          .padding(20.dp)
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          BrutalBadge(
            text = "${GeoRegionHelper.flagEmojiFor(server.countryCode)} ${server.countryCode}",
            backgroundColor = ElectricYellow,
            contentColor = PureBlack,
          )
          BrutalBadge(
            text = server.protocol.label,
            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            borderColor = MaterialTheme.colorScheme.outline,
          )
          if (server.isCustom) {
            BrutalBadge(
              text = "CUSTOM",
              backgroundColor = ElectricYellow,
              contentColor = PureBlack,
            )
          }
          LatencyBadge(latencyMs = server.latencyMs)
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("close_detail_sheet_button"),
        ) {
          Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Close server details",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      Text(
        text = server.remark,
        style = MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      Column(
        modifier =
          Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        DetailSpecRow("HOST", "${server.host}:${server.port}")
        DetailSpecRow("RESOLVED IP", server.resolvedIp.ifBlank { "Domain Relay" })
        DetailSpecRow("COUNTRY", "${server.countryName} (${server.regionGroup.shortCode})")
        DetailSpecRow(
          "TRANSPORT",
          "${server.transport.uppercase()} / ${server.tlsSecurity.uppercase()}",
        )
        if (server.sni.isNotBlank()) {
          DetailSpecRow("SNI / HOST", server.sni)
        }
      }

      Text(
        text = "XRAY-CORE JSON PROFILE",
        style = MaterialTheme.typography.labelLarge,
        color = brutal.accentText,
      )

      Box(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = 180.dp)
            .background(MaterialTheme.colorScheme.background)
            .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
            .padding(10.dp)
            .verticalScroll(rememberScrollState())
      ) {
        Text(
          text = xrayJson,
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        BrutalButton(
          label = "COPY URI",
          onClick = {
            copyToClipboard(context, "V2Ray URI", server.rawUri)
            onCopiedMessage("Copied raw ${server.protocol.label} URI")
          },
          fillWidth = true,
          backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
          contentColor = MaterialTheme.colorScheme.onSurface,
          borderColor = MaterialTheme.colorScheme.outline,
          shadowColor = brutal.hardShadow,
          modifier = Modifier.weight(1f).testTag("copy_raw_uri_button"),
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.ContentCopy,
              contentDescription = null,
              tint = brutal.accentText,
            )
          },
        )
        BrutalButton(
          label = "COPY JSON",
          onClick = {
            copyToClipboard(context, "Xray JSON", xrayJson)
            onCopiedMessage("Copied Xray-core JSON profile")
          },
          fillWidth = true,
          backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
          contentColor = MaterialTheme.colorScheme.onSurface,
          borderColor = MaterialTheme.colorScheme.outline,
          shadowColor = brutal.hardShadow,
          modifier = Modifier.weight(1f).testTag("copy_xray_json_button"),
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.ContentCopy,
              contentDescription = null,
              tint = brutal.accentText,
            )
          },
        )
      }

      BrutalButton(
        label = "CONNECT TO THIS NODE",
        onClick = {
          onConnect(server)
          onDismiss()
        },
        fillWidth = true,
        backgroundColor = ElectricYellow,
        contentColor = PureBlack,
        borderColor = PureBlack,
        shadowColor = brutal.hardShadow,
        modifier = Modifier.fillMaxWidth().testTag("detail_connect_button"),
        leadingIcon = {
          Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null,
            tint = PureBlack,
          )
        },
      )

      if (server.isCustom && onDeleteCustom != null) {
        BrutalButton(
          label = "DELETE CUSTOM NODE",
          onClick = {
            onDeleteCustom()
            onDismiss()
          },
          fillWidth = true,
          backgroundColor = HazardRed,
          contentColor = Color.White,
          borderColor = PureBlack,
          shadowColor = brutal.hardShadow,
          modifier = Modifier.fillMaxWidth().testTag("delete_custom_server_button"),
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.Delete,
              contentDescription = null,
              tint = Color.White,
            )
          },
        )
      }

      Spacer(modifier = Modifier.height(4.dp))
    }
  }
}

@Composable
private fun DetailSpecRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      fontFamily = JetBrainsMonoFamily,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
  val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
  clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
