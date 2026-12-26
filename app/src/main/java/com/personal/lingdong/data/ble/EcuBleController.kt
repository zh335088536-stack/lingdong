package com.personal.lingdong.data.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.personal.lingdong.LingDongApp
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 蓝牙 ECU（0000fcc0 -> fcc1 / fbb1）一次性安全读写控制器：
 * - 连接目标车辆 BLE -> 完成 QGJ-V2/V1 鉴权 -> 读写 fcc1/fbb1 原始字节 -> 释放连接；
 * - 写入前先读取或基于当前 EcuState 编码，绝不猜测或破坏未知保留位。
 */
object EcuBleController {

    private const val CONNECT_TIMEOUT_MS = 8000L
    private const val OP_TIMEOUT_MS = 4000L

    suspend fun readEcu(app: LingDongApp, carId: String, mac: String): Result<EcuState> {
        return runEcuSession(app, carId, mac) { gatt, fcc1, fbb1, readChar, _ ->
            val target = fcc1 ?: fbb1
                ?: return@runEcuSession Result.failure(IllegalStateException("该车辆未开放 ECU 特征值（fcc1/fbb1）"))
            val bytes = readChar(target)
                ?: return@runEcuSession Result.failure(IllegalStateException("读取 ECU 状态超时或失败"))
            val parsed = if (target === fcc1) EcuBleCodec.parseFcc1(bytes) else EcuBleCodec.parseFbb1(bytes)
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "EcuBle read channel=${if (target === fcc1) "FCC1" else "FBB1"} bytes=${bytes.size} parsed=${parsed != null}"
            )
            if (parsed != null) {
                Result.success(parsed)
            } else {
                Result.failure(IllegalStateException("ECU 返回数据长度不足（${bytes.size} 字节）"))
            }
        }
    }

    suspend fun writeEcu(app: LingDongApp, carId: String, mac: String, state: EcuState): Result<Unit> {
        return runEcuSession(app, carId, mac) { _, fcc1, fbb1, _, writeChar ->
            val target = when (state.channel) {
                EcuChannel.FCC1 -> fcc1
                EcuChannel.FBB1 -> fbb1
            } ?: return@runEcuSession Result.failure(IllegalStateException("车辆缺少对应的 ${state.channel} 写入特征"))
            val frame = EcuBleCodec.frame(state)
            val ok = writeChar(target, frame)
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "EcuBle write channel=${state.channel} bytes=${frame.size} ok=$ok"
            )
            if (ok) Result.success(Unit)
            else Result.failure(IllegalStateException("ECU 参数写入失败"))
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun <T> runEcuSession(
        app: LingDongApp,
        carId: String,
        mac: String,
        block: suspend (
            gatt: BluetoothGatt,
            fcc1: BluetoothGattCharacteristic?,
            fbb1: BluetoothGattCharacteristic?,
            readChar: suspend (BluetoothGattCharacteristic) -> ByteArray?,
            writeChar: suspend (BluetoothGattCharacteristic, ByteArray) -> Boolean
        ) -> Result<T>
    ): Result<T> {
        val hasPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true
        if (!hasPerm) return Result.failure(IllegalStateException("缺少蓝牙连接权限"))

        val bm = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter ?: return Result.failure(IllegalStateException("设备不支持蓝牙"))
        if (!adapter.isEnabled) return Result.failure(IllegalStateException("请先开启手机蓝牙"))
        val device = runCatching { adapter.getRemoteDevice(mac) }.getOrNull()
            ?: return Result.failure(IllegalStateException("无效的车辆蓝牙 MAC 地址"))

        val connDef = CompletableDeferred<Boolean>()
        val discDef = CompletableDeferred<Boolean>()
        val descRef = java.util.concurrent.atomic.AtomicReference<CompletableDeferred<Int>?>(null)
        val writeRef = java.util.concurrent.atomic.AtomicReference<CompletableDeferred<Int>?>(null)
        val readRef = java.util.concurrent.atomic.AtomicReference<CompletableDeferred<ByteArray?>?>(null)
        data class PendingAck(
            val variant: BleProtocolCodec.QgjVariant,
            val expectedCmdId: Int,
            val deferred: CompletableDeferred<BleProtocolCodec.QgjFrame?>
        )
        val ackRef = java.util.concurrent.atomic.AtomicReference<PendingAck?>(null)
        val isConnected = AtomicBoolean(false)

        fun failPendingOnDisconnect() {
            descRef.getAndSet(null)?.complete(-1)
            writeRef.getAndSet(null)?.complete(-1)
            readRef.getAndSet(null)?.complete(null)
            ackRef.getAndSet(null)?.deferred?.complete(null)
        }

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    isConnected.set(true)
                    connDef.complete(true)
                    runCatching { gatt.discoverServices() }
                } else {
                    isConnected.set(false)
                    connDef.complete(false)
                    discDef.complete(false)
                    failPendingOnDisconnect()
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                discDef.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                descRef.getAndSet(null)?.complete(status)
            }

            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                writeRef.getAndSet(null)?.complete(status)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                readRef.getAndSet(null)?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value.copyOf() else null)
            }

            @Suppress("DEPRECATION")
            @Deprecated("Deprecated in Android 13")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    readRef.getAndSet(null)?.complete(if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value?.copyOf() else null)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleNotify(value)
            }

            @Suppress("DEPRECATION")
            @Deprecated("Deprecated in Android 13")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    handleNotify(characteristic.value ?: ByteArray(0))
                }
            }

            private fun handleNotify(value: ByteArray) {
                val parsed = BleProtocolCodec.parseQgjFrame(value) ?: return
                val pending = ackRef.get() ?: return
                if (parsed.matches(pending.variant, pending.expectedCmdId)) {
                    ackRef.compareAndSet(pending, null)
                    pending.deferred.complete(parsed)
                }
            }
        }

        val gatt = runCatching {
            device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull() ?: return Result.failure(IllegalStateException("发起蓝牙连接失败"))

        try {
            if (withTimeoutOrNull(CONNECT_TIMEOUT_MS) { connDef.await() } != true) {
                return Result.failure(IllegalStateException("连接车辆蓝牙超时，请靠近车辆重试"))
            }
            if (withTimeoutOrNull(OP_TIMEOUT_MS) { discDef.await() } != true) {
                return Result.failure(IllegalStateException("蓝牙服务发现失败"))
            }

            val ecuSvc = gatt.getService(BleUuids.SERVICE_FCC0)
                ?: return Result.failure(IllegalStateException("该车辆未广播 0000fcc0 ECU 服务"))
            val fcc1 = ecuSvc.getCharacteristic(BleUuids.CHAR_FCC1)
            val fbb1 = ecuSvc.getCharacteristic(BleUuids.CHAR_FBB1)
            if (fcc1 == null && fbb1 == null) {
                return Result.failure(IllegalStateException("0000fcc0 服务下缺少 fcc1 / fbb1 特征"))
            }

            // 如果存在 QGJ-V2/V1 通道，先完成鉴权握手再读写 ECU
            val svcV2 = gatt.getService(BleUuids.SERVICE_QGJ_V2)
            val v2Tx = svcV2?.getCharacteristic(BleUuids.CHAR_QGJ_V2_TX)
            val v2Rx = svcV2?.getCharacteristic(BleUuids.CHAR_QGJ_V2_RX)
            val svcV1 = gatt.getService(BleUuids.SERVICE_QGJ_V1)
            val v1Tx = svcV1?.getCharacteristic(BleUuids.CHAR_QGJ_V1_TX)
            val v1Rx = svcV1?.getCharacteristic(BleUuids.CHAR_QGJ_V1_RX)

            val qgjTuple = when {
                v2Tx != null && v2Rx != null -> Triple(BleProtocolCodec.QgjVariant.V2, v2Tx, v2Rx)
                v1Tx != null && v1Rx != null -> Triple(BleProtocolCodec.QgjVariant.V1, v1Tx, v1Rx)
                else -> null
            }

            suspend fun writeRaw(ch: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
                val wDef = CompletableDeferred<Int>()
                writeRef.set(wDef)
                val wt = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                }
                val reqOk = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(ch, bytes, wt) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        ch.writeType = wt
                        @Suppress("DEPRECATION")
                        ch.value = bytes
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(ch)
                    }
                }.getOrDefault(false)
                if (!reqOk) return false
                return withTimeoutOrNull(OP_TIMEOUT_MS) { wDef.await() } == BluetoothGatt.GATT_SUCCESS
            }

            suspend fun readRaw(ch: BluetoothGattCharacteristic): ByteArray? {
                val rDef = CompletableDeferred<ByteArray?>()
                readRef.set(rDef)
                if (!runCatching { gatt.readCharacteristic(ch) }.getOrDefault(false)) return null
                return withTimeoutOrNull(OP_TIMEOUT_MS) { rDef.await() }
            }

            if (qgjTuple != null) {
                val (variant, txChar, rxChar) = qgjTuple
                runCatching { gatt.setCharacteristicNotification(rxChar, true) }
                val cccd = rxChar.getDescriptor(BleUuids.CCCD)
                if (cccd != null) {
                    val cccdVal = if ((rxChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    }
                    val dDef = CompletableDeferred<Int>()
                    descRef.set(dDef)
                    val dReq = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(cccd, cccdVal) == BluetoothStatusCodes.SUCCESS
                        } else {
                            @Suppress("DEPRECATION")
                            cccd.value = cccdVal
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(cccd)
                        }
                    }.getOrDefault(false)
                    if (dReq) withTimeoutOrNull(OP_TIMEOUT_MS) { dDef.await() }
                }

                val store = app.credentialStore
                val candidates = store.resolveQgjAuthCandidatesForCar(carId, variant == BleProtocolCodec.QgjVariant.V2)
                val loginCmdId = if (variant == BleProtocolCodec.QgjVariant.V2) BleProtocolCodec.QGJ_CMD_V2_LOGIN else BleProtocolCodec.QGJ_CMD_V1_LOGIN
                val seen = mutableSetOf<String>()
                var authPassed = false
                for (cand in candidates) {
                    val frame = BleProtocolCodec.buildQgjLoginFrame(variant, cand.password, cand.uid, cand.encoding) ?: continue
                    val key = frame.joinToString(",") { (it.toInt() and 0xFF).toString() }
                    if (!seen.add(key)) continue
                    val aDef = CompletableDeferred<BleProtocolCodec.QgjFrame?>()
                    ackRef.set(PendingAck(variant, loginCmdId, aDef))
                    if (!writeRaw(txChar, frame)) break
                    val ack = withTimeoutOrNull(OP_TIMEOUT_MS) { aDef.await() }
                    val ok = ack != null && ack.errorCode == null && BleProtocolCodec.isQgjStatusOk(ack.payload)
                    if (ok) {
                        delay(300L)
                        if (isConnected.get()) {
                            store.saveQgjAuthStrategyForCar(carId, cand.strategyKey)
                            authPassed = true
                            break
                        } else {
                            break
                        }
                    }
                    if (ack == null || !isConnected.get()) break
                }
                if (!authPassed) {
                    return Result.failure(IllegalStateException("蓝牙鉴权未通过，无法读写 ECU 参数"))
                }
            }

            return block(gatt, fcc1, fbb1, ::readRaw, ::writeRaw)
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { gatt.disconnect() }
                delay(80L)
                runCatching { gatt.close() }
            }
        }
    }
}
