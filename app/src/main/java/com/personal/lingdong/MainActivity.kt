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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LingDongRoot()
        }
    }
}

@Composable
private fun LingDongRoot(
    viewModel: MainViewModel = viewModel()
) {
    val loginState by viewModel.loginState.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val tripsState by viewModel.tripsState.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val mqttState by viewModel.mqttState.collectAsStateWithLifecycle()
    val bleScanState by viewModel.bleScanState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onAppForegroundChanged(true)
                Lifecycle.Event.ON_STOP -> viewModel.onAppForegroundChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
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
        // 精简为 2 栏：0 = 车况，1 = 我的；子页面状态使用 rememberSaveable 避免旋转/切深浅色丢失
        var selectedTab by rememberSaveable { mutableIntStateOf(0) }
        var activeSubPageKey by rememberSaveable { mutableStateOf("none") }
        var vehicleSettingsSection by rememberSaveable { mutableStateOf<String?>(null) }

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
                when (activeSubPageKey) {
                    "trips" -> {
                        TripsScreen(
                            state = tripsState,
                            activeCarId = dashboardState.activeCar?.carId ?: dashboardState.carStatus?.carId,
                            onLoadTrips = { viewModel.loadTrips() },
                            onPrevMonth = { viewModel.shiftTripMonth(-1) },
                            onNextMonth = { viewModel.shiftTripMonth(1) },
                            onTripClick = viewModel::openTripDetail,
                            onDismissDetail = viewModel::dismissTripDetail,
                            onBack = { activeSubPageKey = "none" }
                        )
                    }
                    "vehicle_settings" -> {
                        VehicleSettingsScreen(
                            state = profileState,
                            bleScanState = bleScanState,
                            initialSection = vehicleSettingsSection,
                            onConsumeInitialSection = { vehicleSettingsSection = null },
                            onBack = {
                                vehicleSettingsSection = null
                                activeSubPageKey = "none"
                            },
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
                    else -> {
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
                                onOpenTrips = { activeSubPageKey = "trips" },
                                onOpenBleSettings = {
                                    vehicleSettingsSection = "ble"
                                    activeSubPageKey = "vehicle_settings"
                                },
                                onOpenBatterySettings = {
                                    vehicleSettingsSection = "battery"
                                    activeSubPageKey = "vehicle_settings"
                                },
                                onOpenVehicleSettings = {
                                    vehicleSettingsSection = null
                                    activeSubPageKey = "vehicle_settings"
                                }
                            )
                            else -> Box(modifier = Modifier.padding(bottom = 96.dp)) {
                                ProfileScreen(
                                    state = profileState,
                                    mqttState = mqttState,
                                    onPickVehiclePhoto = viewModel::onVehiclePhotoPicked,
                                    onResetVehiclePhoto = viewModel::resetVehiclePhoto,
                                    onSelectThemeMode = viewModel::setThemeMode,
                                    onSelectAccentPreset = viewModel::setAccentPreset,
                                    onSaveRegeoConfig = viewModel::saveRegeoConfig,
                                    onSaveAmapSdkKey = viewModel::saveAmapSdkKey,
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
            if (activeSubPageKey == "none") {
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
