package com.personal.lingdong

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ElectricMoped
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.lingdong.data.ShortcutHelper
import com.personal.lingdong.data.model.ThemeMode
import com.personal.lingdong.ui.MainViewModel
import com.personal.lingdong.ui.screens.DashboardScreen
import com.personal.lingdong.ui.screens.LoginScreen
import com.personal.lingdong.ui.screens.ProfileScreen
import com.personal.lingdong.ui.screens.TripsScreen
import com.personal.lingdong.ui.screens.VehicleSettingsScreen
import com.personal.lingdong.ui.theme.LingDongTheme
import com.personal.lingdong.ui.theme.LingDongType
import com.personal.lingdong.ui.theme.LocalLingDongColors

private data class PendingShortcutCommand(
    val carId: String?,
    val commandKey: String,
    val channelKey: String?
)

private sealed interface DashboardSubPage {
    data object None : DashboardSubPage
    data object Trips : DashboardSubPage
    data class VehicleSettings(val initialSection: String? = null) : DashboardSubPage
}

class MainActivity : ComponentActivity() {
    private val pendingShortcutState = mutableStateOf<PendingShortcutCommand?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureShortcutIntent(intent)
        setContent {
            val pendingShortcut by pendingShortcutState
            LingDongRoot(
                pendingShortcut = pendingShortcut,
                onConsumeShortcut = { pendingShortcutState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureShortcutIntent(intent)
    }

    private fun captureShortcutIntent(intent: Intent?) {
        if (intent?.action != ShortcutHelper.ACTION_EXEC_SHORTCUT) return
        val cmdKey = intent.getStringExtra(ShortcutHelper.EXTRA_COMMAND_KEY).orEmpty()
        if (cmdKey.isBlank()) return
        val carId = intent.getStringExtra(ShortcutHelper.EXTRA_CAR_ID)
        val channelKey = intent.getStringExtra(ShortcutHelper.EXTRA_CHANNEL_KEY)
        pendingShortcutState.value = PendingShortcutCommand(
            carId = carId,
            commandKey = cmdKey,
            channelKey = channelKey
        )
    }
}

@Composable
private fun LingDongRoot(
    pendingShortcut: PendingShortcutCommand? = null,
    onConsumeShortcut: () -> Unit = {},
    viewModel: MainViewModel = viewModel()
) {
    val loginState by viewModel.loginState.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val tripsState by viewModel.tripsState.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val mqttState by viewModel.mqttState.collectAsStateWithLifecycle()
    val bleScanState by viewModel.bleScanState.collectAsStateWithLifecycle()

    LaunchedEffect(pendingShortcut, loginState.isLoggedIn) {
        val shortcut = pendingShortcut ?: return@LaunchedEffect
        if (loginState.isLoggedIn) {
            viewModel.handleShortcutIntent(
                carId = shortcut.carId,
                commandKey = shortcut.commandKey,
                channelKey = shortcut.channelKey
            )
            onConsumeShortcut()
        }
    }

    val isDarkTheme = when (profileState.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    LingDongTheme(
        themeMode = profileState.themeMode,
        accentPreset = profileState.accentPreset
    ) {
        if (!loginState.isLoggedIn) {
            LoginScreen(
                state = loginState,
                onPhoneChange = viewModel::onPhoneChanged,
                onSmsCodeChange = viewModel::onSmsCodeChanged,
                onRequestCaptcha = viewModel::requestCaptcha,
                onTicketReceived = viewModel::onCaptchaTicketReceived,
                onCaptchaError = viewModel::onCaptchaError,
                onDismissCaptcha = viewModel::dismissCaptcha,
                onSubmitLogin = viewModel::submitSmsLogin
            )
            return@LingDongTheme
        }

        val colors = LocalLingDongColors.current
        // 精简为 2 栏：0 = 车况，1 = 我的
        var selectedTab by rememberSaveable { mutableIntStateOf(0) }
        var activeSubPage by remember { mutableStateOf<DashboardSubPage>(DashboardSubPage.None) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bgCanvas)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                when (val sub = activeSubPage) {
                    is DashboardSubPage.Trips -> {
                        TripsScreen(
                            state = tripsState,
                            onLoadTrips = { viewModel.loadTrips() },
                            onPrevMonth = { viewModel.shiftTripMonth(-1) },
                            onNextMonth = { viewModel.shiftTripMonth(1) },
                            onTripClick = viewModel::openTripDetail,
                            onDismissDetail = viewModel::dismissTripDetail,
                            onBack = { activeSubPage = DashboardSubPage.None }
                        )
                    }
                    is DashboardSubPage.VehicleSettings -> {
                        VehicleSettingsScreen(
                            state = profileState,
                            bleScanState = bleScanState,
                            initialSection = sub.initialSection,
                            onConsumeInitialSection = {
                                if (activeSubPage is DashboardSubPage.VehicleSettings) {
                                    activeSubPage = DashboardSubPage.VehicleSettings(null)
                                }
                            },
                            onBack = { activeSubPage = DashboardSubPage.None },
                            onSaveBatterySpec = viewModel::saveBatterySpec,
                            onMarkFullChargeAnchor = viewModel::markFullChargeAnchor,
                            onAlignDashboardSoc = viewModel::alignBatteryToDashboardSoc,
                            onSaveManualMileage = viewModel::saveManualTotalMileage,
                            onClearCalibrationSamples = viewModel::clearVoltageCalibrationSamples,
                            onRefreshFence = viewModel::refreshFenceData,
                            onSaveFence = viewModel::saveFenceData,
                            onPinShortcut = viewModel::pinShortcut,
                            onUpdateBleSettings = viewModel::updateBleSettings,
                            onStartBleScan = viewModel::startBleScan,
                            onStopBleScan = viewModel::stopBleScan,
                            onPairBleDevice = viewModel::pairBleDevice,
                            onReadBleEcu = viewModel::readBleEcuState,
                            onWriteBleEcu = viewModel::writeBleEcuState
                        )
                    }
                    DashboardSubPage.None -> {
                        when (selectedTab) {
                            0 -> DashboardScreen(
                                state = dashboardState,
                                mqttState = mqttState,
                                bleSettings = profileState.bleSettings,
                                latestTrip = tripsState.trips.firstOrNull(),
                                isDarkTheme = isDarkTheme,
                                onRefresh = viewModel::refreshDashboard,
                                onSelectCar = viewModel::selectActiveCar,
                                onRenameCar = viewModel::saveCustomCarAlias,
                                onSwipeCar = viewModel::switchCarByDelta,
                                onExecuteCommand = viewModel::executeControlTile,
                                onPinShortcut = viewModel::pinShortcut,
                                onReconnectMqtt = { viewModel.connectMqtt(userInitiated = true) },
                                onOpenTrips = { activeSubPage = DashboardSubPage.Trips },
                                onOpenBleSettings = {
                                    activeSubPage = DashboardSubPage.VehicleSettings("ble")
                                },
                                onOpenBatterySettings = {
                                    activeSubPage = DashboardSubPage.VehicleSettings("battery")
                                },
                                onOpenVehicleSettings = {
                                    activeSubPage = DashboardSubPage.VehicleSettings(null)
                                }
                            )
                            else -> Box(modifier = Modifier.padding(bottom = 96.dp)) {
                                ProfileScreen(
                                    state = profileState,
                                    mqttState = mqttState,
                                    bleScanState = bleScanState,
                                    onPickVehiclePhoto = viewModel::onVehiclePhotoPicked,
                                    onResetVehiclePhoto = viewModel::resetVehiclePhoto,
                                    onSelectThemeMode = viewModel::setThemeMode,
                                    onSelectAccentPreset = viewModel::setAccentPreset,
                                    onSaveBatterySpec = viewModel::saveBatterySpec,
                                    onMarkFullChargeAnchor = viewModel::markFullChargeAnchor,
                                    onAlignDashboardSoc = viewModel::alignBatteryToDashboardSoc,
                                    onSaveManualMileage = viewModel::saveManualTotalMileage,
                                    onClearCalibrationSamples = viewModel::clearVoltageCalibrationSamples,
                                    onSaveRegeoConfig = viewModel::saveRegeoConfig,
                                    onSaveAmapSdkKey = viewModel::saveAmapSdkKey,
                                    onRefreshFence = viewModel::refreshFenceData,
                                    onSaveFence = viewModel::saveFenceData,
                                    onPinShortcut = viewModel::pinShortcut,
                                    onUpdateBleSettings = viewModel::updateBleSettings,
                                    onStartBleScan = viewModel::startBleScan,
                                    onStopBleScan = viewModel::stopBleScan,
                                    onPairBleDevice = viewModel::pairBleDevice,
                                    onReadBleEcu = viewModel::readBleEcuState,
                                    onWriteBleEcu = viewModel::writeBleEcuState,
                                    onConnectMqtt = { viewModel.connectMqtt(userInitiated = true) },
                                    onDisconnectMqtt = viewModel::disconnectMqtt,
                                    onToggleVerboseLogging = viewModel::setVerboseLogging,
                                    onConfirmLogout = viewModel::logout
                                )
                            }
                        }
                    }
                }
            }

            // 仅主 Tab 页展示 2 栏浮起式底部导航栏，子页面自动隐藏
            if (activeSubPage == DashboardSubPage.None) {
                FloatingCockpitBottomBar(
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 44.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingCockpitBottomBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CockpitTabItem(
                label = "车况",
                icon = Icons.Default.ElectricMoped,
                selected = selectedTab == 0,
                onClick = { onSelectTab(0) },
                modifier = Modifier.weight(1f)
            )
            CockpitTabItem(
                label = "我的",
                icon = Icons.Default.Person,
                selected = selectedTab == 1,
                onClick = { onSelectTab(1) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun CockpitTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLingDongColors.current
    val tint = if (selected) colors.accentElectric else colors.textTertiary
    val interaction = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // 顶部居中强调色指示光点
        Box(
            modifier = Modifier
                .width(if (selected) 18.dp else 4.dp)
                .height(3.dp)
                .clip(CircleShape)
                .background(if (selected) colors.accentElectric else colors.bgSurface.copy(alpha = 0f))
        )
        Spacer(modifier = Modifier.height(5.dp))
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = LingDongType.Caption.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = tint,
            maxLines = 1
        )
    }
}
