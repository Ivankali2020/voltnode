package com.jaden.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jaden.domain.model.ServerNode
import com.jaden.ui.components.BrutalBorderWidth
import com.jaden.ui.components.CustomConfigImportSheet
import com.jaden.ui.components.FullScreenQrScannerOverlay
import com.jaden.ui.components.ServerDetailSheet
import com.jaden.ui.components.StatusDot
import com.jaden.ui.screens.ConnectDashboardScreen
import com.jaden.ui.screens.ServersDirectoryScreen
import com.jaden.ui.screens.SyncAndRulesScreen
import com.jaden.ui.theme.ElectricYellow
import com.jaden.ui.theme.JetBrainsMonoFamily
import com.jaden.ui.theme.LocalBrutalPalette
import com.jaden.ui.theme.PureBlack
import com.jaden.ui.theme.SignalGreen
import com.jaden.ui.theme.VoltNodeTheme
import com.jaden.vpn.TunnelState
import kotlinx.coroutines.launch

object VoltRoutes {
  const val DASHBOARD = "dashboard"
  const val SERVERS = "servers"
  const val SYNC = "sync"
}

private enum class VoltNavItem(
  val route: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  CONNECT(VoltRoutes.DASHBOARD, "CONNECT", Icons.Filled.Bolt, Icons.Outlined.Bolt),
  SERVERS(VoltRoutes.SERVERS, "SERVERS", Icons.Filled.Dns, Icons.Outlined.Dns),
  SYNC(VoltRoutes.SYNC, "RULES", Icons.Filled.Tune, Icons.Outlined.Tune),
}

@Composable
fun VoltNodeApp(
  viewModel: MainVpnViewModel = viewModel(),
  widgetConnectTrigger: Int = 0,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  VoltNodeTheme(darkTheme = uiState.isDarkTheme) {
    VoltNodeScaffold(
      uiState = uiState,
      viewModel = viewModel,
      widgetConnectTrigger = widgetConnectTrigger,
    )
  }
}

@Composable
private fun VoltNodeScaffold(
  uiState: MainUiState,
  viewModel: MainVpnViewModel,
  widgetConnectTrigger: Int,
) {
  val navController = rememberNavController()
  val navBackStack by navController.currentBackStackEntryAsState()
  val currentRoute = navBackStack?.destination?.route ?: VoltRoutes.DASHBOARD
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()

  var pendingServerToConnect by remember { mutableStateOf<ServerNode?>(null) }
  var showCustomImportSheet by remember { mutableStateOf(false) }
  var showFullScreenQrScanner by remember { mutableStateOf(false) }
  var importUriInput by remember { mutableStateOf("") }
  var pendingScannedQr by remember { mutableStateOf<String?>(null) }
  var qrScanHint by remember { mutableStateOf<String?>(null) }

  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window ?: return@SideEffect
      val controller = WindowCompat.getInsetsController(window, view)
      val useLightSystemBars = !uiState.isDarkTheme && !showFullScreenQrScanner
      controller.isAppearanceLightStatusBars = useLightSystemBars
      controller.isAppearanceLightNavigationBars = useLightSystemBars
    }
  }

  val vpnConsentLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      if (result.resultCode == Activity.RESULT_OK) {
        val srv = pendingServerToConnect
        pendingServerToConnect = null
        if (srv != null) viewModel.connectToServer(srv)
        else viewModel.connectFastestInSelection()
      } else {
        pendingServerToConnect = null
        scope.launch { snackbarHostState.showSnackbar("VPN permission declined by system") }
      }
    }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  fun requestConnect(server: ServerNode?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }

    val prepareIntent = VpnService.prepare(context)
    if (prepareIntent != null) {
      pendingServerToConnect = server
      vpnConsentLauncher.launch(prepareIntent)
    } else {
      if (server != null) viewModel.connectToServer(server)
      else viewModel.connectFastestInSelection()
    }
  }

  LaunchedEffect(widgetConnectTrigger) {
    if (widgetConnectTrigger > 0) {
      requestConnect(null)
    }
  }

  LaunchedEffect(uiState.syncState) {
    when (val s = uiState.syncState) {
      is SyncBannerState.Completed -> {
        snackbarHostState.showSnackbar(
          "Probed ${s.liveCount} live nodes • Removed ${s.purgedCount} dead/invalid"
        )
        viewModel.dismissSyncBanner()
      }
      is SyncBannerState.Failed -> {
        snackbarHostState.showSnackbar("Probe error: ${s.message}")
        viewModel.dismissSyncBanner()
      }
      else -> Unit
    }
  }

  val inspected = uiState.inspectedServer
  if (inspected != null) {
    ServerDetailSheet(
      server = inspected,
      xrayJson = uiState.inspectedXrayJson,
      onDismiss = { viewModel.inspectServer(null) },
      onConnect = { requestConnect(it) },
      onDeleteCustom = {
        viewModel.deleteCustomServer(inspected.id)
        scope.launch { snackbarHostState.showSnackbar("Removed custom node") }
      },
      onCopiedMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
    )
  }

  if (showCustomImportSheet && !showFullScreenQrScanner) {
    CustomConfigImportSheet(
      uriInput = importUriInput,
      onUriInputChange = { importUriInput = it },
      externalScannedQr = pendingScannedQr,
      externalHint = qrScanHint,
      onClearExternalQr = {
        pendingScannedQr = null
        qrScanHint = null
      },
      onOpenFullScreenQrScanner = {
        qrScanHint = null
        showFullScreenQrScanner = true
      },
      importState = uiState.customImportState,
      onImportRawText = { raw -> viewModel.importCustomConfigs(raw) },
      onResetState = { viewModel.resetCustomImportState() },
      onConnectServer = { node -> requestConnect(node) },
      onDismiss = {
        pendingScannedQr = null
        qrScanHint = null
        showCustomImportSheet = false
      },
    )
  }

  BoxWithConstraints(
    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
  ) {
    val isExpanded = maxWidth >= 680.dp

    Scaffold(
      containerColor = MaterialTheme.colorScheme.background,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = {
        SnackbarHost(hostState = snackbarHostState) { data ->
          Snackbar(
            containerColor = ElectricYellow,
            contentColor = PureBlack,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.border(BrutalBorderWidth, PureBlack),
          ) {
            Text(
              text = data.visuals.message.uppercase(),
              style = MaterialTheme.typography.labelLarge,
              fontFamily = JetBrainsMonoFamily,
              color = PureBlack,
            )
          }
        }
      },
      topBar = {
        if (currentRoute != VoltRoutes.SERVERS) {
          VoltTopBar(
            isConnected = uiState.tunnelState is TunnelState.Connected,
            liveCount = uiState.allServers.size,
            isDarkTheme = uiState.isDarkTheme,
            onToggleTheme = { viewModel.toggleDarkTheme(!uiState.isDarkTheme) },
          )
        }
      },
      bottomBar = {
        if (!isExpanded) {
          BrutalBottomNavBar(
            currentRoute = currentRoute,
            onNavigate = { route ->
              navController.navigate(route) {
                popUpTo(VoltRoutes.DASHBOARD) { saveState = true }
                launchSingleTop = true
                restoreState = true
              }
            },
          )
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (isExpanded) {
          BrutalSideRail(
            currentRoute = currentRoute,
            onNavigate = { route ->
              navController.navigate(route) {
                popUpTo(VoltRoutes.DASHBOARD) { saveState = true }
                launchSingleTop = true
                restoreState = true
              }
            },
          )
        }

        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.TopCenter,
        ) {
          NavHost(
            navController = navController,
            startDestination = VoltRoutes.DASHBOARD,
            modifier = Modifier.fillMaxSize().widthIn(max = 820.dp),
          ) {
            composable(VoltRoutes.DASHBOARD) {
              ConnectDashboardScreen(
                uiState = uiState,
                onConnectFastest = { requestConnect(uiState.fastestOverall) },
                onConnectServer = { requestConnect(it) },
                onInspectServer = { viewModel.inspectServer(it) },
                onDisconnect = { viewModel.disconnectTunnel() },
                onReprobePool = { viewModel.recheckExistingPool() },
                onOpenCustomImport = { showCustomImportSheet = true },
                onPingHeroServer = { srv ->
                  viewModel.pingHeroServer(srv) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                  }
                },
                onDismissFailoverNote = { viewModel.clearFailoverNote() },
                onSetMaxPing = { viewModel.setMaxPingMs(it) },
              )
            }

            composable(VoltRoutes.SERVERS) {
              ServersDirectoryScreen(
                uiState = uiState,
                onSelectProtocol = { viewModel.selectProtocolFilter(it) },
                onSearchChange = { viewModel.updateSearchQuery(it) },
                onConnectServer = { requestConnect(it) },
                onInspectServer = { viewModel.inspectServer(it) },
                onReprobePool = { viewModel.recheckExistingPool() },
                onOpenCustomImport = { showCustomImportSheet = true },
                onSetViewMode = { viewModel.setServerViewMode(it) },
                onToggleSort = { viewModel.toggleSortColumn(it) },
                onSetMaxPing = { viewModel.setMaxPingMs(it) },
              )
            }

            composable(VoltRoutes.SYNC) {
              SyncAndRulesScreen(
                uiState = uiState,
                onToggleAutoFailover = { viewModel.toggleAutoFailover(it) },
                onToggleDarkTheme = { viewModel.toggleDarkTheme(it) },
                onToggleTlsFragment = { viewModel.toggleTlsFragment(it) },
                onToggleAntiDpiOnly = { viewModel.toggleAntiDpiOnly(it) },
                onReprobePool = { viewModel.recheckExistingPool() },
                onOpenCustomImport = { showCustomImportSheet = true },
              )
            }
          }
        }
      }
    }

    if (showFullScreenQrScanner) {
      FullScreenQrScannerOverlay(
        onQrDetected = { rawQr ->
          pendingScannedQr = rawQr
          qrScanHint = "QR code scanned. Probing latency..."
          showFullScreenQrScanner = false
        },
        onScanError = { msg ->
          qrScanHint = msg
          showFullScreenQrScanner = false
        },
        onClose = { showFullScreenQrScanner = false },
      )
    }
  }
}

@Composable
private fun VoltTopBar(
  isConnected: Boolean,
  liveCount: Int,
  isDarkTheme: Boolean,
  onToggleTheme: () -> Unit,
) {
  val brutal = LocalBrutalPalette.current
  Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .statusBarsPadding()
          .padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier =
            Modifier.size(34.dp).background(ElectricYellow).border(BrutalBorderWidth, PureBlack),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Filled.Bolt,
            contentDescription = "VoltNode logo",
            tint = PureBlack,
            modifier = Modifier.size(20.dp),
          )
        }
        Column {
          Text(
            text = "VOLTNODE",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = brutal.accentText,
          )
          Text(
            text = "V2RAY VPN",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // Uniform height Status Pill
        Row(
          modifier =
            Modifier.height(38.dp)
              .background(
                if (isConnected) SignalGreen else MaterialTheme.colorScheme.surfaceVariant
              )
              .border(
                BorderStroke(
                  BrutalBorderWidth,
                  if (isConnected) PureBlack else brutal.cardBorder,
                )
              )
              .padding(horizontal = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          StatusDot(
            color =
              if (isConnected) PureBlack
              else if (liveCount > 0) ElectricYellow
              else MaterialTheme.colorScheme.onSurfaceVariant,
            size = 8.dp,
          )
          Text(
            text = if (isConnected) "ON • $liveCount" else "IDLE • $liveCount",
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = if (isConnected) PureBlack else MaterialTheme.colorScheme.onSurface,
          )
        }

        // Identical 38.dp visual box inside 48.dp accessible tap area
        Box(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clickable(onClick = onToggleTheme)
              .testTag("theme_toggle_button"),
          contentAlignment = Alignment.Center,
        ) {
          Row(
            modifier =
              Modifier.height(38.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(BorderStroke(BrutalBorderWidth, brutal.cardBorder))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
              contentDescription =
                if (isDarkTheme) "Switch to light theme" else "Switch to dark theme",
              tint = brutal.accentText,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = if (isDarkTheme) "LIGHT" else "DARK",
              style = MaterialTheme.typography.labelMedium,
              fontFamily = JetBrainsMonoFamily,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
    HorizontalDivider(thickness = BrutalBorderWidth, color = MaterialTheme.colorScheme.outline)
  }
}

@Composable
private fun BrutalBottomNavBar(currentRoute: String, onNavigate: (String) -> Unit) {
  val brutal = LocalBrutalPalette.current
  Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
    HorizontalDivider(thickness = BrutalBorderWidth, color = MaterialTheme.colorScheme.outline)
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      VoltNavItem.entries.forEach { item ->
        val selected = currentRoute == item.route
        Row(
          modifier =
            Modifier.weight(1f)
              .height(48.dp)
              .background(if (selected) ElectricYellow else MaterialTheme.colorScheme.surfaceVariant)
              .border(
                BorderStroke(
                  BrutalBorderWidth,
                  if (selected) PureBlack else brutal.cardBorder,
                )
              )
              .clickable { onNavigate(item.route) }
              .minimumInteractiveComponentSize()
              .padding(horizontal = 8.dp)
              .testTag("nav_${item.route}"),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
            contentDescription = item.label,
            tint = if (selected) PureBlack else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = item.label,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = if (selected) PureBlack else MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
  }
}

@Composable
private fun BrutalSideRail(currentRoute: String, onNavigate: (String) -> Unit) {
  val brutal = LocalBrutalPalette.current
  Row(modifier = Modifier.fillMaxHeight()) {
    Column(
      modifier =
        Modifier.fillMaxHeight()
          .width(148.dp)
          .background(MaterialTheme.colorScheme.surface)
          .navigationBarsPadding()
          .padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      VoltNavItem.entries.forEach { item ->
        val selected = currentRoute == item.route
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .background(if (selected) ElectricYellow else MaterialTheme.colorScheme.surfaceVariant)
              .border(
                BorderStroke(
                  BrutalBorderWidth,
                  if (selected) PureBlack else brutal.cardBorder,
                )
              )
              .clickable { onNavigate(item.route) }
              .minimumInteractiveComponentSize()
              .padding(vertical = 12.dp, horizontal = 10.dp)
              .testTag("rail_${item.route}"),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Icon(
            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
            contentDescription = item.label,
            tint = if (selected) PureBlack else brutal.accentText,
            modifier = Modifier.size(22.dp),
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = item.label,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = if (selected) PureBlack else MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
    Box(
      modifier =
        Modifier.fillMaxHeight().width(BrutalBorderWidth).background(MaterialTheme.colorScheme.outline)
    )
  }
}
