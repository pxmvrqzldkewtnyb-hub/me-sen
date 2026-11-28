package com.example.ui.player

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nes.NesButton
import kotlin.math.hypot

/**
 * Low-latency multi-touch virtual NES gamepad.
 * Uses awaitPointerEventScope directly so touches register on initial Press with zero gesture slop delay,
 * supports rolling thumb across diagonals on the D-Pad and simultaneous B+A presses.
 */
@Composable
fun VirtualGamepad(
  opacity: Float,
  scale: Float,
  hapticEnabled: Boolean,
  isLandscape: Boolean,
  onMaskChanged: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  var dpadMask by remember { mutableIntStateOf(0) }
  var abMask by remember { mutableIntStateOf(0) }
  var sysMask by remember { mutableIntStateOf(0) }

  val currentOnMaskChanged by rememberUpdatedState(onMaskChanged)

  fun notifyCombined(newDpad: Int = dpadMask, newAb: Int = abMask, newSys: Int = sysMask) {
    dpadMask = newDpad
    abMask = newAb
    sysMask = newSys
    currentOnMaskChanged(newDpad or newAb or newSys)
  }

  val dpadSize = (156f * scale).dp
  val abWidth = (168f * scale).dp
  val abHeight = (130f * scale).dp
  val sysWidth = (152f * scale).dp

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    if (isLandscape) {
      // Landscape: ergonomic translucent side zones + bottom-center Select/Start
      DpadPad(
        activeMask = dpadMask,
        opacity = opacity,
        hapticEnabled = hapticEnabled,
        onMaskChange = { notifyCombined(newDpad = it) },
        modifier =
          Modifier.align(Alignment.BottomStart)
            .padding(start = 20.dp, bottom = 24.dp)
            .size(dpadSize)
            .testTag("virtual_dpad"),
      )

      SystemButtonsPad(
        activeMask = sysMask,
        opacity = opacity,
        hapticEnabled = hapticEnabled,
        onMaskChange = { notifyCombined(newSys = it) },
        modifier =
          Modifier.align(Alignment.BottomCenter)
            .padding(bottom = 16.dp)
            .size(width = sysWidth, height = 48.dp)
            .testTag("virtual_system_buttons"),
      )

      ActionButtonsPad(
        activeMask = abMask,
        opacity = opacity,
        hapticEnabled = hapticEnabled,
        onMaskChange = { notifyCombined(newAb = it) },
        modifier =
          Modifier.align(Alignment.BottomEnd)
            .padding(end = 20.dp, bottom = 24.dp)
            .size(width = abWidth, height = abHeight)
            .testTag("virtual_ab_buttons"),
      )
    } else {
      // Portrait: classic controller deck below screen
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp, vertical = 16.dp),
      ) {
        DpadPad(
          activeMask = dpadMask,
          opacity = opacity,
          hapticEnabled = hapticEnabled,
          onMaskChange = { notifyCombined(newDpad = it) },
          modifier =
            Modifier.align(Alignment.CenterStart)
              .size(dpadSize)
              .testTag("virtual_dpad"),
        )

        ActionButtonsPad(
          activeMask = abMask,
          opacity = opacity,
          hapticEnabled = hapticEnabled,
          onMaskChange = { notifyCombined(newAb = it) },
          modifier =
            Modifier.align(Alignment.CenterEnd)
              .size(width = abWidth, height = abHeight)
              .testTag("virtual_ab_buttons"),
        )

        Row(
          modifier = Modifier.align(Alignment.BottomCenter).padding(top = (156f * scale).dp),
          horizontalArrangement = Arrangement.Center,
        ) {
          SystemButtonsPad(
            activeMask = sysMask,
            opacity = opacity,
            hapticEnabled = hapticEnabled,
            onMaskChange = { notifyCombined(newSys = it) },
            modifier =
              Modifier.size(width = sysWidth, height = 48.dp)
                .testTag("virtual_system_buttons"),
          )
        }
      }
    }
  }
}

@Composable
private fun DpadPad(
  activeMask: Int,
  opacity: Float,
  hapticEnabled: Boolean,
  onMaskChange: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val view = LocalView.current
  val currentHaptic by rememberUpdatedState(hapticEnabled)
  val currentCallback by rememberUpdatedState(onMaskChange)

  Canvas(
    modifier =
      modifier
        .semantics { contentDescription = "Directional Pad" }
        .pointerInput(Unit) {
          var lastMask = 0
          awaitPointerEventScope {
            while (true) {
              val event = awaitPointerEvent()
              val cx = size.width * 0.5f
              val cy = size.height * 0.5f
              val deadZone = size.width * 0.12f
              var newMask = 0

              for (change in event.changes) {
                val active =
                  change.pressed &&
                    event.type != PointerEventType.Release &&
                    event.type != PointerEventType.Exit
                if (active) {
                  val dx = change.position.x - cx
                  val dy = change.position.y - cy
                  val dist = hypot(dx, dy)
                  if (dist > deadZone) {
                    val threshold = dist * 0.38f
                    if (dx < -threshold) newMask = newMask or NesButton.LEFT.mask
                    if (dx > threshold) newMask = newMask or NesButton.RIGHT.mask
                    if (dy < -threshold) newMask = newMask or NesButton.UP.mask
                    if (dy > threshold) newMask = newMask or NesButton.DOWN.mask
                  }
                }
                change.consume()
              }

              if (newMask != lastMask) {
                if (currentHaptic && (newMask and lastMask.inv()) != 0) {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                lastMask = newMask
                currentCallback(newMask)
              }
            }
          }
        },
  ) {
    val w = size.width
    val h = size.height
    val armW = w * 0.34f
    val armH = h * 0.34f
    val cx = w * 0.5f
    val cy = h * 0.5f

    val baseColor = Color(0xFF282B33).copy(alpha = opacity)
    val borderColor = Color(0xFF555B68).copy(alpha = opacity)
    val activeColor = Color(0xFFD9383A).copy(alpha = (opacity + 0.15f).coerceAtMost(1f))

    // Subtle outer circular guide
    drawCircle(
      color = Color(0xFF1A1C22).copy(alpha = opacity * 0.55f),
      radius = w * 0.48f,
    )

    // Vertical arm
    drawRoundRect(
      color = baseColor,
      topLeft = Offset(cx - armW * 0.5f, h * 0.05f),
      size = Size(armW, h * 0.90f),
      cornerRadius = CornerRadius(12f, 12f),
    )
    // Horizontal arm
    drawRoundRect(
      color = baseColor,
      topLeft = Offset(w * 0.05f, cy - armH * 0.5f),
      size = Size(w * 0.90f, armH),
      cornerRadius = CornerRadius(12f, 12f),
    )

    // Direction highlights
    if ((activeMask and NesButton.UP.mask) != 0) {
      drawRoundRect(
        color = activeColor,
        topLeft = Offset(cx - armW * 0.46f, h * 0.06f),
        size = Size(armW * 0.92f, h * 0.30f),
        cornerRadius = CornerRadius(10f, 10f),
      )
    }
    if ((activeMask and NesButton.DOWN.mask) != 0) {
      drawRoundRect(
        color = activeColor,
        topLeft = Offset(cx - armW * 0.46f, h * 0.64f),
        size = Size(armW * 0.92f, h * 0.30f),
        cornerRadius = CornerRadius(10f, 10f),
      )
    }
    if ((activeMask and NesButton.LEFT.mask) != 0) {
      drawRoundRect(
        color = activeColor,
        topLeft = Offset(w * 0.06f, cy - armH * 0.46f),
        size = Size(w * 0.30f, armH * 0.92f),
        cornerRadius = CornerRadius(10f, 10f),
      )
    }
    if ((activeMask and NesButton.RIGHT.mask) != 0) {
      drawRoundRect(
        color = activeColor,
        topLeft = Offset(w * 0.64f, cy - armH * 0.46f),
        size = Size(w * 0.30f, armH * 0.92f),
        cornerRadius = CornerRadius(10f, 10f),
      )
    }

    // Center pivot
    drawCircle(
      color = borderColor,
      radius = armW * 0.25f,
      style = Stroke(width = 2.5f),
    )
  }
}

@Composable
private fun ActionButtonsPad(
  activeMask: Int,
  opacity: Float,
  hapticEnabled: Boolean,
  onMaskChange: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val view = LocalView.current
  val currentHaptic by rememberUpdatedState(hapticEnabled)
  val currentCallback by rememberUpdatedState(onMaskChange)
  val textMeasurer = rememberTextMeasurer()

  Canvas(
    modifier =
      modifier
        .semantics { contentDescription = "A and B Action Buttons" }
        .pointerInput(Unit) {
          var lastMask = 0
          awaitPointerEventScope {
            while (true) {
              val event = awaitPointerEvent()
              val w = size.width.toFloat()
              val h = size.height.toFloat()
              val radius = (minOf(w * 0.24f, h * 0.38f)) * 1.28f
              val bCenter = Offset(w * 0.27f, h * 0.62f)
              val aCenter = Offset(w * 0.74f, h * 0.38f)

              var newMask = 0
              for (change in event.changes) {
                val active =
                  change.pressed &&
                    event.type != PointerEventType.Release &&
                    event.type != PointerEventType.Exit
                if (active) {
                  val pos = change.position
                  val distB = hypot(pos.x - bCenter.x, pos.y - bCenter.y)
                  val distA = hypot(pos.x - aCenter.x, pos.y - aCenter.y)
                  if (distB <= radius) newMask = newMask or NesButton.B.mask
                  if (distA <= radius) newMask = newMask or NesButton.A.mask
                }
                change.consume()
              }

              if (newMask != lastMask) {
                if (currentHaptic && (newMask and lastMask.inv()) != 0) {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                lastMask = newMask
                currentCallback(newMask)
              }
            }
          }
        },
  ) {
    val w = size.width
    val h = size.height
    val radius = minOf(w * 0.24f, h * 0.36f)
    val bCenter = Offset(w * 0.27f, h * 0.62f)
    val aCenter = Offset(w * 0.74f, h * 0.38f)

    val bPressed = (activeMask and NesButton.B.mask) != 0
    val aPressed = (activeMask and NesButton.A.mask) != 0

    drawActionCircle("B", bCenter, radius, bPressed, opacity, textMeasurer)
    drawActionCircle("A", aCenter, radius, aPressed, opacity, textMeasurer)
  }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawActionCircle(
  label: String,
  center: Offset,
  radius: Float,
  pressed: Boolean,
  opacity: Float,
  textMeasurer: androidx.compose.ui.text.TextMeasurer,
) {
  val fill =
    if (pressed) Color(0xFFE8484A).copy(alpha = (opacity + 0.2f).coerceAtMost(1f))
    else Color(0xFFB32628).copy(alpha = opacity)
  val border = Color(0xFFECEAE4).copy(alpha = opacity * 0.45f)

  drawCircle(color = fill, radius = radius, center = center)
  drawCircle(color = border, radius = radius, center = center, style = Stroke(width = 2.5f))

  val measured =
    textMeasurer.measure(
      text = label,
      style =
        TextStyle(
          color = Color.White.copy(alpha = (opacity + 0.15f).coerceAtMost(1f)),
          fontSize = 18.sp,
          fontWeight = FontWeight.Bold,
        ),
    )
  drawText(
    textLayoutResult = measured,
    topLeft =
      Offset(
        center.x - measured.size.width * 0.5f,
        center.y - measured.size.height * 0.5f,
      ),
  )
}

@Composable
private fun SystemButtonsPad(
  activeMask: Int,
  opacity: Float,
  hapticEnabled: Boolean,
  onMaskChange: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val view = LocalView.current
  val currentHaptic by rememberUpdatedState(hapticEnabled)
  val currentCallback by rememberUpdatedState(onMaskChange)
  val textMeasurer = rememberTextMeasurer()

  Canvas(
    modifier =
      modifier
        .semantics { contentDescription = "Select and Start Buttons" }
        .pointerInput(Unit) {
          var lastMask = 0
          awaitPointerEventScope {
            while (true) {
              val event = awaitPointerEvent()
              val w = size.width.toFloat()
              val h = size.height.toFloat()
              var newMask = 0
              for (change in event.changes) {
                val active =
                  change.pressed &&
                    event.type != PointerEventType.Release &&
                    event.type != PointerEventType.Exit
                if (active) {
                  val pos = change.position
                  if (pos.y in 0f..h) {
                    if (pos.x < w * 0.48f) {
                      newMask = newMask or NesButton.SELECT.mask
                    } else if (pos.x > w * 0.52f) {
                      newMask = newMask or NesButton.START.mask
                    }
                  }
                }
                change.consume()
              }
              if (newMask != lastMask) {
                if (currentHaptic && (newMask and lastMask.inv()) != 0) {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                lastMask = newMask
                currentCallback(newMask)
              }
            }
          }
        },
  ) {
    val w = size.width
    val h = size.height
    val pillW = w * 0.44f
    val pillH = minOf(h * 0.60f, 30.dp.toPx())
    val top = (h - pillH) * 0.5f

    drawSystemPill(
      label = "SELECT",
      topLeft = Offset(0f, top),
      size = Size(pillW, pillH),
      pressed = (activeMask and NesButton.SELECT.mask) != 0,
      opacity = opacity,
      textMeasurer = textMeasurer,
    )
    drawSystemPill(
      label = "START",
      topLeft = Offset(w - pillW, top),
      size = Size(pillW, pillH),
      pressed = (activeMask and NesButton.START.mask) != 0,
      opacity = opacity,
      textMeasurer = textMeasurer,
    )
  }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSystemPill(
  label: String,
  topLeft: Offset,
  size: Size,
  pressed: Boolean,
  opacity: Float,
  textMeasurer: androidx.compose.ui.text.TextMeasurer,
) {
  val fill =
    if (pressed) Color(0xFFD9383A).copy(alpha = (opacity + 0.15f).coerceAtMost(1f))
    else Color(0xFF2D313A).copy(alpha = opacity)

  drawRoundRect(
    color = fill,
    topLeft = topLeft,
    size = size,
    cornerRadius = CornerRadius(size.height * 0.5f, size.height * 0.5f),
  )

  val measured =
    textMeasurer.measure(
      text = label,
      style =
        TextStyle(
          color = Color(0xFFECEAE4).copy(alpha = (opacity + 0.15f).coerceAtMost(1f)),
          fontSize = 10.sp,
          fontWeight = FontWeight.SemiBold,
          letterSpacing = 0.8.sp,
        ),
    )
  drawText(
    textLayoutResult = measured,
    topLeft =
      Offset(
        topLeft.x + (size.width - measured.size.width) * 0.5f,
        topLeft.y + (size.height - measured.size.height) * 0.5f,
      ),
  )
}
