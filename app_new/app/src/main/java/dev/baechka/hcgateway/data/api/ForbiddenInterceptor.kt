package dev.baechka.hcgateway.data.api

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Перехватывает 403 ответы и заменяет код на 401,
 * чтобы OkHttp Authenticator мог обработать рефреш токена.
 * OkHttp вызывает Authenticator только при 401.
 */
class ForbiddenInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())

        if (response.code == 403) {
            return response.newBuilder()
                .code(401)
                .message("Unauthorized")
                .build()
        }

        return response
    }
}
