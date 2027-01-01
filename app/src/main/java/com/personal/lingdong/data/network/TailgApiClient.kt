package com.personal.lingdong.data.network

import android.os.Build
import com.personal.lingdong.data.DiagCategory
import com.personal.lingdong.data.DiagnosticLogger
import com.personal.lingdong.data.SecureCredentialStore
import com.personal.lingdong.data.model.ApiResult
import com.personal.lingdong.data.model.BatteryInfo
import com.personal.lingdong.data.model.BikeInfo
import com.personal.lingdong.data.model.CarStatus
import com.personal.lingdong.data.model.CarSysSettings
import com.personal.lingdong.data.model.FenceData
import com.personal.lingdong.data.model.FirmVersion
import com.personal.lingdong.data.model.LoginResult
import com.personal.lingdong.data.model.MonthLatestRecord
import com.personal.lingdong.data.model.RegeoProvider
import com.personal.lingdong.data.model.RidingDetail
import com.personal.lingdong.data.model.SimDetail
import com.personal.lingdong.data.model.SliderVerifyResult
import com.personal.lingdong.data.model.TravelPageResult
import com.personal.lingdong.data.model.TravelSummary
import com.personal.lingdong.data.model.TravelTrackPoint
import com.personal.lingdong.data.model.UserCar
import com.personal.lingdong.data.model.UserProfile
import com.personal.lingdong.data.model.VehicleAbility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 台铃 /v1/api/ REST 接口客户端。
 * 严格遵循系统默认 TLS 证书校验与主机名校验，所有网络与解析诊断事件经 DiagnosticLogger 自动脱敏记录。
 */
class TailgApiClient(
    private val credentialStore: SecureCredentialStore
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // ==================== 三步鉴权 API 链路 ====================

    suspend fun verifySlider(ticket: String, randstr: String): ApiResult<SliderVerifyResult> {
        val body = buildJsonObject {
            put("ticket", ticket)
            put("randstr", randstr)
        }
        return postJson(
            path = "app/captcha/slider/verify",
            jsonBody = body,
            authenticated = false
        ) { data, _, _ ->
            val obj = data as? JsonObject
                ?: return@postJson ApiResult.Error("滑块校验响应异常")
            val passed = obj.boolOrFalse("passed")
            val passToken = obj.strOrNull("captchaPassToken").orEmpty()
            val captchaMsg = obj.strOrNull("captchaMsg").orEmpty()
            if (!passed || passToken.isBlank()) {
                ApiResult.Error(captchaMsg.ifBlank { "滑块人机校验未通过，请重试" })
            } else {
                ApiResult.Success(
                    SliderVerifyResult(
                        passed = true,
                        captchaPassToken = passToken,
                        captchaMsg = captchaMsg
                    )
                )
            }
        }
    }

    suspend fun requestSmsLoginCode(phone: String, captchaPassToken: String): ApiResult<String> {
        return postRaw(
            path = "app/sms/loginCode",
            requestBody = ByteArray(0).toRequestBody(null),
            queryParams = mapOf(
                "phone" to phone,
                "captchaPassToken" to captchaPassToken
            ),
            authenticated = false
        ) { _, _, msg ->
            ApiResult.Success(msg.ifBlank { "验证码已发送" })
        }
    }

    suspend fun loginWithSms(phone: String, smsCode: String): ApiResult<LoginResult> {
        val macCode = credentialStore.getOrCreateMacCode()
        val body = buildJsonObject {
            put("macCode", macCode)
            put("phone", phone)
            put("smsCode", smsCode)
            put("autoCompleteUserDetail", "true")
        }
        return postJson(
            path = "app/login",
            jsonBody = body,
            authenticated = false
        ) { data, headers, _ ->
            val authToken = headers.entries.firstOrNull {
                it.key.equals("Authorization", ignoreCase = true)
            }?.value?.trim()

            if (authToken.isNullOrBlank()) {
                return@postJson ApiResult.Error("登录成功但响应头缺少 Authorization 令牌")
            }

            val obj = data as? JsonObject
            val uid = obj?.strOrNull("uid") ?: obj?.strOrNull("userId")
            val masked = obj?.strOrNull("phone") ?: SecureCredentialStore.maskPhone(phone)
            val nickname = obj?.strOrNull("nickname")

            credentialStore.authorizationToken = authToken
            credentialStore.uid = uid
            credentialStore.maskedPhone = masked
            if (!nickname.isNullOrBlank()) {
                credentialStore.nickname = nickname
            }

            ApiResult.Success(
                LoginResult(
                    authorization = authToken,
                    uid = uid,
                    phone = masked,
                    nickname = nickname
                )
            )
        }
    }

    // ==================== 核心业务接口 ====================

    suspend fun getUserProfile(): ApiResult<UserProfile> {
        return postJson(
            path = "app/getUserProfile",
            jsonBody = buildJsonObject {}
        ) { data, _, _ ->
            val obj = data as? JsonObject
                ?: return@postJson ApiResult.Error("未获取到用户资料")
            val profile = UserProfile(
                uid = obj.strOrNull("uid") ?: obj.strOrNull("userId") ?: credentialStore.uid.orEmpty(),
                nickname = obj.strOrNull("nickname") ?: "铃动车主",
                avatar = obj.strOrNull("avatar").orEmpty(),
                phone = obj.strOrNull("phone") ?: credentialStore.maskedPhone.orEmpty()
            )
            if (profile.uid.isNotBlank()) credentialStore.uid = profile.uid
            if (profile.nickname.isNotBlank()) credentialStore.nickname = profile.nickname
            if (profile.phone.isNotBlank()) credentialStore.maskedPhone = profile.phone
            ApiResult.Success(profile)
        }
    }

    suspend fun getCarStatus(phoneMode: String = Build.MODEL.orEmpty().ifBlank { "Android" }): ApiResult<CarStatus> {
        val body = buildJsonObject {
            put("phoneMode", phoneMode)
        }
        return postJson(
            path = "app/centralControl/carStatus",
            jsonBody = body
        ) { data, _, _ ->
            val obj = data as? JsonObject
                ?: return@postJson ApiResult.Error("未获取到车辆实时状态")
            // 注意：carStatus 中的 mileage / maxMileage 单位本身为 km，绝不除以 1000
            logResponseSchema("app/centralControl/carStatus", obj)
            val rawMqHost = obj.strOrNull("mqHost")
                ?: obj.strOrNull("mqttHost")
                ?: obj.strOrNull("mqUrl")
                ?: obj.strOrNull("mqttUrl")
                ?: obj.strOrNull("brokerHost")
            val parsedHostAndPort = parseHostPort(rawMqHost, obj.intOrNull("mqPort") ?: obj.intOrNull("mqttPort"))

            val parsedPw = parsePasswordInfo(obj["passwordInfo"])
            val carUserId = obj.strOrNull("userId")?.takeIf { it.isNotBlank() }
            val existingLoginUid = credentialStore.uid?.takeIf { it.isNotBlank() }
            val rawLink = obj.strOrNull("linkCode")?.trim()?.takeIf { it.isNotBlank() }
            val mainLong = parsedPw.main?.toLongOrNull()
            val mainFitsU32 = mainLong != null && mainLong in 0L..0xFFFFFFFFL
            val linkIsDec = rawLink?.toLongOrNull() != null
            val linkIsHex8 = rawLink != null && rawLink.length == 8 && rawLink.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            DiagnosticLogger.log(
                DiagCategory.BLE,
                "carStatus pwInfoMeta type=${parsedPw.rawType} keys=[${parsedPw.keys.joinToString(",")}] hasMain=${!parsedPw.main.isNullOrBlank()} mainDecimal=${mainLong != null} mainFitsU32=$mainFitsU32 childCount=${parsedPw.children.size} shareCar=${obj.boolOrFalse("shareCarFlag")} hasLink=${rawLink != null} linkLen=${rawLink?.length ?: 0} linkDec=$linkIsDec linkHex8=$linkIsHex8 loginUidSet=${existingLoginUid != null} carUidSet=${carUserId != null} uidMatch=${existingLoginUid != null && carUserId != null && existingLoginUid == carUserId}"
            )

            val status = CarStatus(
                carId = obj.strOrNull("carId").orEmpty(),
                carName = obj.strOrNull("carName") ?: obj.strOrNull("carNickName") ?: "我的台铃电动车",
                frame = obj.strOrNull("frame") ?: obj.strOrNull("vin") ?: "",
                modelType = obj.intOrNull("modelType"),
                imei = obj.strOrNull("imei").orEmpty(),
                imeiGps = obj.strOrNull("imeiGps"),
                mqHost = parsedHostAndPort.first,
                mqPort = parsedHostAndPort.second,
                mqUsername = obj.strOrNull("mqUsername") ?: obj.strOrNull("mqttUsername"),
                mqPassword = obj.strOrNull("mqPassword") ?: obj.strOrNull("mqttPassword"),
                online = obj.boolOrFalse("online"),
                acc = obj.boolOrFalse("acc"),
                defenceStatus = obj.boolOrFalse("defenceStatus"),
                charging = obj.boolOrFalse("charging"),
                soc = obj.intOrNull("soc") ?: obj.intOrNull("electricQuantity"),
                voltage = obj.doubleOrNull("voltage"),
                estimateRange = obj.doubleOrNull("estimateRange") ?: obj.doubleOrNull("mileage"),
                maxMileage = obj.doubleOrNull("maxMileage"),
                totalMileage = obj.doubleOrNull("totalMileage") ?: obj.doubleOrNull("sumMileage"),
                lat = obj.doubleOrNull("lat") ?: obj.doubleOrNull("latitude"),
                lng = obj.doubleOrNull("lng") ?: obj.doubleOrNull("longitude"),
                speed = obj.doubleOrNull("speed") ?: obj.doubleOrNull("gpsSpeed"),
                isGps = obj.boolOrDefault("isGps", true),
                updateTime = obj.strOrNull("gpsReportTime") ?: obj.strOrNull("updateTime"),
                carPhoto = obj.strOrNull("carPhoto") ?: obj.strOrNull("carImg"),
                bleMac = com.personal.lingdong.data.model.normalizeBleMac(
                    obj.strOrNull("mac") ?: obj.strOrNull("bleMac") ?: obj.strOrNull("btMac")
                ),
                isThinkRideBLE = obj.strOrNull("isThinkRideBLE")?.trim()?.let { raw ->
                    when (raw.lowercase(Locale.US)) {
                        "1", "true", "yes" -> true
                        "0", "false", "no" -> false
                        else -> null
                    }
                },
                linkCode = obj.strOrNull("linkCode")?.takeIf { it.isNotBlank() },
                hasPasswordInfo = parsedPw.hasAny,
                blePasswordMain = parsedPw.main,
                blePasswordChild = parsedPw.children.firstOrNull(),
                blePasswordChildren = parsedPw.children,
                carUserId = carUserId,
                shareCarFlag = obj.boolOrFalse("shareCarFlag")
            )
            credentialStore.saveCarStatusMetadata(status)
            // 仅当登录态 uid 为空时才用 carStatus.userId 回填，避免共享车覆盖当前登录用户 uid
            if (credentialStore.uid.isNullOrBlank() && !carUserId.isNullOrBlank()) {
                credentialStore.uid = carUserId
            }
            val parsedIccid = obj.strOrNull("iccid")?.takeIf { it.isNotBlank() }
                ?: obj.strOrNull("iccId")?.takeIf { it.isNotBlank() }
            credentialStore.iccid = parsedIccid
            ApiResult.Success(status)
        }
    }

    /**
     * 切换服务器端当前使用车辆，使后续 carStatus 返回对应车辆的完整信息。
     */
    suspend fun changeUsingCar(carId: String): ApiResult<Unit> {
        if (carId.isBlank()) return ApiResult.Error("车辆 ID 为空")
        val body = buildJsonObject { put("carId", carId) }
        return postJson(
            path = "app/centralControl/changeUsingCar",
            jsonBody = body
        ) { _, _, _ ->
            ApiResult.Success(Unit)
        }
    }

    /**
     * 修正路径：POST app/userCarPage（原 app/centralControl/userCarPage 返回 404）
     * - 兼容 pageData / list / records / rows / data / items 字段
     * - 逐条 try/catch 解析，不过滤无 GPS / 离线 / 分享车
     * - 兼容 hasNext == true 或 pages > nowPageIndex 自动分页拉取并按 carId 去重
     */
    suspend fun getUserCarPage(nowPageIndex: Int = 1, pageSize: Int = 20): ApiResult<List<UserCar>> {
        val deduped = LinkedHashMap<String, UserCar>()
        val skipReasons = mutableListOf<String>()
        var currentPage = nowPageIndex.coerceAtLeast(1)
        var fetchedPages = 0
        var totalRawCount = 0
        var totalParsedCount = 0

        while (fetchedPages < 20) {
            val body = buildJsonObject {
                put("nowPageIndex", currentPage.toString())
                put("pageSize", pageSize.toString())
            }
            var hasMore = false
            val pageRes = postJson(
                path = "app/userCarPage",
                jsonBody = body
            ) { data, _, _ ->
                logResponseSchema("app/userCarPage", data)
                val arr = extractArray(data)
                totalRawCount += arr.size

                arr.forEachIndexed { idx, el ->
                    try {
                        val obj = el as? JsonObject
                        if (obj == null) {
                            skipReasons.add("p${currentPage}[$idx]:nonObject")
                            return@forEachIndexed
                        }
                        val id = obj.strOrNull("carId")
                            ?: obj.strOrNull("id")
                            ?: ""
                        if (id.isBlank()) {
                            skipReasons.add("p${currentPage}[$idx]:missing=carId")
                            return@forEachIndexed
                        }
                        val car = UserCar(
                            carId = id,
                            carName = obj.strOrNull("carNickName")?.takeIf { it.isNotBlank() }
                                ?: obj.strOrNull("carName")?.takeIf { it.isNotBlank() }
                                ?: obj.strOrNull("carType")?.takeIf { it.isNotBlank() }
                                ?: "我的台铃电动车",
                            modelType = obj.intOrNull("modelType"),
                            frame = obj.strOrNull("frame").orEmpty(),
                            imei = obj.strOrNull("imei").orEmpty(),
                            online = obj.boolOrFalse("online"),
                            carPhoto = obj.strOrNull("carPhoto") ?: obj.strOrNull("carImg"),
                            shareCarFlag = obj.boolOrFalse("shareCarFlag") ||
                                obj.boolOrFalse("isShare") ||
                                obj.intOrNull("shareFlag") == 1
                        )
                        deduped[id] = car
                        totalParsedCount++
                    } catch (e: Exception) {
                        skipReasons.add("p${currentPage}[$idx]:err=${e.javaClass.simpleName}")
                    }
                }

                if (data is JsonObject) {
                    val hasNextFlag = data.boolOrFalse("hasNext")
                    val totalPages = data.intOrNull("pages") ?: 0
                    val serverPage = data.intOrNull("nowPageIndex") ?: currentPage
                    hasMore = (hasNextFlag || (totalPages > 0 && serverPage < totalPages)) && arr.isNotEmpty()
                }
                ApiResult.Success(Unit)
            }

            fetchedPages++
            when (pageRes) {
                is ApiResult.AuthExpired -> return pageRes
                is ApiResult.Error -> {
                    if (fetchedPages == 1) return pageRes
                    break
                }
                is ApiResult.Success -> {
                    if (!hasMore) break
                    currentPage++
                }
            }
        }

        val reasonSummary = if (skipReasons.isEmpty()) "none" else skipReasons.take(10).joinToString(",")
        DiagnosticLogger.log(
            DiagCategory.NET,
            "userCarPage parsed pages=$fetchedPages rawCount=$totalRawCount parsedCount=$totalParsedCount uniqueCount=${deduped.size} skippedCount=${skipReasons.size} reasons=[$reasonSummary]"
        )
        return ApiResult.Success(deduped.values.toList())
    }

    /**
     * 修正路径：POST app/mine/batteryInfo（原 app/centralControl/batteryInfo 返回 404）
     */
    suspend fun getBatteryInfo(): ApiResult<BatteryInfo> {
        return postJson(
            path = "app/mine/batteryInfo",
            jsonBody = buildJsonObject {}
        ) { data, _, _ ->
            logResponseSchema("app/mine/batteryInfo", data)
            val obj = data as? JsonObject
                ?: return@postJson ApiResult.Error("未获取到电池健康信息")
            ApiResult.Success(
                BatteryInfo(
                    healthScore = obj.intOrNull("batteryScore") ?: obj.intOrNull("healthScore"),
                    cycleCount = obj.intOrNull("loopCount") ?: obj.intOrNull("cycleCount"),
                    temperature = obj.doubleOrNull("temperature") ?: obj.doubleOrNull("batteryTemp"),
                    voltage = obj.doubleOrNull("voltage"),
                    batteryType = obj.strOrNull("batterySpecLabel")
                        ?: obj.strOrNull("batteryTypeLabel")
                        ?: obj.strOrNull("batteryType")
                        ?: obj.strOrNull("capacitance")
                )
            )
        }
    }

    suspend fun getBikeInfo(carId: String): ApiResult<BikeInfo> {
        val body = buildJsonObject { put("carId", carId) }
        return postJson(
            path = "app/getBikeInfo",
            jsonBody = body
        ) { data, _, _ ->
            logResponseSchema("app/getBikeInfo", data)
            val obj = data as? JsonObject ?: return@postJson ApiResult.Error("未获取到车型档案")
            ApiResult.Success(
                BikeInfo(
                    carId = obj.strOrNull("carId") ?: carId,
                    carName = obj.strOrNull("carName") ?: obj.strOrNull("carNickName").orEmpty(),
                    modelName = obj.strOrNull("carModel")
                        ?: obj.strOrNull("modelName")
                        ?: obj.strOrNull("carType")
                        ?: obj.strOrNull("carName").orEmpty(),
                    color = obj.strOrNull("carColor")
                        ?: obj.strOrNull("color")
                        ?: obj.strOrNull("colour").orEmpty(),
                    frame = obj.strOrNull("frame")
                        ?: obj.strOrNull("vin")
                        ?: obj.strOrNull("carFrame").orEmpty(),
                    carPhoto = obj.strOrNull("carPhoto") ?: obj.strOrNull("carImg")
                )
            )
        }
    }

    suspend fun getAbility(carId: String): ApiResult<VehicleAbility> {
        val body = buildJsonObject { put("carId", carId) }
        return postJson(
            path = "app/centralControl/getAbility",
            jsonBody = body
        ) { data, _, _ ->
            val obj = data as? JsonObject ?: return@postJson ApiResult.Success(VehicleAbility())
            ApiResult.Success(
                VehicleAbility(
                    supportRemoteControl = obj.boolOrDefault("supportRemoteControl", true),
                    supportSeatLock = obj.boolOrDefault("supportSeatLock", true),
                    supportFence = obj.boolOrDefault("supportFence", true),
                    supportMute = obj.boolOrDefault("supportMute", true),
                    supportTrack = obj.boolOrDefault("supportTrack", true)
                )
            )
        }
    }

    /**
     * 修正路径：POST app/car/getCarSysSettings（原 app/centralControl/getCarSysSettings 返回 404）
     */
    suspend fun getCarSysSettings(carId: String, imei: String? = null): ApiResult<CarSysSettings> {
        val body = buildJsonObject {
            put("carId", carId)
            if (!imei.isNullOrBlank()) put("imei", imei)
        }
        return postJson(
            path = "app/car/getCarSysSettings",
            jsonBody = body
        ) { data, _, _ ->
            logResponseSchema("app/car/getCarSysSettings", data)
            val obj = data as? JsonObject ?: return@postJson ApiResult.Success(CarSysSettings())
            ApiResult.Success(
                CarSysSettings(
                    muteMode = obj.boolOrFalse("muteMode") || obj.boolOrFalse("muteStatus"),
                    autoLock = obj.boolOrDefault("autoLock", true),
                    vibrationSensitivity = obj.intOrNull("vibrationSensitivity")
                        ?: obj.intOrNull("sensitivity")
                        ?: 2
                )
            )
        }
    }

    suspend fun getFirmVersion(imei: String): ApiResult<FirmVersion> {
        val body = buildJsonObject { put("imei", imei) }
        return postJson(
            path = "app/car/firmVersion",
            jsonBody = body
        ) { data, _, _ ->
            logResponseSchema("app/car/firmVersion", data)
            when (data) {
                is JsonObject -> {
                    fun firstNonBlank(vararg keys: String): String? =
                        keys.firstNotNullOfOrNull { k ->
                            data.strOrNull(k)?.trim()?.takeIf { it.isNotEmpty() && it != "--" }
                        }

                    val central = firstNonBlank(
                        "centralVersion", "currentVersion", "version", "mcuVersion", "tboxVersion"
                    ) ?: "--"
                    val gpsBle = firstNonBlank(
                        "bleVersion", "gpsBleVersion", "gpsVersion", "btVersion", "bluetoothVersion"
                    )
                    // 实测 app/car/firmVersion 返回 {alarmVersion, centralVersion, fxVersion, motorCtrlVersion, bleVersion}
                    // 其中智能中控蓝牙（如 BB_W851_V1.0.09）通常落在 alarmVersion，空字符串需过滤
                    val smartBleOrEcu = firstNonBlank(
                        "alarmVersion",
                        "centralBleVersion",
                        "smartBleVersion",
                        "controlBleVersion",
                        "ecuBleVersion",
                        "motorCtrlVersion",
                        "fxVersion",
                        "ecuVersion"
                    )
                    DiagnosticLogger.log(
                        DiagCategory.NET,
                        "firmVersion parsed central=${central != "--"} ble=${gpsBle != null} smartOrEcu=${smartBleOrEcu != null} " +
                            "(hasAlarm=${firstNonBlank("alarmVersion") != null} hasMotor=${firstNonBlank("motorCtrlVersion") != null} hasFx=${firstNonBlank("fxVersion") != null})"
                    )
                    ApiResult.Success(
                        FirmVersion(
                            centralVersion = central,
                            bleVersion = gpsBle,
                            motorCtrlVersion = smartBleOrEcu,
                            latestVersion = firstNonBlank("latestVersion", "newVersion"),
                            hasUpdate = data.boolOrFalse("hasUpdate") || data.boolOrFalse("needUpdate")
                        )
                    )
                }
                is JsonArray -> {
                    var central: String? = null
                    var gpsBle: String? = null
                    var smartBle: String? = null
                    var latest: String? = null
                    var hasUpd = false
                    data.forEach { el ->
                        val item = el as? JsonObject ?: return@forEach
                        val label = (item.strOrNull("name") ?: item.strOrNull("title") ?: item.strOrNull("type") ?: "").lowercase(Locale.US)
                        val ver = item.strOrNull("version") ?: item.strOrNull("currentVersion") ?: item.strOrNull("firmVersion")
                        if (item.boolOrFalse("hasUpdate") || item.boolOrFalse("needUpdate")) hasUpd = true
                        item.strOrNull("latestVersion")?.takeIf { it.isNotBlank() }?.let { latest = it }
                        when {
                            label.contains("gps") || label.contains("定位") -> if (gpsBle == null) gpsBle = ver
                            label.contains("中控蓝牙") || label.contains("智能中控") || label.contains("ble") || label.contains("bt") -> {
                                if (smartBle == null) smartBle = ver else if (gpsBle == null) gpsBle = ver
                            }
                            label.contains("4g") || label.contains("中控") || label.contains("tbox") -> if (central == null) central = ver
                            else -> {
                                if (central == null) central = ver
                                else if (gpsBle == null) gpsBle = ver
                                else if (smartBle == null) smartBle = ver
                            }
                        }
                    }
                    ApiResult.Success(
                        FirmVersion(
                            centralVersion = central ?: "--",
                            bleVersion = gpsBle,
                            motorCtrlVersion = smartBle,
                            latestVersion = latest,
                            hasUpdate = hasUpd
                        )
                    )
                }
                else -> ApiResult.Error("未获取到固件版本")
            }
        }
    }

    /**
     * 按优先级尝试获取总里程（km）：
     * 1. 本地缓存成功的 riding_key
     * 2. 当前年月 + 周序号（Calendar.WEEK_OF_MONTH 补两位，格式 YYYYMMWW）
     * 3. 上一周序号
     */
    suspend fun fetchTotalMileageFromRidingDetail(carFrame: String?): ApiResult<Double> {
        val candidateKeys = buildList {
            credentialStore.ridingKey?.takeIf { it.isNotBlank() }?.let { add(it) }
            val currentCal = Calendar.getInstance()
            val curKey = formatWeekKey(currentCal)
            if (curKey !in this) add(curKey)
            val prevCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -7) }
            val prevKey = formatWeekKey(prevCal)
            if (prevKey !in this) add(prevKey)
        }

        var lastError: ApiResult<Double> = ApiResult.Error("未获取到有效总里程")
        for (key in candidateKeys) {
            when (val res = getRidingDetail(weekKey = key, carFrame = carFrame)) {
                is ApiResult.Success -> {
                    val km = res.data.totalMileage
                    if (km != null && km in 1.0..1_000_000.0) {
                        credentialStore.ridingKey = key
                        return ApiResult.Success(km)
                    }
                }
                is ApiResult.AuthExpired -> return res
                is ApiResult.Error -> lastError = res
            }
        }
        return lastError
    }

    suspend fun getRidingDetail(weekKey: String, carFrame: String? = null): ApiResult<RidingDetail> {
        val body = JSONObject().apply {
            put("model", "weeks")
            put("key", weekKey)
            if (!carFrame.isNullOrBlank()) put("carFrame", carFrame)
        }
        return postOrgJson(
            path = "app/appRiding/getRidingDetail",
            jsonBody = body
        ) { root ->
            val dataObj = root.optJSONObject("data")
                ?: return@postOrgJson ApiResult.Error("未获取到骑行汇总")

            val rawTotal = listOf("totalMileage", "totalMileageKm", "allMileage", "sumMileage")
                .firstNotNullOfOrNull { key -> dataObj.optSafeDouble(key) }
            val normalizedTotal = rawTotal
                ?.let { if (it > 200_000.0) it / 1000.0 else it }
                ?.takeIf { it in 1.0..1_000_000.0 }

            val rawWeek = dataObj.optSafeDouble("weekMileage")
            val normalizedWeek = rawWeek?.let { if (it > 200_000.0) it / 1000.0 else it }

            ApiResult.Success(RidingDetail(totalMileage = normalizedTotal, weekMileage = normalizedWeek))
        }
    }

    /**
     * 按月行程列表：
     * - 根/日汇总 totalMileage 与单次 deviceTravelDtoList[].mileage 单位均为米（m），全部 / 1000.0 转为 km
     * - 汇总 totalTime 单位为秒（s）
     * - 单次行程通过 days/hours/min/sec 计算时长（缺失时用 endTime - startTime 兜底）
     * - 单次行程直接读取 averageSpeed、maxSpeed、startAllowance/endAllowance/consumeAllowance、startAddress/endAddress
     */
    suspend fun getDeviceTravel(uid: String, queryMonth: String, frame: String): ApiResult<TravelPageResult> {
        val body = JSONObject().apply {
            put("uid", uid)
            put("queryMonth", queryMonth)
            put("frame", frame)
        }
        return postOrgJson(
            path = "app/centralControl/deviceTravel",
            jsonBody = body
        ) { root ->
            val dataAny = root.opt("data")
            val dataObj = dataAny as? JSONObject

            val rootTotalMileageKm = dataObj?.optSafeDouble("totalMileage")?.let { it / 1000.0 }
            val rootTotalTimeSec = dataObj?.optSafeLong("totalTime")

            var sumDayMileageMeters = 0.0
            var hasDayMileage = false
            var sumDayTimeSec = 0L
            var hasDayTime = false

            val arr = extractOrgJsonArray(dataAny)
            val trips = mutableListOf<TravelSummary>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val nested = extractNestedTravelArray(obj)
                if (nested != null && nested.length() > 0) {
                    obj.optSafeDouble("totalMileage")?.let {
                        sumDayMileageMeters += it
                        hasDayMileage = true
                    }
                    obj.optSafeLong("totalTime")?.let {
                        sumDayTimeSec += it
                        hasDayTime = true
                    }
                    for (j in 0 until nested.length()) {
                        val sub = nested.optJSONObject(j) ?: continue
                        trips.add(parseOrgTravelSummary(sub))
                    }
                } else {
                    trips.add(parseOrgTravelSummary(obj))
                }
            }

            val resolvedMileageKm = rootTotalMileageKm
                ?: if (hasDayMileage) sumDayMileageMeters / 1000.0 else trips.sumOf { it.mileageKm }
            val resolvedTimeSec = rootTotalTimeSec
                ?: if (hasDayTime) sumDayTimeSec else trips.sumOf { it.durationSeconds }

            ApiResult.Success(
                TravelPageResult(
                    totalMileageKm = resolvedMileageKm,
                    totalTimeSeconds = resolvedTimeSec,
                    trips = trips
                )
            )
        }
    }

    suspend fun getDeviceTravelDetail(deviceTravelId: String): ApiResult<List<TravelTrackPoint>> {
        val body = JSONObject().apply {
            put("deviceTravelId", deviceTravelId)
        }
        return postOrgJson(
            path = "app/centralControl/deviceTravelDetail",
            jsonBody = body
        ) { root ->
            val arr = extractOrgJsonArray(root.opt("data"))
            val points = mutableListOf<TravelTrackPoint>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optSafeDouble("lat") ?: obj.optSafeDouble("latitude") ?: continue
                val lng = obj.optSafeDouble("lng") ?: obj.optSafeDouble("longitude") ?: continue
                if (lat == 0.0 || lng == 0.0) continue
                if (lng !in 73.0..136.0 || lat !in 3.0..54.0) continue
                points.add(
                    TravelTrackPoint(
                        lat = lat,
                        lng = lng,
                        time = obj.optSafeString("time")
                            ?: obj.optSafeString("reportTime")
                            ?: obj.optSafeString("gpsTime")
                            ?: "--"
                    )
                )
            }
            ApiResult.Success(points)
        }
    }

    suspend fun getSimDetail(iccid: String): ApiResult<SimDetail> {
        val body = buildJsonObject { put("iccId", iccid) }
        return postJson(
            path = "app/sim/queryDetail",
            jsonBody = body
        ) { data, _, _ ->
            logResponseSchema("app/sim/queryDetail", data)
            val obj = data as? JsonObject ?: return@postJson ApiResult.Error("未获取到 SIM 卡信息")

            val rawTotal = obj.strOrNull("totalFlow") ?: obj.strOrNull("totalMb") ?: obj.strOrNull("totalData")
            val rawUsed = obj.strOrNull("usedFlow") ?: obj.strOrNull("usedMb") ?: obj.strOrNull("usedData")
            val rawLeft = obj.strOrNull("leftFlow") ?: obj.strOrNull("leftMb") ?: obj.strOrNull("leftData")

            val totalMb = parseFlowToMb(rawTotal)
            val leftMb = parseFlowToMb(rawLeft)
            val parsedUsedMb = parseFlowToMb(rawUsed)
            val resolvedUsedMb = when {
                parsedUsedMb != null && parsedUsedMb > 0.0 -> parsedUsedMb
                totalMb != null && leftMb != null && totalMb >= leftMb -> (totalMb - leftMb).coerceAtLeast(0.0)
                else -> parsedUsedMb
            }

            DiagnosticLogger.log(
                DiagCategory.NET,
                "sim/queryDetail flow parsed: totalRawUnit=${detectFlowUnit(rawTotal)} usedRawUnit=${detectFlowUnit(rawUsed)} leftRawUnit=${detectFlowUnit(rawLeft)} -> usedMb=${resolvedUsedMb?.let { String.format(Locale.US, "%.1f", it) }} totalMb=${totalMb?.let { String.format(Locale.US, "%.1f", it) }}"
            )

            ApiResult.Success(
                SimDetail(
                    iccid = obj.strOrNull("iccid") ?: obj.strOrNull("iccId") ?: iccid,
                    usedMb = resolvedUsedMb,
                    totalMb = totalMb,
                    expireDate = obj.strOrNull("expireDate") ?: obj.strOrNull("expiredTime")
                )
            )
        }
    }

    suspend fun getFenceData(carId: String): ApiResult<FenceData> {
        val body = buildJsonObject { put("carId", carId) }
        return postJson(
            path = "app/device/getFenceData",
            jsonBody = body
        ) { data, _, _ ->
            val obj = data as? JsonObject ?: return@postJson ApiResult.Error("未获取到电子围栏配置")
            logResponseSchema("app/device/getFenceData", obj)
            val minR = (obj.intOrNull("fenceRadiusMin") ?: 100).coerceAtLeast(50)
            val maxR = (obj.intOrNull("fenceRadiusMax") ?: 1000).coerceAtLeast(minR + 100)
            val rawRadius = obj.intOrNull("fenceRadius")
                ?: obj.intOrNull("range")
                ?: obj.intOrNull("radius")
                ?: minR
            // 台铃部分中控在 100m-1000m 区间用 1..10 表示百米档位（如 1 -> 100m）；更大范围可能用公里档位
            val normalizedRadius = when {
                rawRadius in 1..20 && minR >= 100 && maxR <= 2000 -> (rawRadius * 100).coerceIn(minR, maxR)
                rawRadius in 1..20 && maxR > 2000 -> (rawRadius * 1000).coerceIn(minR, maxR)
                else -> rawRadius.coerceIn(minR, maxR)
            }
            val parsedLat = obj.doubleOrNull("lat")
                ?: obj.doubleOrNull("latitude")
                ?: obj.doubleOrNull("fenceLat")
                ?: obj.doubleOrNull("centerLat")
            val parsedLng = obj.doubleOrNull("lng")
                ?: obj.doubleOrNull("longitude")
                ?: obj.doubleOrNull("fenceLng")
                ?: obj.doubleOrNull("centerLng")
            val hasValidCoord = parsedLat != null && parsedLng != null &&
                parsedLat in 3.0..54.0 && parsedLng in 73.0..136.0
            DiagnosticLogger.log(
                DiagCategory.NET,
                "fence parsed rawRadius=$rawRadius normalized=$normalizedRadius minR=$minR maxR=$maxR validCoord=$hasValidCoord"
            )
            ApiResult.Success(
                FenceData(
                    carId = obj.strOrNull("carId") ?: carId,
                    imei = obj.strOrNull("imei") ?: credentialStore.imei.orEmpty(),
                    lat = if (hasValidCoord) parsedLat!! else 0.0,
                    lng = if (hasValidCoord) parsedLng!! else 0.0,
                    fenceRadius = normalizedRadius,
                    fenceRadiusMin = minR,
                    fenceRadiusMax = maxR,
                    fenceSwitch = obj.strOrNull("fenceSwitch") == "1" || obj.boolOrFalse("fenceSwitch"),
                    fenceTimeFr = obj.strOrNull("fenceTimeFr") ?: "00:00",
                    fenceTimeTo = obj.strOrNull("fenceTimeTo") ?: "23:59"
                )
            )
        }
    }

    suspend fun updateFenceData(fence: FenceData): ApiResult<String> {
        val body = buildJsonObject {
            put("carId", fence.carId)
            put("imei", fence.imei)
            put("lat", String.format(Locale.US, "%.6f", fence.lat))
            put("lng", String.format(Locale.US, "%.6f", fence.lng))
            put("range", fence.fenceRadius.toString())
            put("fenceRadius", fence.fenceRadius.toString())
            put("fenceRadiusMax", fence.fenceRadiusMax.toString())
            put("fenceRadiusMin", fence.fenceRadiusMin.toString())
            put("fenceSwitch", if (fence.fenceSwitch) "1" else "0")
            put("fenceTimeFr", fence.fenceTimeFr)
            put("fenceTimeTo", fence.fenceTimeTo)
        }
        return postJson(
            path = "app/device/updFenceData",
            jsonBody = body
        ) { _, _, msg ->
            ApiResult.Success(msg.ifBlank { "围栏设置已保存" })
        }
    }

    /**
     * 可选逆地理编码（仅当用户主动填写了高德/腾讯 API Key 时调用 HTTPS regeo 接口）。
     */
    suspend fun reverseGeocode(
        lat: Double,
        lng: Double,
        provider: RegeoProvider,
        apiKey: String
    ): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val (gcjLat, gcjLng) = com.personal.lingdong.data.CoordTransform.wgs84ToGcj02(lat, lng)
        val url = when (provider) {
            RegeoProvider.AMAP -> {
                "https://restapi.amap.com/v3/geocode/regeo".toHttpUrl().newBuilder()
                    .addQueryParameter("key", apiKey)
                    .addQueryParameter("location", String.format(Locale.US, "%.6f,%.6f", gcjLng, gcjLat))
                    .build()
            }
            RegeoProvider.TENCENT -> {
                "https://apis.map.qq.com/ws/geocoder/v1/".toHttpUrl().newBuilder()
                    .addQueryParameter("key", apiKey)
                    .addQueryParameter("location", String.format(Locale.US, "%.6f,%.6f", gcjLat, gcjLng))
                    .build()
            }
        }
        val req = Request.Builder().url(url).get().build()
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    DiagnosticLogger.log(DiagCategory.NET, "regeo(${provider.key}) HTTP ${resp.code}")
                    return@withContext null
                }
                val raw = resp.body?.string().orEmpty()
                val obj = JSONObject(raw)
                when (provider) {
                    RegeoProvider.AMAP -> obj.optJSONObject("regeocode")?.optSafeString("formatted_address")
                    RegeoProvider.TENCENT -> obj.optJSONObject("result")?.optSafeString("address")
                }
            }
        } catch (e: Exception) {
            DiagnosticLogger.log(DiagCategory.ERROR, "regeo(${provider.key}) failed: ${e.javaClass.simpleName}")
            null
        }
    }

    // ==================== 底层统一请求与诊断日志 ====================

    private suspend fun <T> postJson(
        path: String,
        jsonBody: JsonObject,
        queryParams: Map<String, String> = emptyMap(),
        authenticated: Boolean = true,
        mapper: (data: JsonElement?, headers: Map<String, String>, msg: String) -> ApiResult<T>
    ): ApiResult<T> {
        return postRaw(
            path = path,
            requestBody = jsonBody.toString().toRequestBody(JSON_MEDIA_TYPE),
            queryParams = queryParams,
            authenticated = authenticated,
            mapper = mapper
        )
    }

    private suspend fun executeCancellable(call: okhttp3.Call): okhttp3.Response =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }

                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    if (cont.isActive) {
                        cont.resume(response) { _, r, _ -> runCatching { r.close() } }
                    } else {
                        runCatching { response.close() }
                    }
                }
            })
        }

    private suspend fun <T> postRaw(
        path: String,
        requestBody: RequestBody,
        queryParams: Map<String, String> = emptyMap(),
        authenticated: Boolean = true,
        mapper: (data: JsonElement?, headers: Map<String, String>, msg: String) -> ApiResult<T>
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val urlBuilder = (BASE_URL + path).toHttpUrl().newBuilder()
        queryParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val authValue = if (authenticated) credentialStore.authorizationToken.orEmpty() else ""

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Forward-Service-Ip", "localhost")
            .header("language", "zh_CN")
            .header("Authorization", authValue)
            .post(requestBody)
            .build()

        try {
            executeCancellable(client.newCall(request)).use { response ->
                val elapsed = System.currentTimeMillis() - startMs
                val httpCode = response.code
                val rawBody = response.body?.string().orEmpty()
                val headerMap = mutableMapOf<String, String>()
                for (i in 0 until response.headers.size) {
                    headerMap[response.headers.name(i)] = response.headers.value(i)
                }

                DiagnosticLogger.log(DiagCategory.NET, "POST $path -> HTTP $httpCode (${elapsed}ms)")

                if (httpCode == 401) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path auth expired (HTTP 401)")
                    return@withContext ApiResult.AuthExpired("登录态已过期，请重新验证登录")
                }
                if (httpCode !in 200..299) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path failed HTTP $httpCode")
                    return@withContext ApiResult.Error("服务端异常（HTTP $httpCode）", httpCode.toString())
                }
                if (rawBody.isBlank()) {
                    return@withContext ApiResult.Error("服务端返回空响应")
                }

                val root = runCatching { json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull()
                    ?: run {
                        DiagnosticLogger.log(DiagCategory.ERROR, "POST $path JSON parse failed")
                        return@withContext ApiResult.Error("响应 JSON 格式异常")
                    }

                val codeStr = root.strOrNull("code").orEmpty()
                val msg = root.strOrNull("msg").orEmpty()
                val data = root["data"]?.takeIf { it !is JsonNull }

                if (codeStr == "401" || msg.contains("登录失效") || msg.contains("重新登录")) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path session expired code=$codeStr")
                    return@withContext ApiResult.AuthExpired(msg.ifBlank { "会话已失效，请重新登录" })
                }

                if (codeStr.isEmpty() || codeStr == "0") {
                    mapper(data, headerMap, msg)
                } else {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path biz error code=$codeStr msg=$msg")
                    ApiResult.Error(msg.ifBlank { "请求失败（code=$codeStr）" }, codeStr)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IOException) {
            DiagnosticLogger.log(DiagCategory.ERROR, "POST $path IO error: ${e.javaClass.simpleName}")
            ApiResult.Error("网络连接失败，请检查网络或 TLS 连接")
        } catch (e: Exception) {
            DiagnosticLogger.log(DiagCategory.ERROR, "POST $path exception: ${e.javaClass.simpleName}")
            ApiResult.Error("请求异常：${e.localizedMessage ?: "未知错误"}")
        }
    }

    private suspend fun <T> postOrgJson(
        path: String,
        jsonBody: JSONObject,
        authenticated: Boolean = true,
        mapper: (root: JSONObject) -> ApiResult<T>
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val authValue = if (authenticated) credentialStore.authorizationToken.orEmpty() else ""
        val request = Request.Builder()
            .url(BASE_URL + path)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Forward-Service-Ip", "localhost")
            .header("language", "zh_CN")
            .header("Authorization", authValue)
            .post(jsonBody.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            executeCancellable(client.newCall(request)).use { response ->
                val elapsed = System.currentTimeMillis() - startMs
                val httpCode = response.code
                val rawBody = response.body?.string().orEmpty()
                DiagnosticLogger.log(DiagCategory.NET, "POST $path -> HTTP $httpCode (${elapsed}ms)")

                if (httpCode == 401) {
                    return@withContext ApiResult.AuthExpired("登录态已过期，请重新验证登录")
                }
                if (httpCode !in 200..299) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path HTTP $httpCode")
                    return@withContext ApiResult.Error("服务端异常（HTTP $httpCode）", httpCode.toString())
                }
                if (rawBody.isBlank()) {
                    return@withContext ApiResult.Error("服务端返回空响应")
                }

                val root = try {
                    JSONObject(rawBody)
                } catch (e: Exception) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path org.json parse error: ${e.javaClass.simpleName}")
                    return@withContext ApiResult.Error("行程数据格式异常，请稍后重试")
                }

                val codeStr = root.optSafeString("code").orEmpty()
                val msg = root.optSafeString("msg").orEmpty()
                if (codeStr == "401" || msg.contains("登录失效") || msg.contains("重新登录")) {
                    return@withContext ApiResult.AuthExpired(msg.ifBlank { "会话已失效，请重新登录" })
                }

                if (codeStr.isEmpty() || codeStr == "0") {
                    try {
                        mapper(root)
                    } catch (e: Exception) {
                        DiagnosticLogger.log(DiagCategory.ERROR, "POST $path mapper error: ${e.javaClass.simpleName}: ${e.message}")
                        ApiResult.Error("行程数据解析异常，请点击重试")
                    }
                } else {
                    DiagnosticLogger.log(DiagCategory.ERROR, "POST $path biz error code=$codeStr msg=$msg")
                    ApiResult.Error(msg.ifBlank { "请求失败（code=$codeStr）" }, codeStr)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IOException) {
            DiagnosticLogger.log(DiagCategory.ERROR, "POST $path IO error: ${e.javaClass.simpleName}")
            ApiResult.Error("网络连接失败，请检查网络或 TLS 连接")
        } catch (e: Exception) {
            DiagnosticLogger.log(DiagCategory.ERROR, "POST $path exception: ${e.javaClass.simpleName}")
            ApiResult.Error("行程加载失败，请点击重试")
        }
    }

    private fun extractOrgJsonArray(dataAny: Any?): JSONArray {
        if (dataAny == null || dataAny == JSONObject.NULL) return JSONArray()
        if (dataAny is JSONArray) return dataAny
        if (dataAny is JSONObject) {
            val keys = listOf("list", "records", "data", "deviceTravelDtoList", "rows", "items")
            for (k in keys) {
                val arr = dataAny.optJSONArray(k)
                if (arr != null) return arr
            }
            val nestedObj = dataAny.optJSONObject("data")
            if (nestedObj != null) {
                for (k in keys) {
                    val arr = nestedObj.optJSONArray(k)
                    if (arr != null) return arr
                }
            }
        }
        return JSONArray()
    }

    private fun extractNestedTravelArray(obj: JSONObject): JSONArray? {
        val keys = listOf("deviceTravelDtoList", "list", "records", "travels", "detailList", "children")
        for (k in keys) {
            val arr = obj.optJSONArray(k)
            if (arr != null) return arr
        }
        return null
    }

    private fun parseOrgTravelSummary(obj: JSONObject): TravelSummary {
        val id = obj.optSafeString("deviceTravelId")
            ?: obj.optSafeString("travelId")
            ?: obj.optSafeString("id")
            ?: ""
        val start = obj.optSafeString("startTime")
            ?: obj.optSafeString("beginTime")
            ?: obj.optSafeString("travelDate")
            ?: ""
        val end = obj.optSafeString("endTime")
            ?: obj.optSafeString("finishTime")
            ?: ""

        // deviceTravelDtoList[].mileage 为米（m），必须 / 1000.0 转为 km
        val mileageMeters = obj.optSafeDouble("mileage") ?: obj.optSafeDouble("distance")
        val mileageKm = if (mileageMeters != null) {
            mileageMeters / 1000.0
        } else {
            obj.optSafeDouble("mileageKm") ?: 0.0
        }

        // 单次行程无 totalTime，使用 days / hours / min / sec 组合计算，缺失时以 endTime - startTime 兜底
        val days = obj.optSafeLong("days") ?: 0L
        val hours = obj.optSafeLong("hours") ?: 0L
        val mins = obj.optSafeLong("min") ?: obj.optSafeLong("mins") ?: obj.optSafeLong("minutes") ?: 0L
        val secs = obj.optSafeLong("sec") ?: obj.optSafeLong("secs") ?: obj.optSafeLong("seconds") ?: 0L
        val combinedSec = days * 86_400L + hours * 3_600L + mins * 60L + secs

        val durationSec = when {
            combinedSec > 0L -> combinedSec
            (obj.optSafeLong("totalTime") ?: 0L) > 0L -> obj.optSafeLong("totalTime") ?: 0L
            (obj.optSafeLong("durationMinutes") ?: 0L) > 0L -> (obj.optSafeLong("durationMinutes") ?: 0L) * 60L
            else -> diffTimestampsSeconds(start, end)
        }

        val avgSpeed = obj.optSafeDouble("averageSpeed")
            ?: obj.optSafeDouble("avgSpeedKmh")
            ?: obj.optSafeDouble("avgSpeed")
            ?: if (durationSec > 0L && mileageKm > 0.0) (mileageKm / (durationSec / 3600.0)) else 0.0

        val maxSpeed = obj.optSafeInt("maxSpeed")
        val startAllowance = obj.optSafeInt("startAllowance")
        val endAllowance = obj.optSafeInt("endAllowance")
        val consumeAllowance = obj.optSafeInt("consumeAllowance")
            ?: if (startAllowance != null && endAllowance != null) (startAllowance - endAllowance).coerceAtLeast(0) else null

        return TravelSummary(
            deviceTravelId = id,
            startTime = start,
            endTime = end,
            mileageKm = mileageKm.coerceAtLeast(0.0),
            durationSeconds = durationSec.coerceAtLeast(0L),
            averageSpeedKmh = avgSpeed.coerceAtLeast(0.0),
            maxSpeedKmh = maxSpeed,
            startAllowance = startAllowance,
            endAllowance = endAllowance,
            consumeAllowance = consumeAllowance,
            startAddress = sanitizeAddressText(obj.optSafeString("startAddress")),
            endAddress = sanitizeAddressText(obj.optSafeString("endAddress"))
        )
    }

    private fun sanitizeAddressText(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        // 过滤服务端直接返回裸经纬度（如 116.47210693,39.912345）的情况
        if (RAW_COORD_ADDRESS_REGEX.matches(text)) return null
        return text
    }

    private fun diffTimestampsSeconds(start: String, end: String): Long {
        if (start.isBlank() || end.isBlank()) return 0L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        return try {
            val s = fmt.parse(start)?.time ?: return 0L
            val e = fmt.parse(end)?.time ?: return 0L
            ((e - s) / 1000L).coerceAtLeast(0L)
        } catch (_: Exception) {
            0L
        }
    }

    private fun extractArray(element: JsonElement?): JsonArray {
        return when (element) {
            is JsonArray -> element
            is JsonObject -> {
                listOf("pageData", "list", "records", "rows", "data", "items")
                    .firstNotNullOfOrNull { key -> element[key] as? JsonArray }
                    ?: JsonArray(emptyList())
            }
            else -> JsonArray(emptyList())
        }
    }

    private fun JsonObject.strOrNull(key: String): String? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        return (el as? JsonPrimitive)?.content?.takeIf { it != "null" }
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val raw = strOrNull(key) ?: return null
        return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt()
    }

    private fun JsonObject.doubleOrNull(key: String): Double? {
        val raw = strOrNull(key) ?: return null
        return raw.toDoubleOrNull()
    }

    private fun JsonObject.boolOrFalse(key: String): Boolean {
        val raw = strOrNull(key)?.trim()?.lowercase() ?: return false
        return raw == "true" || raw == "1" || raw == "yes"
    }

    private fun JsonObject.boolOrDefault(key: String, default: Boolean): Boolean {
        val raw = strOrNull(key)?.trim()?.lowercase() ?: return default
        return when (raw) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> default
        }
    }

    private fun JSONObject.optSafeString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = opt(key) ?: return null
        if (v == JSONObject.NULL) return null
        val s = v.toString().trim()
        return if (s.isEmpty() || s.equals("null", ignoreCase = true) || s.equals("nan", ignoreCase = true)) null else s
    }

    private fun JSONObject.optSafeDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = opt(key) ?: return null
        if (v == JSONObject.NULL) return null
        val d = when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> v.toString().trim().toDoubleOrNull()
        } ?: return null
        return if (d.isNaN() || d.isInfinite()) null else d
    }

    private fun JSONObject.optSafeInt(key: String): Int? = optSafeDouble(key)?.toInt()

    private fun JSONObject.optSafeLong(key: String): Long? = optSafeDouble(key)?.toLong()

    private fun formatWeekKey(cal: Calendar): String {
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val weekOfMonth = cal.get(Calendar.WEEK_OF_MONTH).coerceAtLeast(1)
        return String.format(Locale.US, "%04d%02d%02d", year, month, weekOfMonth)
    }

    private data class ParsedPasswordInfo(
        val rawType: String,
        val keys: List<String>,
        val main: String?,
        val children: List<String>,
        val hasAny: Boolean
    )

    private fun parsePasswordInfo(el: JsonElement?): ParsedPasswordInfo {
        if (el == null || el is JsonNull) {
            return ParsedPasswordInfo("Null", emptyList(), null, emptyList(), false)
        }
        fun extractFromObject(obj: JsonObject, rawType: String): ParsedPasswordInfo {
            val keys = obj.keys.toList()
            val main = obj.strOrNull("main")
                ?: obj.strOrNull("Main")
                ?: obj.strOrNull("mainPassword")
                ?: obj.strOrNull("password")
            val childrenEl = obj["children"] ?: obj["Children"] ?: obj["childPasswords"] ?: obj["child"]
            val children = when (childrenEl) {
                is JsonArray -> childrenEl.mapNotNull { item ->
                    when (item) {
                        is JsonPrimitive -> item.content.trim().takeIf { it.isNotBlank() && it != "null" }
                        is JsonObject -> (item.strOrNull("password") ?: item.strOrNull("value") ?: item.strOrNull("pwd"))?.trim()?.takeIf { it.isNotBlank() }
                        else -> null
                    }
                }
                is JsonPrimitive -> listOfNotNull(childrenEl.content.trim().takeIf { it.isNotBlank() && it != "null" })
                else -> emptyList()
            }
            val cleanMain = main?.trim()?.takeIf { it.isNotBlank() }
            return ParsedPasswordInfo(
                rawType = rawType,
                keys = keys,
                main = cleanMain,
                children = children,
                hasAny = obj.isNotEmpty() || cleanMain != null || children.isNotEmpty()
            )
        }

        return when (el) {
            is JsonObject -> extractFromObject(el, "Obj")
            is JsonPrimitive -> {
                val raw = el.content.trim()
                if (raw.isBlank() || raw.equals("null", ignoreCase = true)) {
                    ParsedPasswordInfo("EmptyStr", emptyList(), null, emptyList(), false)
                } else if (raw.startsWith("{")) {
                    val nested = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                    if (nested != null) {
                        extractFromObject(nested, "JsonStr")
                    } else {
                        ParsedPasswordInfo("Str", emptyList(), raw, emptyList(), true)
                    }
                } else {
                    ParsedPasswordInfo("Str", emptyList(), raw, emptyList(), true)
                }
            }
            is JsonArray -> {
                val list = el.mapNotNull { item ->
                    (item as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() && it != "null" }
                }
                ParsedPasswordInfo("Arr(${el.size})", emptyList(), list.firstOrNull(), list.drop(1), list.isNotEmpty())
            }
        }
    }

    private fun logResponseSchema(path: String, data: JsonElement?) {
        val summary = when (data) {
            null -> "null"
            is JsonObject -> data.entries.joinToString(",") { (k, v) ->
                val typeName = when (v) {
                    is JsonNull -> "Null"
                    is JsonObject -> "Obj"
                    is JsonArray -> "Arr(${v.size})"
                    is JsonPrimitive -> when {
                        v.isString -> "Str"
                        v.content == "true" || v.content == "false" -> "Bool"
                        else -> "Num"
                    }
                }
                "$k:$typeName"
            }
            is JsonArray -> "Array(size=${data.size})"
            is JsonPrimitive -> "Primitive"
        }
        DiagnosticLogger.log(DiagCategory.NET, "schema $path -> {$summary}")
    }

    private fun parseHostPort(rawHost: String?, rawPort: Int?): Pair<String?, Int?> {
        val trimmed = rawHost?.trim()?.takeIf { it.isNotBlank() } ?: return null to rawPort
        val noScheme = trimmed
            .removePrefix("ssl://")
            .removePrefix("tcp://")
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
        val hostPart = noScheme.substringBefore(":").takeIf { it.isNotBlank() }
        val embeddedPort = noScheme.substringAfter(":", "").toIntOrNull()
        return hostPart to (rawPort?.takeIf { it > 0 } ?: embeddedPort)
    }

    private fun detectFlowUnit(raw: String?): String {
        val s = raw?.trim()?.uppercase(Locale.US) ?: return "null"
        return when {
            s.endsWith("GB") || s.endsWith("G") -> "GB"
            s.endsWith("MB") || s.endsWith("M") -> "MB"
            s.endsWith("KB") || s.endsWith("K") -> "KB"
            s.endsWith("B") -> "B"
            else -> {
                val n = s.toDoubleOrNull()
                if (n != null && n > 10_000.0) "num(KB)" else "num(MB)"
            }
        }
    }

    private fun parseFlowToMb(raw: String?): Double? {
        val s = raw?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return null
        val numPart = s.replace(Regex("[^0-9.]"), "").toDoubleOrNull() ?: return null
        if (numPart.isNaN() || numPart.isInfinite()) return null
        return when {
            s.endsWith("GB") || s.endsWith("G") -> numPart * 1024.0
            s.endsWith("MB") || s.endsWith("M") -> numPart
            s.endsWith("KB") || s.endsWith("K") -> numPart / 1024.0
            s.endsWith("B") -> numPart / (1024.0 * 1024.0)
            numPart > 10_000.0 -> numPart / 1024.0
            else -> numPart
        }
    }

    companion object {
        const val BASE_URL = "https://www.tailgdd.com/v1/api/"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val RAW_COORD_ADDRESS_REGEX = Regex("""^-?\d{1,3}\.\d+.*$""")
    }
}
