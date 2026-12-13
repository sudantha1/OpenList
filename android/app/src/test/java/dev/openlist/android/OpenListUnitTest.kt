package dev.openlist.android

import dev.openlist.android.data.model.FsItem
import dev.openlist.android.data.model.User
import dev.openlist.android.data.network.OpenListApiClient
import dev.openlist.android.util.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenListUnitTest {
    @Test
    fun staticPasswordHashMatchesOpenListSpec() {
        val hash = OpenListApiClient.staticPasswordHash("admin")
        assertEquals(64, hash.length)
        // Verify deterministic lowercase hex SHA-256
        assertEquals(hash, OpenListApiClient.staticPasswordHash("admin"))
    }

    @Test
    fun userPermissionBitmaskWorks() {
        val regular = User(role = 0, permission = (1 shl 3) or (1 shl 14))
        assertTrue(regular.canWrite)
        assertTrue(regular.canShare)
        assertFalse(regular.canRemove)
        assertFalse(regular.isAdmin)

        val admin = User(role = 2, permission = 0)
        assertTrue(admin.isAdmin)
        assertTrue(admin.canRemove)
        assertTrue(admin.canWrite)
    }

    @Test
    fun fsItemTypeClassification() {
        assertTrue(FsItem(name = "movie.mkv").isVideo)
        assertTrue(FsItem(name = "song.flac").isAudio)
        assertTrue(FsItem(name = "photo.webp").isImage)
        assertTrue(FsItem(name = "subs.ass").isSubtitle)
        assertTrue(FsItem(name = "backup.tar.gz").isArchive)
        assertFalse(FsItem(name = "Movies", isDir = true).isVideo)
    }

    @Test
    fun pathAndFormatUtilities() {
        assertEquals("/movies/test.mkv", FormatUtils.joinPath("/movies", "test.mkv"))
        assertEquals("/test.mkv", FormatUtils.joinPath("/", "test.mkv"))
        assertEquals("/movies", FormatUtils.parentPath("/movies/action"))
        assertEquals("/", FormatUtils.parentPath("/movies"))
        assertEquals("01:05", FormatUtils.formatDuration(65_000L))
        assertEquals("1:01:05", FormatUtils.formatDuration(3_665_000L))
    }
}
