package com.shortspilot.data.remote

import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface GeminiProxyApi {
    @POST("generate-metadata")
    suspend fun generateMetadata(
        @Header("X-App-Secret") appSecret: String,
        @Body request: MetadataRequest
    ): MetadataResponse
}
