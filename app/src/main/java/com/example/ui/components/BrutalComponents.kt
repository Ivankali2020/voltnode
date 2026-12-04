package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElectricYellow
import com.example.ui.theme.HazardRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalBrutalPalette
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.WarmAmber

val BrutalBorderWidth = 2.dp
val BrutalShadowOffset = 4.dp

@Composable
fun BrutalCard(
  modifier: Modifier = Modifier,
  backgroundColor: Color = MaterialTheme.colorScheme.surface,
  borderColor: Color = LocalBrutalPalette.current.cardBorder,
  shadowColor: Color = LocalBrutalPalette.current.hardShadow,
  borderWidth: Dp = BrutalBorderWidth,
  shadowOffset: Dp = BrutalShadowOffset,
  fillWidth: Boolean = true,
  onClick: (() -> Unit)? = null,
  contentPadding: PaddingValues = PaddingValues(16.dp),
  content: @Composable BoxScope.() -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val pressOffset by
    animateDpAsState(
      targetValue = if (isPressed && onClick != null) shadowOffset else 0.dp,
      animationSpec = spring(stiffness = 750f),
      label = "brutal_card_press",
    )

  val widthMod = if (fillWidth) Modifier.fillMaxWidth() else Modifier

  Box(
    modifier = modifier.then(widthMod).padding(end = shadowOffset, bottom = shadowOffset),
    propagateMinConstraints = true,
  ) {
    if (shadowOffset > 0.dp) {
      Box(
        modifier =
          Modifier.matchParentSize()
            .offset(x = shadowOffset, y = shadowOffset)
            .background(shadowColor)
      )
    }

    val clickModifier =
      if (onClick != null) {
        Modifier.minimumInteractiveComponentSize()
          .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
      } else {
        Modifier
      }

    Box(
      modifier =
        widthMod
          .offset(x = pressOffset, y = pressOffset)
          .background(backgroundColor, RoundedCornerShape(0.dp))
          .border(BorderStroke(borderWidth, borderColor), RoundedCornerShape(0.dp))
          .then(clickModifier)
          .padding(contentPadding),
      content = content,
    )
  }
}

@Composable
fun BrutalButton(
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  fillWidth: Boolean = false,
  backgroundColor: Color = MaterialTheme.colorScheme.primary,
  contentColor: Color = MaterialTheme.colorScheme.onPrimary,
  borderColor: Color = PureBlack,
  shadowColor: Color = LocalBrutalPalette.current.hardShadow,
  leadingIcon: (@Composable () -> Unit)? = null,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val shadowOffset = BrutalShadowOffset
  val pressOffset by
    animateDpAsState(
      targetValue = if (isPressed && enabled) shadowOffset else 0.dp,
      animationSpec = spring(stiffness = 800f),
      label = "brutal_btn_press",
    )

  val brutal = LocalBrutalPalette.current
  val effectiveBg = if (enabled) backgroundColor else MaterialTheme.colorScheme.surfaceVariant
  val effectiveFg = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
  val effectiveBorder = if (enabled) borderColor else brutal.cardBorder
  val widthMod = if (fillWidth) Modifier.fillMaxWidth() else Modifier

  Box(
    modifier = modifier.then(widthMod).padding(end = shadowOffset, bottom = shadowOffset),
    propagateMinConstraints = true,
  ) {
    Box(
      modifier =
        Modifier.matchParentSize()
          .offset(x = shadowOffset, y = shadowOffset)
          .background(shadowColor)
    )
    Surface(
      onClick = onClick,
      enabled = enabled,
      interactionSource = interactionSource,
      color = effectiveBg,
      contentColor = effectiveFg,
      shape = RoundedCornerShape(0.dp),
      border = BorderStroke(BrutalBorderWidth, effectiveBorder),
      modifier =
        widthMod
          .height(48.dp)
          .offset(x = pressOffset, y = pressOffset)
          .minimumInteractiveComponentSize(),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
      ) {
        if (leadingIcon != null) {
          leadingIcon()
          Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
          text = label.uppercase(),
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = effectiveFg,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
fun BrutalBadge(
  text: String,
  backgroundColor: Color,
  contentColor: Color,
  borderColor: Color = PureBlack,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .background(backgroundColor)
        .border(1.5.dp, borderColor)
        .padding(horizontal = 8.dp, vertical = 4.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = text.uppercase(),
      style = MaterialTheme.typography.labelSmall,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.Bold,
      color = contentColor,
    )
  }
}

@Composable
fun LatencyBadge(
  latencyMs: Int,
  modifier: Modifier = Modifier,
  isChecking: Boolean = false,
  onClick: (() -> Unit)? = null,
) {
  val (bg, fg) =
    when {
      isChecking -> ElectricYellow to PureBlack
      latencyMs <= 0 -> HazardRed to Color.White
      latencyMs < 120 -> SignalGreen to PureBlack
      latencyMs < 280 -> WarmAmber to PureBlack
      else -> HazardRed to Color.White
    }

  val badgeContent: @Composable () -> Unit = {
    Row(
      modifier =
        Modifier.background(bg)
          .border(1.5.dp, PureBlack)
          .padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (isChecking) {
        val spin = rememberInfiniteTransition(label = "ping_badge_spin")
        val angle by
          spin.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec =
              infiniteRepeatable(
                animation = tween(durationMillis = 700, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
              ),
            label = "ping_spin_angle",
          )
        Icon(
          imageVector = Icons.Default.Refresh,
          contentDescription = "Checking latency",
          tint = fg,
          modifier = Modifier.size(12.dp).graphicsLayer { rotationZ = angle },
        )
        Text(
          text = "PING",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = fg,
        )
      } else {
        val label = if (latencyMs <= 0) "-1 MS" else "$latencyMs MS"
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = fg,
        )
      }
    }
  }

  if (onClick != null) {
    Box(
      modifier =
        modifier
          .minimumInteractiveComponentSize()
          .clickable(enabled = !isChecking, onClick = onClick),
      contentAlignment = Alignment.Center,
    ) {
      badgeContent()
    }
  } else {
    Box(modifier = modifier) { badgeContent() }
  }
}

@Composable
fun StatusDot(color: Color, size: Dp = 10.dp) {
  Box(modifier = Modifier.size(size).background(color).border(1.5.dp, PureBlack))
}
