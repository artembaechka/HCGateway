package dev.baechka.hcgateway.data.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.POST
import retrofit2.http.Path

import dev.baechka.hcgateway.data.api.model.LoginRequest
import dev.baechka.hcgateway.data.api.model.LoginResponse
import dev.baechka.hcgateway.data.api.model.RefreshRequest
import dev.baechka.hcgateway.data.api.model.SyncRequest
import dev.baechka.hcgateway.data.api.model.SyncResponse

interface ApiService {
    @POST("login")
    suspend fun login(@Body request: LoginRequest): Response<LoginResponse>

    @POST("refresh")
    suspend fun refreshToken(@Body request: RefreshRequest): Response<LoginResponse>

    @DELETE("revoke")
    suspend fun revokeToken(): Response<Unit>

    @POST("sync/{recordType}")
    suspend fun syncRecords(
        @Path("recordType") recordType: String,
        @Body request: SyncRequest
    ): Response<SyncResponse>
}
