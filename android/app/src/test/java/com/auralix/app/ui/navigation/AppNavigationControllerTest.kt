package com.auralix.app.ui.navigation

import com.auralix.app.model.AppMode
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.model.YouTubeMusicTab
import com.auralix.app.model.YouTubeTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationControllerTest {

    private fun sampleVideo(id: String = "vid1") = VideoItem(
        id = id,
        title = "Sample",
        channelName = "Channel",
        channelAvatarUrl = "",
        thumbnailUrl = "",
        views = "1K",
        uploadTime = "1d",
        duration = "3:00"
    )

    private fun samplePlaylist(id: String = "pl1") = UserPlaylist(
        id = id,
        title = "Album"
    )

    @Test
    fun handleBack_respectsModalFullscreenPlayerPlaylistAndTabPriority() {
        val nav = AppNavigationController(initialMode = AppMode.YOUTUBE)
        nav.selectYouTubeTab(YouTubeTab.SUBSCRIPTIONS)
        nav.openSearch()
        nav.openChannel(sampleVideo())
        nav.openPlaylist(samplePlaylist(), reopenPlayerOnBack = true)
        nav.setPlayerExpanded(true)
        nav.setFullscreen(true)
        nav.setAccountSheetVisible(true)
        nav.setGoogleAuthDialogVisible(true)

        assertTrue(nav.handleBack())
        assertFalse(nav.current.showGoogleAuthDialog)

        assertTrue(nav.handleBack())
        assertFalse(nav.current.showAccountSheet)

        assertTrue(nav.handleBack())
        assertFalse(nav.current.isFullscreen)

        assertTrue(nav.handleBack())
        assertFalse(nav.current.isPlayerExpanded)

        // Closing album playlist with reopenPlayerOnAlbumBack reopens player
        assertTrue(nav.handleBack())
        assertNull(nav.current.activePlaylist)
        assertTrue(nav.current.isPlayerExpanded)

        // Collapse reopened player, then pop channel -> search -> subscriptions -> root
        assertTrue(nav.handleBack())
        assertFalse(nav.current.isPlayerExpanded)

        assertTrue(nav.handleBack())
        assertNull(nav.current.activeChannelVideo)

        assertTrue(nav.handleBack())
        assertFalse(nav.current.isSearchActive)

        assertTrue(nav.handleBack())
        assertEquals(YouTubeTab.HOME, nav.current.selectedYTTab)

        assertFalse(nav.handleBack())
    }

    @Test
    fun navigateHome_clearsOverlaysAndScrollsToTopOnlyWhenAlreadyHome() {
        val nav = AppNavigationController(initialMode = AppMode.YOUTUBE_MUSIC)
        assertEquals(0, nav.current.homeScrollToTopTrigger)

        nav.navigateHome()
        assertEquals(1, nav.current.homeScrollToTopTrigger)

        nav.openSearch()
        nav.navigateHome()
        assertFalse(nav.current.isSearchActive)
        assertEquals(1, nav.current.homeScrollToTopTrigger)

        nav.navigateHome()
        assertEquals(2, nav.current.homeScrollToTopTrigger)
    }

    @Test
    fun switchingAwayFromYouTubeMode_exitsFullscreenAndUpdatesTopBarVisibility() {
        val nav = AppNavigationController(initialMode = AppMode.YOUTUBE)
        nav.setPlayerExpanded(true)
        nav.setFullscreen(true)

        nav.setAppMode(AppMode.YOUTUBE_MUSIC)
        assertFalse(nav.current.isFullscreen)

        nav.selectMusicTab(YouTubeMusicTab.LIBRARY)
        assertTrue(nav.current.isLibraryActive)
        assertFalse(nav.current.shouldShowTopBar)

        nav.selectMusicTab(YouTubeMusicTab.HOME)
        assertFalse(nav.current.isLibraryActive)
        assertTrue(nav.current.shouldShowTopBar)
    }

    @Test
    fun openDownloads_opensDownloadsPlaylist() {
        val nav = AppNavigationController()
        nav.openDownloads()
        assertEquals("downloads", nav.current.activePlaylist?.id)
        assertEquals("download", nav.current.activePlaylist?.iconType)
    }
}
