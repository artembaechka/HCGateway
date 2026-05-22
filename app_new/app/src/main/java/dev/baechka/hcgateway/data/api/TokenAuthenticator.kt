package dev.baechka.hcgateway.data.api

import com.google.gson.Gson
import dev.baechka.hcgateway.data.api.model.LoginResponse
import dev.baechka.hcgateway.data.api.model.RefreshRequest
import dev.baechka.hcgateway.data.local.SyncPreferences
import dev.baechka.hcgateway.data.local.TokenManager
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.util.concurrent.TimeUnit

class TokenAuthenticator(
    private val tokenManager: TokenManager,
    private val syncPreferences: SyncPreferences
) : Authenticator {
    private val gson = Gson()
    private val simpleClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun authenticate(route: Route?, response: Response): Request? {
        // Не пытаемся рефрешить если это сам запрос на refresh
        if (response.request.url.toString().endsWith("refresh")) return null

        // Если уже было несколько попыток — прекращаем, чтобы не зациклиться
        if (responseCount(response) >= 2) return null

        synchronized(this) {
            return runBlocking {
                val refreshToken = tokenManager.getRefreshToken() ?: return@runBlocking null

                // Проверяем, не обновил ли токен другой запрос пока мы ждали synchronized
                val currentToken = tokenManager.getAccessToken()
                val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")
                if (currentToken != null && currentToken != failedToken) {
                    // Токен уже обновлён другим потоком — повторяем запрос с новым токеном
                    return@runBlocking response.request.newBuilder()
                        .header("Authorization", "Bearer $currentToken")
                        .build()
                }

                val baseUrl = syncPreferences.getServerUrl() ?: return@runBlocking null

                try {
                    val requestBody = gson.toJson(RefreshRequest(refreshToken))
                        .toRequestBody("application/json".toMediaType())

                    val requestBuilder = Request.Builder()
                        .url("${baseUrl}refresh")
                        .post(requestBody)

                    if (currentToken != null) {
                        requestBuilder.header("Authorization", "Bearer $currentToken")
                    }

                    val refreshResponse = simpleClient.newCall(requestBuilder.build()).execute()

                    if (refreshResponse.isSuccessful) {
                        val loginResponse = gson.fromJson(
                            refreshResponse.body?.string(),
                            LoginResponse::class.java
                        )

                        if (loginResponse != null) {
                            tokenManager.saveTokens(
                                loginResponse.token,
                                loginResponse.refresh,
                                loginResponse.expiry
                            )

                            return@runBlocking response.request.newBuilder()
                                .header("Authorization", "Bearer ${loginResponse.token}")
                                .build()
                        }
                    }

                    // Рефреш-токен невалиден — очищаем
                    if (refreshResponse.code == 401 || refreshResponse.code == 403) {
                        tokenManager.clearTokens()
                    }

                    // Для других ошибок (5xx, таймаут) — НЕ стираем токены,
                    // пусть WorkManager сделает retry позже
                    null
                } catch (_: Exception) {
                    // Сетевая ошибка при рефреше — не стираем токены
                    null
                }
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
