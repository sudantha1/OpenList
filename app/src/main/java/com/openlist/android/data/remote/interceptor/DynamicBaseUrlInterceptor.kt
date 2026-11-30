package com.openlist.android.data.remote.interceptor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

class DynamicBaseUrlInterceptor(
    private val sessionHolder: ActiveSessionHolder
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val targetOverride = original.header(ActiveSessionHolder.HEADER_TARGET_SERVER_URL)
        val cleanBuilder = original.newBuilder()
            .removeHeader(ActiveSessionHolder.HEADER_TARGET_SERVER_URL)

        if (!original.url.host.equals(ActiveSessionHolder.PLACEHOLDER_HOST, ignoreCase = true)) {
            return chain.proceed(cleanBuilder.build())
        }

        val targetBaseUrl = if (!targetOverride.isNullOrBlank()) {
            val normalized = targetOverride.trim().trimEnd('/') + "/"
            normalized.toHttpUrlOrNull()
                ?: throw IOException("Invalid server URL: $targetOverride")
        } else {
            sessionHolder.activeHttpUrl
                ?: throw IOException("No active OpenList server selected")
        }

        val newUrlBuilder = targetBaseUrl.newBuilder()

        // Append original request path segments onto any subpath configured in targetBaseUrl
        for (segment in original.url.encodedPathSegments) {
            if (segment.isNotEmpty()) {
                newUrlBuilder.addEncodedPathSegment(segment)
            }
        }
        if (original.url.encodedPath.endsWith("/") && original.url.encodedPath != "/") {
            newUrlBuilder.addPathSegment("")
        }
        newUrlBuilder.encodedQuery(original.url.encodedQuery)

        val rewrittenRequest = cleanBuilder
            .url(newUrlBuilder.build())
            .build()

        return chain.proceed(rewrittenRequest)
    }
}
