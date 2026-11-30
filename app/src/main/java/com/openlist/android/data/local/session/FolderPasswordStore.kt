package com.openlist.android.data.local.session

import com.openlist.android.util.FileUtils
import java.util.concurrent.ConcurrentHashMap

class FolderPasswordStore {

    private val passwords = ConcurrentHashMap<String, String>()

    fun putPassword(serverId: String, path: String, password: String) {
        val norm = FileUtils.normalizePath(path)
        passwords[keyFor(serverId, norm)] = password
    }

    /**
     * Resolves password for [path] or its nearest ancestor directory in the current session.
     */
    fun getPassword(serverId: String, path: String): String {
        var current = FileUtils.normalizePath(path)
        while (true) {
            passwords[keyFor(serverId, current)]?.let { return it }
            if (current == "/") break
            current = FileUtils.parentPathOf(current)
        }
        return ""
    }

    fun removePassword(serverId: String, path: String) {
        val norm = FileUtils.normalizePath(path)
        passwords.remove(keyFor(serverId, norm))
    }

    fun clearForServer(serverId: String) {
        val prefix = "$serverId::"
        passwords.keys.removeIf { it.startsWith(prefix) }
    }

    private fun keyFor(serverId: String, normalizedPath: String): String =
        "$serverId::$normalizedPath"
}
