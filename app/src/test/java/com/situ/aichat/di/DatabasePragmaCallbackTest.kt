package com.situ.aichat.di

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.situ.aichat.data.local.AppDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T2-2：[DatabaseModule.SQLITE_PERFORMANCE_CALLBACK] 在打开连接时生效安全内存级 PRAGMA，
 * 且绝不降级 `PRAGMA synchronous`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabasePragmaCallbackTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        )
            .addCallback(DatabaseModule.SQLITE_PERFORMANCE_CALLBACK)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun onOpen_appliesCacheSizeAndTempStore_withoutDowngradingSynchronous() {
        val sqlite = db.openHelper.writableDatabase
        assertEquals(DatabaseModule.SQLITE_CACHE_SIZE_KIB, queryPragmaInt(sqlite, "PRAGMA cache_size"))
        assertEquals(2, queryPragmaInt(sqlite, "PRAGMA temp_store")) // 2 == MEMORY
        assertNotEquals("绝不可关闭 PRAGMA synchronous", 0, queryPragmaInt(sqlite, "PRAGMA synchronous"))
    }

    private fun queryPragmaInt(db: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): Int =
        db.query(sql).use { c ->
            c.moveToFirst()
            c.getInt(0)
        }
}
