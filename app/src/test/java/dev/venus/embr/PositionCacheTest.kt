package dev.venus.embr

import dev.venus.embr.data.AppCache
import dev.venus.embr.data.PersistedCache
import dev.venus.embr.data.applyPersisted
import dev.venus.embr.data.snapshotCache
import org.junit.Assert.assertEquals
import org.junit.Test

/** The scroll position has to survive the round trip through the saved cache. */
class PositionCacheTest {

    @Test
    fun positionSurvivesSnapshotAndRestore() {
        AppCache.clear()
        AppCache.positions["dashboard"] = 14 to 320

        val saved = snapshotCache()
        AppCache.clear()

        applyPersisted(saved)
        assertEquals(14 to 320, AppCache.positions["dashboard"])
    }

    @Test
    fun returnSpotSurvivesSnapshotAndRestore() {
        AppCache.clear()
        AppCache.navReturn["dashboard"] = "12345"
        AppCache.navReturnPos["dashboard"] = 61 to 240

        val saved = snapshotCache()
        AppCache.clear()
        applyPersisted(saved)

        assertEquals("12345", AppCache.navReturn["dashboard"])
        assertEquals(61 to 240, AppCache.navReturnPos["dashboard"])
    }

    @Test
    fun missingPositionsRestoreAsEmpty() {
        AppCache.clear()
        applyPersisted(PersistedCache())
        assertEquals(emptyMap<String, Pair<Int, Int>>(), AppCache.positions.toMap())
    }
}
