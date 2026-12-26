package com.personal.lingdong.data.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.model.BleProtocolType
import com.personal.lingdong.data.model.normalizeBleMac
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicReference

data class BleScannedDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val isTargetVehicle: Boolean = false
)

data class BleScanUiState(
    val isScanning: Boolean = false,
    val statusText: String = "未扫描",
    val devices: List<BleScannedDevice> = emptyList()
)

/**
 * BLE 近场控车扫描配对与 GATT 协议探测助手：
 * 仅在用户主动触发扫描/配对且授予蓝牙权限时工作。
 */
class BleProximityManager(context: Context) {

    private val appContext = context.applicationContext
    private val _scanState = MutableStateFlow(BleScanUiState())
    val scanState: StateFlow<BleScanUiState> = _scanState.asStateFlow()

    private var activeCallback: ScanCallback? = null
    private var scanStartMs: Long = 0L
    private val seenAllAddresses = hashSetOf<String>()
    private var targetMacHit: Boolean = false
    private val activeProbeGattRef = AtomicReference<BluetoothGatt?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoStopScanRunnable = Runnable { stopScan() }
    private val probeTimeoutRunnable = Runnable { closeProbeGatt() }

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(targetMac: String? = null) {
        if (!hasBlePermissions()) {
            _scanState.update { it.copy(isScanning = false, statusText = "缺少蓝牙权限，请在提示中授权") }
            DiagnosticLogger.log(DiagCategory.BLE, "BLE scan blocked: missing permission")
            return
        }

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _scanState.update { it.copy(isScanning = false, statusText = "系统蓝牙未开启") }
            DiagnosticLogger.log(DiagCategory.BLE, "BLE scan aborted: adapter disabled")
            return
        }

        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _scanState.update { it.copy(isScanning = false, statusText = "当前设备不支持 BLE 扫描") }
            return
        }

        stopScan()

        val normalizedTarget = normalizeBleMac(targetMac)
        val found = linkedMapOf<String, BleScannedDevice>()
        seenAllAddresses.clear()
        targetMacHit = false
        scanStartMs = System.currentTimeMillis()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                val device = result?.device ?: return
                val rawAddr = device.address ?: return
                val normAddr = normalizeBleMac(rawAddr) ?: rawAddr
                if (seenAllAddresses.size < 200) {
                    seenAllAddresses.add(normAddr)
                }

                val isTarget = normalizedTarget != null && normAddr.equals(normalizedTarget, ignoreCase = true)
                if (isTarget) {
                    targetMacHit = true
                }

                val rawName = runCatching { device.name }.getOrNull().orEmpty().trim()
                val displayName = when {
                    rawName.isNotBlank() -> rawName
                    isTarget -> "目标车辆蓝牙（无广播名）"
                    else -> return
                }

                found[normAddr] = BleScannedDevice(
                    name = displayName,
                    address = normAddr,
                    rssi = result.rssi,
                    isTargetVehicle = isTarget
                )
                val sorted = found.values
                    .sortedWith(compareByDescending<BleScannedDevice> { it.isTargetVehicle }.thenByDescending { it.rssi })
                    .take(15)
                _scanState.update {
                    it.copy(
                        devices = sorted,
                        statusText = "正在扫描（发现 ${seenAllAddresses.size} 台设备${if (targetMacHit) " · 已命中目标车" else ""}）"
                    )
                }
            }

            override fun onScanFailed(errorCode: Int) {
                mainHandler.removeCallbacks(autoStopScanRunnable)
                activeCallback = null
                DiagnosticLogger.log(
                    DiagCategory.BLE,
                    "BLE onScanFailed errorCode=$errorCode discoveredTotal=${seenAllAddresses.size} targetMacHit=$targetMacHit"
                )
                _scanState.update {
                    it.copy(isScanning = false, statusText = "扫描失败（code=$errorCode）")
                }
            }
        }

        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        activeCallback = callback
        _scanState.update { it.copy(isScanning = true, devices = emptyList(), statusText = "正在扫描附近车辆蓝牙...") }
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "BLE scan started mode=LOW_LATENCY hasTargetMac=${normalizedTarget != null}"
        )
        runCatching { scanner.startScan(null, scanSettings, callback) }
            .onSuccess {
                mainHandler.removeCallbacks(autoStopScanRunnable)
                mainHandler.postDelayed(autoStopScanRunnable, 25_000L)
            }
            .onFailure { e ->
                activeCallback = null
                DiagnosticLogger.log(DiagCategory.ERROR, "BLE startScan error: ${e.javaClass.simpleName}")
                _scanState.update { it.copy(isScanning = false, statusText = "启动扫描失败") }
            }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        mainHandler.removeCallbacks(autoStopScanRunnable)
        val cb = activeCallback ?: return
        activeCallback = null
        val elapsedMs = if (scanStartMs > 0L) System.currentTimeMillis() - scanStartMs else 0L
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
        _scanState.update { it.copy(isScanning = false, statusText = "已停止扫描") }
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "BLE scan stopped discoveredTotal=${seenAllAddresses.size} targetMacHit=$targetMacHit durationMs=$elapsedMs"
        )
    }

    /**
     * 主动发起一次短连接 GATT 探测，在 onServicesDiscovered 中按实际 Service/Characteristic UUID 识别协议。
     */
    @SuppressLint("MissingPermission")
    fun probeDeviceProtocol(
        mac: String?,
        preliminaryHint: BleProtocolType?,
        onDetected: (GattProtocolMatch) -> Unit
    ) {
        val normMac = normalizeBleMac(mac) ?: return
        if (!hasBlePermissions()) return
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter?.takeIf { it.isEnabled } ?: return
        val device = runCatching { adapter.getRemoteDevice(normMac) }.getOrNull() ?: return

        closeProbeGatt()
        val connectStartMs = System.currentTimeMillis()
        DiagnosticLogger.log(
            DiagCategory.BLE,
            "BLE GATT probe connecting autoConnect=false preliminaryHint=${preliminaryHint?.key ?: "none"}"
        )

        val gatt = runCatching {
            device.connectGatt(
                appContext,
                false,
                object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                        val elapsedMs = System.currentTimeMillis() - connectStartMs
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "BLE GATT probe stateChange status=$status(${BleProtocolCodec.gattStatusName(status)}) newState=$newState connectMs=$elapsedMs"
                        )
                        if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                            runCatching { gatt.discoverServices() }
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                            mainHandler.removeCallbacks(probeTimeoutRunnable)
                            runCatching { gatt.close() }
                            activeProbeGattRef.compareAndSet(gatt, null)
                        }
                    }

                    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                        mainHandler.removeCallbacks(probeTimeoutRunnable)
                        val elapsedMs = System.currentTimeMillis() - connectStartMs
                        val services = gatt.services.orEmpty()
                        val match = BleProtocolCodec.detectProtocolFromGattServices(services, preliminaryHint)
                        val firstPrefixes = services.take(6).joinToString(",") { BleProtocolCodec.shortUuidPrefix(it.uuid) }
                        DiagnosticLogger.log(
                            DiagCategory.BLE,
                            "BLE GATT probe servicesDiscovered status=$status(${BleProtocolCodec.gattStatusName(status)}) serviceCount=${services.size} matchedProtocol=${match?.protocol?.key ?: "unknown"} variant=${match?.variantLabel ?: "none"} servicePrefix=${match?.serviceUuidPrefix ?: "none"} seenPrefixes=[$firstPrefixes] connectMs=$elapsedMs"
                        )
                        if (match != null) {
                            onDetected(match)
                        }
                        runCatching { gatt.disconnect() }
                        runCatching { gatt.close() }
                        activeProbeGattRef.compareAndSet(gatt, null)
                    }
                },
                BluetoothDevice.TRANSPORT_LE
            )
        }.onFailure { e ->
            DiagnosticLogger.log(DiagCategory.ERROR, "BLE GATT probe connect error: ${e.javaClass.simpleName}")
        }.getOrNull()

        if (gatt != null) {
            activeProbeGattRef.set(gatt)
            mainHandler.removeCallbacks(probeTimeoutRunnable)
            mainHandler.postDelayed(probeTimeoutRunnable, 10_000L)
        }
    }

    @SuppressLint("MissingPermission")
    fun closeProbeGatt() {
        mainHandler.removeCallbacks(probeTimeoutRunnable)
        val g = activeProbeGattRef.getAndSet(null) ?: return
        runCatching { g.disconnect() }
        runCatching { g.close() }
    }
}
