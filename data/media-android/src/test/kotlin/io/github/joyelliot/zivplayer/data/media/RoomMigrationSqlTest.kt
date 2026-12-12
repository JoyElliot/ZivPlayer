// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class RoomMigrationSqlTest {
    private fun recordingDatabase(recorded: MutableList<String>): SupportSQLiteDatabase =
        Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                recorded += args[0] as String
            }
            null
        } as SupportSQLiteDatabase

    @Test
    fun migrationsFormContiguousVersionChainFromV1ToV5() {
        assertEquals(1, MIGRATION_1_2.startVersion)
        assertEquals(2, MIGRATION_1_2.endVersion)
        assertEquals(2, MIGRATION_2_3.startVersion)
        assertEquals(3, MIGRATION_2_3.endVersion)
        assertEquals(3, MIGRATION_3_4.startVersion)
        assertEquals(4, MIGRATION_3_4.endVersion)
        assertEquals(4, MIGRATION_4_5.startVersion)
        assertEquals(5, MIGRATION_4_5.endVersion)
    }

    @Test
    fun migration3To4CreatesIdempotentHistoryAndExternalSubtitleIndexes() {
        val statements = mutableListOf<String>()
        MIGRATION_3_4.migrate(recordingDatabase(statements))

        assertEquals(2, statements.size)
        assertTrue(statements.all { it.startsWith("CREATE INDEX IF NOT EXISTS ") })
        assertTrue(
            statements.any {
                it.contains("index_recent_media_visible_in_history_last_opened_at_epoch_ms") &&
                    it.contains("ON recent_media(visible_in_history, last_opened_at_epoch_ms)")
            },
        )
        assertTrue(
            statements.any {
                it.contains("index_media_external_subtitles_resource_id") &&
                    it.contains("ON media_external_subtitles(resource_id)")
            },
        )
    }

    @Test
    fun migration4To5AddsNullableMediaMetadataColumns() {
        val statements = mutableListOf<String>()
        MIGRATION_4_5.migrate(recordingDatabase(statements))

        assertEquals(
            listOf(
                "ALTER TABLE library_media ADD COLUMN duration_ms INTEGER",
                "ALTER TABLE library_media ADD COLUMN video_width INTEGER",
                "ALTER TABLE library_media ADD COLUMN video_height INTEGER",
            ),
            statements,
        )
    }
}
