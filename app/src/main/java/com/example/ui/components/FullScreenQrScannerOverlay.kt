package com.example.ui.components

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PureBlack
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

@Composable
fun FullScreenQrScannerOverlay(
  onQrDetected: (String) -> Unit,
  onScanError: (String) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onClose)

  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var detectedOnce by remember { mutableStateOf(false) }
  var torchEnabled by remember { mutableStateOf(false) }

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

  val galleryPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri == null || detectedOnce) return@rememberLauncherForActivityResult
      decodeQrFromImageUri(
        context = context,
        imageUri = uri,
        onDecoded = { rawQr ->
          if (!detectedOnce) {
            detectedOnce = true
            onQrDetected(rawQr)
          }
        },
        onError = { msg -> onScanError(msg) },
      )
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
      runCatching { cameraController.enableTorch(false) }
      cameraController.clearImageAnalysisAnalyzer()
      cameraController.unbind()
      barcodeScanner.close()
    }
  }

  val infiniteTransition = rememberInfiniteTransition(label = "qr_scanner_beam")
  val scanProgress by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1750, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "qr_scanner_line_progress",
    )

  Box(modifier = modifier.fillMaxSize().background(PureBlack).testTag("fullscreen_qr_scanner")) {
    AndroidView(
      factory = { ctx ->
        PreviewView(ctx).apply {
          implementationMode = PreviewView.ImplementationMode.COMPATIBLE
          scaleType = PreviewView.ScaleType.FILL_CENTER
          controller = cameraController
        }
      },
      modifier = Modifier.fillMaxSize(),
    )

    // Minimal square line box + scanner line animation
    Canvas(modifier = Modifier.fillMaxSize()) {
      val boxSize = (minOf(size.width, size.height) * 0.68f).coerceAtLeast(160f)
      val left = (size.width - boxSize) / 2f
      val top = (size.height - boxSize) / 2f
      val right = left + boxSize
      val bottom = top + boxSize

      // Translucent outer mask leaving the square cutout completely clear
      val scrimPath =
        Path().apply {
          fillType = PathFillType.EvenOdd
          addRect(Rect(0f, 0f, size.width, size.height))
          addRect(Rect(left, top, right, bottom))
        }
      drawPath(path = scrimPath, color = PureBlack.copy(alpha = 0.62f))

      // Clean square line box only
      val lineStrokePx = 2.dp.toPx()
      drawRect(
        color = ElectricYellow,
        topLeft = Offset(left, top),
        size = Size(boxSize, boxSize),
        style = Stroke(width = lineStrokePx),
      )

      // Animated scanner line & subtle vertical beam glow clipped to the square box
      clipRect(left = left, top = top, right = right, bottom = bottom) {
        val beamPad = 6.dp.toPx()
        val scanY = top + beamPad + (boxSize - beamPad * 2f) * scanProgress
        val glowHalfHeight = 22.dp.toPx()

        drawRect(
          brush =
            Brush.verticalGradient(
              colors =
                listOf(
                  Color.Transparent,
                  ElectricYellow.copy(alpha = 0.28f),
                  Color.Transparent,
                ),
              startY = scanY - glowHalfHeight,
              endY = scanY + glowHalfHeight,
            ),
          topLeft = Offset(left, scanY - glowHalfHeight),
          size = Size(boxSize, glowHalfHeight * 2f),
        )

        drawLine(
          color = ElectricYellow,
          start = Offset(left, scanY),
          end = Offset(right, scanY),
          strokeWidth = 2.5.dp.toPx(),
        )
      }
    }

    // Top edge action buttons (Torch + Close) respecting status bar / notch
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .align(Alignment.TopCenter)
          .statusBarsPadding()
          .padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ScannerControlButton(
        onClick = {
          val next = !torchEnabled
          torchEnabled = next
          runCatching { cameraController.enableTorch(next) }
        },
        modifier = Modifier.testTag("qr_scanner_torch_button"),
      ) {
        Icon(
          imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
          contentDescription = if (torchEnabled) "Turn off flashlight" else "Turn on flashlight",
          tint = if (torchEnabled) ElectricYellow else Color.White,
          modifier = Modifier.size(22.dp),
        )
      }

      ScannerControlButton(
        onClick = onClose,
        modifier = Modifier.testTag("close_qr_scanner_button"),
      ) {
        Icon(
          imageVector = Icons.Default.Close,
          contentDescription = "Close QR scanner",
          tint = Color.White,
          modifier = Modifier.size(22.dp),
        )
      }
    }

    // Bottom edge gallery QR picker respecting system navigation bar
    Row(
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(bottom = 24.dp),
      horizontalArrangement = Arrangement.Center,
    ) {
      Row(
        modifier =
          Modifier.minimumInteractiveComponentSize()
            .background(PureBlack.copy(alpha = 0.85f))
            .border(BorderStroke(1.5.dp, ElectricYellow))
            .clickable {
              galleryPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            }
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag("fullscreen_qr_gallery_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Default.Image,
          contentDescription = null,
          tint = ElectricYellow,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = "QR IMAGE",
          style = MaterialTheme.typography.labelLarge,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = ElectricYellow,
        )
      }
    }
  }
}

@Composable
private fun ScannerControlButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Box(
    modifier =
      modifier
        .minimumInteractiveComponentSize()
        .size(48.dp)
        .background(PureBlack.copy(alpha = 0.72f))
        .border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.65f)))
        .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
    content = { content() },
  )
}

internal fun decodeQrFromImageUri(
  context: Context,
  imageUri: Uri,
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
