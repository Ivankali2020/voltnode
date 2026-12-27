package com.jaden.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.jaden.MainActivity
import com.jaden.R
import com.jaden.data.repository.ServerRepository
import com.jaden.vpn.TunnelRuntime
import com.jaden.vpn.TunnelState
import com.jaden.vpn.VoltVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class VoltWidgetProvider : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    val pendingResult = goAsync()
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
      try {
        updateWidgets(appContext, appWidgetManager, appWidgetIds)
      } finally {
        pendingResult.finish()
      }
    }
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    val appContext = context.applicationContext
    when (intent.action) {
      ACTION_TOGGLE_VPN -> handleToggleClick(appContext)
      ACTION_REFRESH -> {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
          try {
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, VoltWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
              updateWidgets(appContext, manager, ids)
            }
          } finally {
            pendingResult.finish()
          }
        }
      }
    }
  }

  private fun handleToggleClick(context: Context) {
    val state = TunnelRuntime.state.value
    when (state) {
      is TunnelState.Connected,
      is TunnelState.Connecting -> {
        val disconnectIntent =
          Intent(context, VoltVpnService::class.java).apply {
            action = VoltVpnService.ACTION_DISCONNECT
          }
        context.startService(disconnectIntent)
      }
      is TunnelState.Disconnected,
      is TunnelState.Error -> {
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
          // System VPN permission is required; launch MainActivity to prompt consent and connect.
          val launchIntent =
            Intent(context, MainActivity::class.java).apply {
              action = ACTION_WIDGET_CONNECT
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
          context.startActivity(launchIntent)
        } else {
          val connectIntent =
            Intent(context, VoltVpnService::class.java).apply {
              action = VoltVpnService.ACTION_CONNECT
            }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(connectIntent)
          } else {
            context.startService(connectIntent)
          }
        }
      }
    }
  }

  companion object {
    const val ACTION_TOGGLE_VPN = "com.jaden.widget.ACTION_TOGGLE_VPN"
    const val ACTION_REFRESH = "com.jaden.widget.ACTION_REFRESH"
    const val ACTION_WIDGET_CONNECT = "com.jaden.widget.ACTION_WIDGET_CONNECT"

    fun refreshAll(context: Context) {
      val appContext = context.applicationContext
      val manager = AppWidgetManager.getInstance(appContext)
      val ids = manager.getAppWidgetIds(ComponentName(appContext, VoltWidgetProvider::class.java))
      if (ids.isEmpty()) return
      CoroutineScope(Dispatchers.IO).launch {
        updateWidgets(appContext, manager, ids)
      }
    }

    private suspend fun updateWidgets(
      context: Context,
      manager: AppWidgetManager,
      appWidgetIds: IntArray,
    ) {
      val tunnelState = TunnelRuntime.state.value
      val repo = runCatching { ServerRepository.create(context) }.getOrNull()
      val fastest = runCatching { repo?.getFastestServer() }.getOrNull()
      val lastSelected =
        runCatching {
            val activeId = repo?.preferences?.getActiveServerIdOnce()
            if (!activeId.isNullOrBlank()) repo.getServerById(activeId) else null
          }
          .getOrNull()

      val openAppIntent =
        PendingIntent.getActivity(
          context,
          100,
          Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
          },
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

      val toggleIntent =
        PendingIntent.getBroadcast(
          context,
          101,
          Intent(context, VoltWidgetProvider::class.java).apply {
            action = ACTION_TOGGLE_VPN
          },
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

      for (widgetId in appWidgetIds) {
        val views = RemoteViews(context.packageName, R.layout.widget_voltnode)

        when (tunnelState) {
          is TunnelState.Connected -> {
            val name = tunnelState.server.remark.ifBlank { tunnelState.server.host }.uppercase()
            views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_connected)
            views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_green)
            views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_status_connected))
            views.setTextColor(R.id.widget_status_label, Color.BLACK)
            views.setViewVisibility(R.id.widget_latency_text, View.VISIBLE)
            views.setTextViewText(R.id.widget_latency_text, "${tunnelState.liveLatencyMs}ms")
            views.setTextColor(R.id.widget_latency_text, Color.BLACK)
            views.setTextViewText(R.id.widget_server_name, name)
            views.setTextColor(R.id.widget_server_name, Color.BLACK)
            views.setInt(R.id.widget_toggle_button, "setBackgroundResource", R.drawable.widget_btn_disconnect)
            views.setImageViewResource(R.id.widget_toggle_icon, R.drawable.ic_widget_power)
            views.setTextViewText(R.id.widget_toggle_label, context.getString(R.string.widget_action_disconnect))
            views.setTextColor(R.id.widget_toggle_label, Color.WHITE)
          }
          is TunnelState.Connecting -> {
            val name = tunnelState.server.remark.ifBlank { tunnelState.server.host }.uppercase()
            views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_connecting)
            views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_yellow)
            views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_status_connecting))
            views.setTextColor(R.id.widget_status_label, Color.parseColor("#FFE600"))
            views.setViewVisibility(R.id.widget_latency_text, View.GONE)
            views.setTextViewText(R.id.widget_server_name, name)
            views.setTextColor(R.id.widget_server_name, Color.parseColor("#F5F5F5"))
            views.setInt(R.id.widget_toggle_button, "setBackgroundResource", R.drawable.widget_btn_connecting)
            views.setImageViewResource(R.id.widget_toggle_icon, R.drawable.ic_widget_close)
            views.setTextViewText(R.id.widget_toggle_label, context.getString(R.string.widget_action_cancel))
            views.setTextColor(R.id.widget_toggle_label, Color.parseColor("#FFE600"))
          }
          is TunnelState.Error -> {
            views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_error)
            views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_red)
            views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_status_error))
            views.setTextColor(R.id.widget_status_label, Color.parseColor("#FF3B30"))
            views.setViewVisibility(R.id.widget_latency_text, View.GONE)
            views.setTextViewText(R.id.widget_server_name, tunnelState.message.uppercase())
            views.setTextColor(R.id.widget_server_name, Color.parseColor("#F5F5F5"))
            views.setInt(R.id.widget_toggle_button, "setBackgroundResource", R.drawable.widget_btn_connect)
            views.setImageViewResource(R.id.widget_toggle_icon, R.drawable.ic_widget_bolt)
            views.setTextViewText(R.id.widget_toggle_label, context.getString(R.string.widget_action_connect))
            views.setTextColor(R.id.widget_toggle_label, Color.BLACK)
          }
          is TunnelState.Disconnected -> {
            val preview = fastest ?: lastSelected
            views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_idle)
            views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_gray)
            views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_status_idle))
            views.setTextColor(R.id.widget_status_label, Color.parseColor("#A0A0A0"))
            if (preview != null) {
              val name = preview.remark.ifBlank { preview.host }.uppercase()
              views.setViewVisibility(R.id.widget_latency_text, View.VISIBLE)
              views.setTextViewText(R.id.widget_latency_text, "${preview.latencyMs}ms")
              views.setTextColor(R.id.widget_latency_text, Color.parseColor("#00E676"))
              views.setTextViewText(R.id.widget_server_name, name)
            } else {
              views.setViewVisibility(R.id.widget_latency_text, View.GONE)
              views.setTextViewText(R.id.widget_server_name, context.getString(R.string.widget_no_servers))
            }
            views.setTextColor(R.id.widget_server_name, Color.parseColor("#F5F5F5"))
            views.setInt(R.id.widget_toggle_button, "setBackgroundResource", R.drawable.widget_btn_connect)
            views.setImageViewResource(R.id.widget_toggle_icon, R.drawable.ic_widget_bolt)
            views.setTextViewText(R.id.widget_toggle_label, context.getString(R.string.widget_action_connect))
            views.setTextColor(R.id.widget_toggle_label, Color.BLACK)
          }
        }

        views.setOnClickPendingIntent(R.id.widget_info_area, openAppIntent)
        views.setOnClickPendingIntent(R.id.widget_toggle_button, toggleIntent)
        manager.updateAppWidget(widgetId, views)
      }
    }
  }
}
