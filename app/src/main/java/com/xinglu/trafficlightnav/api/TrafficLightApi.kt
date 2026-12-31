package com.xinglu.trafficlightnav.api

import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * 百度地图红绿灯服务 API。
 *
 * 使用 dynamic_lamp_search（按 linkid 查询红绿灯动态）。
 * AK 通过 BuildConfig.BAIDU_AK 注入（来自 GitHub Secret）。
 */
interface TrafficLightApi {

    /** 前向路口灯态查询（轨迹探灯）：传入当前 GPS 定位点，返回前方 2km 内路口的灯态与倒计时。 */
    @POST("api_lamp_service/v1/probe_lamp")
    fun probeLamp(
        @Query("entity_name") entityName: String,
        @Query("lng") lng: Double,
        @Query("lat") lat: Double,
        @Query("loc_time") locTime: Long,
        @Query("speed") speed: Double?,
        @Query("direction") direction: Int?,
        @Query("coord_type") coordType: String = "wgs84",
        @Query("first_crossing") firstCrossing: Int = 1,
        @Query("ak") ak: String
    ): Call<ProbeLampResponse>

    /** 红绿灯动态查询（按 linkid）。 */
    @GET("api_lamp_service/v1/dynamic_lamp_search")
    fun dynamicLampSearch(
        @Query("links") links: String,
        @Query("ak") ak: String
    ): Call<DynamicLampResponse>

    /** 逆地理编码（获取位置附近的道路信息）。 */
    @GET("reverse_geocoding/v3/")
    fun reverseGeocode(
        @Query("ak") ak: String,
        @Query("location") location: String,
        @Query("coordtype") coordType: String,
        @Query("output") output: String = "json"
    ): Call<ReverseGeocodeResponse>

    companion object {
        const val BASE_URL = "http://api.map.baidu.com/"
    }
}

/** 逆地理编码响应。 */
data class ReverseGeocodeResponse(
    val status: Int,
    val message: String?,
    val result: ReverseGeocodeResult?
)

data class ReverseGeocodeResult(
    val formatted_address: String?,
    val addressComponent: AddressComponent?,
    val roads: List<RoadInfo>?
)

data class AddressComponent(
    val province: String?,
    val city: String?,
    val district: String?,
    val street: String?
)

data class RoadInfo(
    val name: String?
)
