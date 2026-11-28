package com.example.ui.player

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun NesSurfaceView(
  modifier: Modifier = Modifier,
  contentDescriptionText: String,
  onSurfaceReady: (SurfaceHolder, Int, Int) -> Unit,
  onSurfaceResized: (Int, Int) -> Unit,
  onSurfaceDestroyed: (SurfaceHolder) -> Unit,
) {
  AndroidView(
    modifier = modifier.semantics { contentDescription = contentDescriptionText },
    factory = { context ->
      SurfaceView(context).apply {
        keepScreenOn = true
        holder.addCallback(
          object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
              onSurfaceReady(holder, width, height)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
              onSurfaceResized(w, h)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
              onSurfaceDestroyed(holder)
            }
          }
        )
      }
    },
  )
}
