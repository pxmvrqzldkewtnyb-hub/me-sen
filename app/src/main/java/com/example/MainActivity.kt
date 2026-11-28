package com.example

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.NesLiteApp
import com.example.ui.NesViewModel
import com.example.ui.theme.NesLiteTheme

class MainActivity : ComponentActivity() {
  private val nesViewModel: NesViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      NesLiteTheme {
        NesLiteApp(viewModel = nesViewModel)
      }
    }
  }

  override fun onPause() {
    super.onPause()
    if (nesViewModel.playState.value.isActive && !nesViewModel.playState.value.isPaused) {
      nesViewModel.setPaused(true)
    }
  }

  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    val state = nesViewModel.playState.value
    if (state.isActive && !state.isPaused && nesViewModel.handleKeyEvent(event)) {
      return true
    }
    return super.dispatchKeyEvent(event)
  }

  override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
    val state = nesViewModel.playState.value
    if (state.isActive && !state.isPaused && nesViewModel.handleMotionEvent(ev)) {
      return true
    }
    return super.dispatchGenericMotionEvent(ev)
  }
}
