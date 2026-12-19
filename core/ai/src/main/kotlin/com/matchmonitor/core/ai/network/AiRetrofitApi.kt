package com.matchmonitor.core.ai.network

import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Url

interface AiRetrofitApi {
    @POST
    suspend fun postJson(
        @Url fullUrl: String,
        @HeaderMap headers: Map<String, String>,
        @Body body: JsonElement
    ): Response<ResponseBody>
}
