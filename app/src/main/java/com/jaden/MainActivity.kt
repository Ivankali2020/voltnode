package com.jaden

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import com.jaden.ui.VoltNodeApp
import com.jaden.widget.VoltWidgetProvider

class MainActivity : ComponentActivity() {
  private val widgetConnectTrigger = mutableIntStateOf(0)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    handleWidgetIntent(intent)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
    )
    setContent {
      VoltNodeApp(widgetConnectTrigger = widgetConnectTrigger.intValue)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleWidgetIntent(intent)
  }

  private fun handleWidgetIntent(intent: Intent?) {
    if (intent?.action == VoltWidgetProvider.ACTION_WIDGET_CONNECT) {
      intent.action = Intent.ACTION_MAIN
      widgetConnectTrigger.intValue += 1
    }
  }
}
