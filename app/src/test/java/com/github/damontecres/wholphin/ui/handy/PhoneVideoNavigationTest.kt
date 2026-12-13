package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PhoneVideoNavigationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val video = HandyZiel.Abspielen(UUID.randomUUID(), 0, 1)
    private val stack = mutableListOf<NavKey>(HandyZiel.Start, video)
    private val store = PhoneVideoReturn(context, "server/user")
    private val navigator = HandyNavigator(stack, context).also { it.videoReturn = store }

    @Test
    fun playConsumesSnapshotAndIgnoresLateCallbacks() {
        navigator.parkVideo(video, video.copy(positionMs = 7654))
        val paused = stack.last() as PausedVideo
        assertEquals(paused, PhoneVideoReturn(context, "server/user").read())
        navigator.resumeVideo(paused)
        navigator.parkVideo(video)
        navigator.resumeVideo(paused)
        val active = stack.last() as HandyZiel.Abspielen
        assertNotEquals(video.nr, active.nr)
        assertEquals(7654L, active.positionMs)
        assertNull(store.read())
        assertEquals(2, stack.size)
    }

    @Test
    fun backOrRemoteReplacementCannotReopenThePreviousVideo() {
        navigator.parkVideo(video)
        navigator.zurueck()
        navigator.parkVideo(video)
        assertNull(store.read())
        assertEquals(HandyZiel.Start, stack.last())
        stack.add(video)
        navigator.parkVideo(video)
        navigator.vonFernAbspielen(UUID.randomUUID(), 0)
        assertNull(store.read())
        assertEquals(2, stack.size)
    }

    @Test
    fun visitingOfflineDownloadsDoesNotConsumeTheSignedInPosition() {
        navigator.parkVideo(video, video.copy(positionMs = 1422))
        val offline = PhoneVideoReturn(context, "offline")
        assertNull(offline.read())
        offline.clear()
        assertEquals(1422L, store.read()?.stream?.positionMs)
    }

    @Test
    fun changingAccountInvalidatesTheOnlySnapshot() {
        navigator.parkVideo(video)
        assertNull(PhoneVideoReturn(context, "server/other").read())
        assertNull(store.read())
    }
}
