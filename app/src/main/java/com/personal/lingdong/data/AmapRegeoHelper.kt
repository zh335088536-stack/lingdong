package com.personal.lingdong.data

import android.content.Context
import android.content.pm.PackageManager
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.geocoder.RegeocodeResult
import com.personal.lingdong.BuildConfig
import com.personal.lingdong.LingDongApp
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 官方高德搜索 SDK 逆地理编码助手：
 * - 自动将台铃 GPS 原始 WGS-84 坐标纠偏为 GCJ-02 后查询；
 * - 同时支持 App 内填写的 Key、local.properties 注入的 Key 与 Manifest meta-data Key。
 */
object AmapRegeoHelper {

    fun isKeyConfigured(context: Context): Boolean {
        val inAppKey = (context.applicationContext as? LingDongApp)
            ?.credentialStore?.amapSdkKey?.trim().orEmpty()
        if (inAppKey.isNotBlank()) return true
        if (BuildConfig.AMAP_API_KEY.isNotBlank()) return true
        return runCatching {
            val info = context.packageManager.getApplicationInfo(
                context.packageName,
                PackageManager.GET_META_DATA
            )
            val meta = info.metaData?.getString("com.amap.api.v2.apikey")?.trim().orEmpty()
            meta.isNotBlank() && !meta.startsWith("\${")
        }.getOrDefault(false)
    }

    suspend fun resolveAddress(context: Context, lat: Double, lng: Double): String? {
        if (!isKeyConfigured(context)) return null
        if (lat !in 3.0..54.0 || lng !in 73.0..136.0) return null

        val (gcjLat, gcjLng) = CoordTransform.wgs84ToGcj02(lat, lng)

        return withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine { cont ->
                try {
                    val search = GeocodeSearch(context.applicationContext)
                    cont.invokeOnCancellation {
                        runCatching { search.setOnGeocodeSearchListener(null) }
                    }
                    search.setOnGeocodeSearchListener(object : GeocodeSearch.OnGeocodeSearchListener {
                        override fun onRegeocodeSearched(result: RegeocodeResult?, rCode: Int) {
                            val addr = if (rCode == 1000) {
                                val regeo = result?.regeocodeAddress
                                val poi = regeo?.pois?.firstOrNull()?.title?.takeIf { it.isNotBlank() }
                                val road = regeo?.roads?.firstOrNull()?.name?.takeIf { it.isNotBlank() }
                                val district = regeo?.district?.takeIf { it.isNotBlank() }
                                when {
                                    poi != null && district != null -> "$district · $poi"
                                    poi != null -> poi
                                    road != null && district != null -> "$district · $road"
                                    !regeo?.formatAddress.isNullOrBlank() -> regeo?.formatAddress
                                    else -> null
                                }
                            } else {
                                DiagnosticLogger.log(DiagCategory.NET, "AMap GeocodeSearch rCode=$rCode")
                                null
                            }
                            runCatching { search.setOnGeocodeSearchListener(null) }
                            if (cont.isActive) cont.resume(addr)
                        }

                        override fun onGeocodeSearched(result: GeocodeResult?, rCode: Int) = Unit
                    })
                    val query = RegeocodeQuery(LatLonPoint(gcjLat, gcjLng), 200f, GeocodeSearch.AMAP)
                    search.getFromLocationAsyn(query)
                } catch (e: Exception) {
                    DiagnosticLogger.log(DiagCategory.ERROR, "AMap regeo error: ${e.javaClass.simpleName}")
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }
}
