package com.openlist.android.domain.model

sealed class OpenListException(override val message: String, cause: Throwable? = null) : Exception(message, cause) {
    class OtpRequired(message: String = "Two-factor authentication code required") : OpenListException(message)
    class FolderPasswordRequired(val path: String, message: String = "This folder is password protected") : OpenListException(message)
    class Unauthorized(message: String = "Authentication expired or invalid") : OpenListException(message)
    class Forbidden(message: String = "Permission denied") : OpenListException(message)
    class NoActiveServer(message: String = "No OpenList server configured") : OpenListException(message)
    class ApiFailure(val code: Int, message: String) : OpenListException(message)
    class NetworkFailure(message: String, cause: Throwable? = null) : OpenListException(message, cause)
}
