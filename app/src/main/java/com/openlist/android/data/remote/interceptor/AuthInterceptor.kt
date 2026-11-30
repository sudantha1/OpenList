package com.openlist.android.data.remote.interceptor

import okhttp3.Interceptor
import okhttp3.Response

class AuthInterceptor(
    private val sessionHolder: ActiveSessionHolder
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()

        val skipAuth = original.header(ActiveSessionHolder.HEADER_SKIP_AUTH) == "true"
        val overrideToken = original.header(ActiveSessionHolder.HEADER_OVERRIDE_TOKEN)

        builder.removeHeader(ActiveSessionHolder.HEADER_SKIP_AUTH)
        builder.removeHeader(ActiveSessionHolder.HEADER_OVERRIDE_TOKEN)

        if (skipAuth) {
            return chain.proceed(builder.build())
        }

        if (!overrideToken.isNullOrBlank()) {
            builder.header("Authorization", sanitizeToken(overrideToken))
            return chain.proceed(builder.build())
        }

        if (original.header("Authorization") != null) {
            return chain.proceed(builder.build())
        }

        val profile = sessionHolder.activeProfile
        val activeHost = sessionHolder.activeHttpUrl?.host
        val requestHost = original.url.host
        val isOpenListTarget = requestHost.equals(ActiveSessionHolder.PLACEHOLDER_HOST, ignoreCase = true) ||
            (activeHost != null && requestHost.equals(activeHost, ignoreCase = true))

        if (isOpenListTarget && profile != null && !profile.isGuest && profile.token.isNotBlank()) {
            builder.header("Authorization", sanitizeToken(profile.token))
        }

        return chain.proceed(builder.build())
    }

    companion object {
        fun sanitizeToken(rawToken: String): String {
            val trimmed = rawToken.trim()
            return if (trimmed.startsWith("Bearer ", ignoreCase = true)) {
                trimmed.substring(7).trim()
            } else {
                trimmed
            }
        }
    }
}
