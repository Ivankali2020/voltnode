package com.example.ui.components

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.remote.V2RayConfigParser
import com.example.domain.model.GeoRegionHelper
import com.example.domain.model.ServerNode
import com.example.ui.CustomImportUiState
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.HazardRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalGreen
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomConfigImportSheet(
  importState: CustomImportUiState,
  onImportRawText: (String) -> Unit,
  onResetState: () -> Unit,
  onConnectServer: (ServerNode) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val brutal = LocalBrutalPalette.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  var activeTab by remember { mutableIntStateOf(0) } // 0 = Clipboard / URI, 1 = QR Scan
  var uriInput by remember { mutableStateOf("") }
  var localHint by remember { mutableStateOf<String?>(null) }

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    )
  }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasCameraPermission = granted
      if (!granted) {
        localHint = "Camera permission denied. Pick a QR image or paste from clipboard."
      } else {
        localHint = null
      }
    }

  val qrImagePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      localHint = "Decoding QR image..."
      decodeQrFromImageUri(
        context = context,
        imageUri = uri,
        onDecoded = { rawQr ->
          uriInput = rawQr
          localHint = "QR decoded. Checking latency..."
          activeTab = 0
          onImportRawText(rawQr)
        },
        onError = { msg -> localHint = msg },
      )
    }

  val previewConfigs = remember(uriInput) {
    if (uriInput.isBlank()) emptyList()
    else V2RayConfigParser.parseSubscriptionPayload(uriInput, maxConfigs = 20)
  }
  val isSubscriptionUrl = remember(uriInput) {
    val trimmed = uriInput.trim()
    (trimmed.startsWith("https://", ignoreCase = true) ||
      trimmed.startsWith("http://", ignoreCase = true)) && !trimmed.contains('\n')
  }

  ModalBottomSheet(
    onDismissRequest = {
      onResetState()
      onDismiss()
    },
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
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "ADD CUSTOM CONFIG",
            style = MaterialTheme.typography.headlineMedium,
            color = brutal.accentText,
          )
          Text(
            text = "QR CODE • CLIPBOARD • VMESS / VLESS / TROJAN / SS",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = {
            onResetState()
            onDismiss()
          },
          modifier = Modifier.testTag("close_import_sheet_button"),
        ) {
          Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Close custom config sheet",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      // Mode Toggle Tabs
      Row(
        modifier = Modifier.fillMaxWidth().border(BrutalBorderWidth, brutal.cardBorder),
      ) {
        ImportTabCell(
          title = "CLIPBOARD / URI",
          selected = activeTab == 0,
          onClick = { activeTab = 0 },
          modifier = Modifier.weight(1f).testTag("import_tab_clipboard"),
        )
        ImportTabCell(
          title = "QR CODE",
          selected = activeTab == 1,
          onClick = { activeTab = 1 },
          modifier = Modifier.weight(1f).testTag("import_tab_qr"),
        )
      }

      if (activeTab == 0) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          BrutalButton(
            label = "PASTE CLIPBOARD",
            onClick = {
              onResetState()
              val clip = readClipboardText(context)
              if (clip.isNullOrBlank()) {
                localHint = "Clipboard is empty. Copy a vmess://, vless://, trojan://, ss://, or https:// subscription link first."
              } else {
                uriInput = clip
                val trimmedClip = clip.trim()
                val looksLikeUrl =
                  (trimmedClip.startsWith("https://", ignoreCase = true) ||
                    trimmedClip.startsWith("http://", ignoreCase = true)) &&
                    !trimmedClip.contains('\n')
                val count = V2RayConfigParser.parseSubscriptionPayload(clip, maxConfigs = 20).size
                localHint =
                  when {
                    count > 0 -> "Clipboard pasted: $count valid config(s) detected."
                    looksLikeUrl -> "Subscription URL pasted. Tap Ping & Import to fetch & test nodes."
                    else -> "Clipboard pasted, but no supported V2Ray URI or URL detected yet."
                  }
              }
            },
            fillWidth = true,
            backgroundColor = ElectricYellow,
            contentColor = PureBlack,
            borderColor = brutal.cardBorder,
            shadowColor = brutal.hardShadow,
            modifier = Modifier.weight(1f).testTag("paste_clipboard_button"),
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.ContentPaste,
                contentDescription = null,
                tint = PureBlack,
              )
            },
          )

          BrutalButton(
            label = "QR IMAGE",
            onClick = {
              onResetState()
              qrImagePickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            fillWidth = true,
            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            borderColor = brutal.cardBorder,
            shadowColor = brutal.hardShadow,
            modifier = Modifier.weight(1f).testTag("pick_qr_image_button"),
            leadingIcon = {
              Icon(
                imageVector = Icons.Default.Image,
                contentDescription = null,
                tint = brutal.accentText,
              )
            },
          )
        }

        OutlinedTextField(
          value = uriInput,
          onValueChange = {
            uriInput = it
            localHint = null
            if (importState !is CustomImportUiState.Idle) onResetState()
          },
          label = {
            Text(
              text = "V2RAY URI, BASE64 OR SUBSCRIPTION URL",
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFamily,
            )
          },
          placeholder = {
            Text(
              text = "vless://..., vmess://... or https://sub-link",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          },
          minLines = 3,
          maxLines = 5,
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
          modifier = Modifier.fillMaxWidth().testTag("custom_uri_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          BrutalBadge(
            text =
              when {
                previewConfigs.isNotEmpty() ->
                  "${previewConfigs.size} VALID (${previewConfigs.first().protocol.label})"
                isSubscriptionUrl -> "SUBSCRIPTION URL READY"
                else -> "AWAITING VALID URI"
              },
            backgroundColor =
              if (previewConfigs.isNotEmpty() || isSubscriptionUrl) SignalGreen
              else MaterialTheme.colorScheme.surfaceVariant,
            contentColor =
              if (previewConfigs.isNotEmpty() || isSubscriptionUrl) PureBlack
              else MaterialTheme.colorScheme.onSurfaceVariant,
            borderColor = brutal.cardBorder,
          )
          if (uriInput.isNotBlank()) {
            Text(
              text = "CLEAR",
              style = MaterialTheme.typography.labelMedium,
              fontFamily = JetBrainsMonoFamily,
              fontWeight = FontWeight.Bold,
              color = HazardRed,
              modifier =
                Modifier.clickable {
                    uriInput = ""
                    localHint = null
                    onResetState()
                  }
                  .minimumInteractiveComponentSize()
                  .padding(horizontal = 8.dp),
            )
          }
        }

        BrutalButton(
          label = "PING & IMPORT CUSTOM CONFIG",
          onClick = { onImportRawText(uriInput) },
          enabled =
            (previewConfigs.isNotEmpty() || isSubscriptionUrl) &&
              importState !is CustomImportUiState.Importing,
          fillWidth = true,
          backgroundColor = ElectricYellow,
          contentColor = PureBlack,
          borderColor = brutal.cardBorder,
          shadowColor = brutal.hardShadow,
          modifier = Modifier.fillMaxWidth().testTag("import_custom_submit_button"),
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.Bolt,
              contentDescription = null,
              tint = PureBlack,
            )
          },
        )
      } else {
        // QR Code Scanner Tab (Camera + Photo Picker)
        if (hasCameraPermission) {
          QrCameraScannerBox(
            onQrDetected = { rawQr ->
              uriInput = rawQr
              localHint = "QR code scanned. Probing latency..."
              activeTab = 0
              onImportRawText(rawQr)
            },
            onScanError = { msg -> localHint = msg },
          )
        } else {
          BrutalCard(
            backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            borderColor = brutal.cardBorder,
            shadowColor = brutal.hardShadow,
            contentPadding = PaddingValues(14.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text(
                text = "CAMERA QR SCANNER",
                style = MaterialTheme.typography.titleMedium,
                color = brutal.accentText,
              )
              Text(
                text = "Grant camera access to scan V2Ray QR codes live, or pick a saved QR screenshot.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              BrutalButton(
                label = "ENABLE CAMERA FOR QR",
                onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                fillWidth = true,
                backgroundColor = ElectricYellow,
                contentColor = PureBlack,
                borderColor = brutal.cardBorder,
                shadowColor = brutal.hardShadow,
                modifier = Modifier.fillMaxWidth().testTag("grant_camera_qr_button"),
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Default.QrCodeScanner,
                    contentDescription = null,
                    tint = PureBlack,
                  )
                },
              )
            }
          }
        }

        BrutalButton(
          label = "PICK QR IMAGE FROM GALLERY",
          onClick = {
            onResetState()
            qrImagePickerLauncher.launch(
              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
          },
          fillWidth = true,
          backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
          contentColor = MaterialTheme.colorScheme.onSurface,
          borderColor = brutal.cardBorder,
          shadowColor = brutal.hardShadow,
          modifier = Modifier.fillMaxWidth().testTag("scan_qr_gallery_button"),
          leadingIcon = {
            Icon(
              imageVector = Icons.Default.Image,
              contentDescription = null,
              tint = brutal.accentText,
            )
          },
        )
      }

      if (!localHint.isNullOrBlank()) {
        Text(
          text = localHint.orEmpty(),
          style = MaterialTheme.typography.bodyMedium,
          color = brutal.accentText,
        )
      }

      when (importState) {
        is CustomImportUiState.Importing -> {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "TESTING FACEBOOK REACHABILITY VIA XRAY...",
              style = MaterialTheme.typography.labelLarge,
              fontFamily = JetBrainsMonoFamily,
              color = brutal.accentText,
            )
            LinearProgressIndicator(
              modifier = Modifier.fillMaxWidth().height(8.dp).border(1.5.dp, PureBlack),
              color = ElectricYellow,
              trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
          }
        }
        is CustomImportUiState.Error -> {
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .background(HazardRed)
                .border(BrutalBorderWidth, PureBlack)
                .padding(12.dp)
          ) {
            Text(
              text = importState.message,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Bold,
              color = Color.White,
            )
          }
        }
        is CustomImportUiState.Success -> {
          val firstNode = importState.imported.firstOrNull()
          BrutalCard(
            backgroundColor = SignalGreen,
            borderColor = PureBlack,
            shadowColor = PureBlack,
            contentPadding = PaddingValues(12.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text =
                  "FACEBOOK OK: ${importState.imported.size} CUSTOM NODE(S)" +
                    (if (importState.rejectedDeadCount > 0) " • ${importState.rejectedDeadCount} FAILED" else ""),
                style = MaterialTheme.typography.labelLarge,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                color = PureBlack,
              )
              if (firstNode != null) {
                Text(
                  text =
                    "${GeoRegionHelper.flagEmojiFor(firstNode.countryCode)} ${firstNode.remark} (FB ${firstNode.latencyMs}ms)",
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = FontWeight.Bold,
                  color = PureBlack,
                )
                BrutalButton(
                  label = "CONNECT TO CUSTOM NODE",
                  onClick = {
                    onConnectServer(firstNode)
                    onResetState()
                    onDismiss()
                  },
                  fillWidth = true,
                  backgroundColor = PureBlack,
                  contentColor = ElectricYellow,
                  borderColor = PureBlack,
                  shadowColor = PureBlack,
                  modifier = Modifier.fillMaxWidth().testTag("connect_imported_custom_button"),
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Default.Bolt,
                      contentDescription = null,
                      tint = ElectricYellow,
                    )
                  },
                )
              }
            }
          }
        }
        CustomImportUiState.Idle -> Unit
      }

      Spacer(modifier = Modifier.height(4.dp))
    }
  }
}

@Composable
private fun ImportTabCell(
  title: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .height(48.dp)
        .background(if (selected) ElectricYellow else MaterialTheme.colorScheme.surfaceVariant)
        .clickable(onClick = onClick)
        .minimumInteractiveComponentSize()
        .padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelLarge,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.Bold,
      color = if (selected) PureBlack else MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun QrCameraScannerBox(
  onQrDetected: (String) -> Unit,
  onScanError: (String) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var detectedOnce by remember { mutableStateOf(false) }

  val barcodeScanner = remember {
    val options =
      BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    BarcodeScanning.getClient(options)
  }

  val cameraController = remember {
    LifecycleCameraController(context).apply {
      cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    }
  }

  DisposableEffect(lifecycleOwner) {
    val executor = ContextCompat.getMainExecutor(context)
    cameraController.setImageAnalysisAnalyzer(
      executor,
      MlKitAnalyzer(
        listOf(barcodeScanner),
        CameraController.COORDINATE_SYSTEM_VIEW_REFERENCED,
        executor,
      ) { result ->
        if (detectedOnce) return@MlKitAnalyzer
        val err = result?.getThrowable(barcodeScanner)
        if (err != null) {
          onScanError(err.message ?: "QR scanner error")
          return@MlKitAnalyzer
        }
        val rawValue =
          result?.getValue(barcodeScanner)?.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
        if (!rawValue.isNullOrBlank()) {
          detectedOnce = true
          onQrDetected(rawValue.trim())
        }
      },
    )
    cameraController.bindToLifecycle(lifecycleOwner)

    onDispose {
      cameraController.clearImageAnalysisAnalyzer()
      cameraController.unbind()
      barcodeScanner.close()
    }
  }

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .height(230.dp)
        .background(PureBlack)
        .border(BrutalBorderWidth, ElectricYellow)
  ) {
    AndroidView(
      factory = { ctx ->
        PreviewView(ctx).apply {
          implementationMode = PreviewView.ImplementationMode.COMPATIBLE
          controller = cameraController
        }
      },
      modifier = Modifier.fillMaxSize(),
    )

    // Minimal Brutalist viewfinder reticle
    Box(
      modifier =
        Modifier.size(150.dp)
          .align(Alignment.Center)
          .border(2.dp, ElectricYellow)
    )

    Box(
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .padding(bottom = 8.dp)
          .background(PureBlack.copy(alpha = 0.82f))
          .border(1.dp, ElectricYellow)
          .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
      Text(
        text = "ALIGN V2RAY QR INSIDE FRAME",
        style = MaterialTheme.typography.labelSmall,
        fontFamily = JetBrainsMonoFamily,
        color = ElectricYellow,
      )
    }
  }
}

private fun decodeQrFromImageUri(
  context: Context,
  imageUri: android.net.Uri,
  onDecoded: (String) -> Unit,
  onError: (String) -> Unit,
) {
  val scanner =
    BarcodeScanning.getClient(
      BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    )
  try {
    val image = InputImage.fromFilePath(context, imageUri)
    scanner
      .process(image)
      .addOnSuccessListener { barcodes ->
        val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue?.trim()
        if (raw.isNullOrBlank()) {
          onError("No QR code found in selected image.")
        } else {
          onDecoded(raw)
        }
        scanner.close()
      }
      .addOnFailureListener { e ->
        onError(e.message ?: "Unable to read QR code from image.")
        scanner.close()
      }
  } catch (t: Throwable) {
    scanner.close()
    onError(t.message ?: "Failed to open selected image.")
  }
}

private fun readClipboardText(context: Context): String? {
  val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
  val clip = clipboard.primaryClip ?: return null
  if (clip.itemCount <= 0) return null
  return clip.getItemAt(0).coerceToText(context)?.toString()?.trim()
}
