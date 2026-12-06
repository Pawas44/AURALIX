package com.auralix.app.ui.navigation

import com.auralix.app.model.AppMode
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.model.YouTubeMusicTab
import com.auralix.app.model.YouTubeTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for MainScreen navigation, active tabs, overlays,
 * player expansion/fullscreen state, and modal sheets.
 */
data class NavigationState(
    val appMode: AppMode = AppMode.YOUTUBE_MUSIC,
    val selectedYTTab: YouTubeTab = YouTubeTab.HOME,
    val selectedMusicTab: YouTubeMusicTab = YouTubeMusicTab.HOME,
    val isSearchActive: Boolean = false,
    val isJamActive: Boolean = false,
    val isSupportActive: Boolean = false,
    val isLibraryActive: Boolean = false,
    val activeChannelVideo: VideoItem? = null,
    val activePlaylist: UserPlaylist? = null,
    val reopenPlayerOnAlbumBack: Boolean = false,
    val isFullscreen: Boolean = false,
    val isPlayerExpanded: Boolean = false,
    val showAccountSheet: Boolean = false,
    val showGoogleAuthDialog: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val showCastSheet: Boolean = false,
    val homeScrollToTopTrigger: Int = 0
) {
    val hasActiveOverlay: Boolean
        get() = isSearchActive || isJamActive || isSupportActive || isLibraryActive ||
            activeChannelVideo != null || activePlaylist != null

    val isOnHomeScreen: Boolean
        get() = !hasActiveOverlay && when (appMode) {
            AppMode.YOUTUBE -> selectedYTTab == YouTubeTab.HOME
            AppMode.YOUTUBE_MUSIC -> selectedMusicTab == YouTubeMusicTab.HOME
        }

    val shouldShowTopBar: Boolean
        get() = !isSearchActive && !isSupportActive && !isLibraryActive &&
            activeChannelVideo == null && activePlaylist == null &&
            ((appMode == AppMode.YOUTUBE && selectedYTTab != YouTubeTab.YOU) ||
                (appMode == AppMode.YOUTUBE_MUSIC && selectedMusicTab != YouTubeMusicTab.LIBRARY))

    val canHandleBack: Boolean
        get() = isFullscreen || isPlayerExpanded || hasActiveOverlay ||
            showAccountSheet || showGoogleAuthDialog ||
            (appMode == AppMode.YOUTUBE && selectedYTTab != YouTubeTab.HOME) ||
            (appMode == AppMode.YOUTUBE_MUSIC && selectedMusicTab != YouTubeMusicTab.HOME)
}

/**
 * Pure Kotlin navigation state controller for [com.auralix.app.ui.screens.MainScreen].
 */
class AppNavigationController(
    initialMode: AppMode = AppMode.YOUTUBE_MUSIC
) {
    private val _state = MutableStateFlow(NavigationState(appMode = initialMode))
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    val current: NavigationState
        get() = _state.value

    fun setAppMode(mode: AppMode) {
        val cur = _state.value
        val shouldExitFullscreen = cur.isFullscreen && mode != AppMode.YOUTUBE
        _state.value = cur.copy(
            appMode = mode,
            isFullscreen = if (shouldExitFullscreen) false else cur.isFullscreen
        )
    }

    fun setPlayerExpanded(expanded: Boolean) {
        val cur = _state.value
        val exitFullscreen = cur.isFullscreen && !expanded
        _state.value = cur.copy(
            isPlayerExpanded = expanded,
            isFullscreen = if (exitFullscreen) false else cur.isFullscreen
        )
    }

    fun setFullscreen(fullscreen: Boolean) {
        _state.value = _state.value.copy(isFullscreen = fullscreen)
    }

    fun toggleFullscreen() {
        setFullscreen(!_state.value.isFullscreen)
    }

    fun onTopBarTitleClicked() {
        val cur = _state.value
        val alreadyOnHomeTab = if (cur.appMode == AppMode.YOUTUBE) {
            cur.selectedYTTab == YouTubeTab.HOME
        } else {
            cur.selectedMusicTab == YouTubeMusicTab.HOME
        }
        if (alreadyOnHomeTab) {
            _state.value = cur.copy(homeScrollToTopTrigger = cur.homeScrollToTopTrigger + 1)
        } else {
            _state.value = if (cur.appMode == AppMode.YOUTUBE) {
                cur.copy(selectedYTTab = YouTubeTab.HOME)
            } else {
                cur.copy(selectedMusicTab = YouTubeMusicTab.HOME)
            }
        }
    }

    fun navigateHome() {
        val cur = _state.value
        val wasAlreadyOnHome = cur.isOnHomeScreen
        _state.value = cur.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isSearchActive = false,
            isJamActive = false,
            isSupportActive = false,
            isLibraryActive = false,
            selectedYTTab = if (cur.appMode == AppMode.YOUTUBE) YouTubeTab.HOME else cur.selectedYTTab,
            selectedMusicTab = if (cur.appMode == AppMode.YOUTUBE_MUSIC) YouTubeMusicTab.HOME else cur.selectedMusicTab,
            homeScrollToTopTrigger = if (wasAlreadyOnHome) cur.homeScrollToTopTrigger + 1 else cur.homeScrollToTopTrigger
        )
    }

    fun openSearch() {
        _state.value = _state.value.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isJamActive = false,
            isSupportActive = false,
            isLibraryActive = false,
            isSearchActive = true
        )
    }

    fun setSearchActive(active: Boolean) {
        if (active) {
            _state.value = _state.value.copy(isSearchActive = true)
        } else {
            _state.value = _state.value.copy(isSearchActive = false)
        }
    }

    fun openJam() {
        _state.value = _state.value.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isSearchActive = false,
            isSupportActive = false,
            isLibraryActive = false,
            isJamActive = true
        )
    }

    fun closeJam() {
        _state.value = _state.value.copy(isJamActive = false)
    }

    fun openSupport() {
        _state.value = _state.value.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isSearchActive = false,
            isJamActive = false,
            isLibraryActive = false,
            isSupportActive = true
        )
    }

    fun openLibrary() {
        _state.value = _state.value.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isSearchActive = false,
            isJamActive = false,
            isSupportActive = false,
            isLibraryActive = true
        )
    }

    fun onAccountTabOrSheetClicked(fromBottomNav: Boolean) {
        val cur = _state.value
        val base = if (fromBottomNav) {
            cur.copy(
                activeChannelVideo = null,
                activePlaylist = null,
                isSearchActive = false,
                isJamActive = false,
                isSupportActive = false,
                isLibraryActive = false
            )
        } else {
            cur
        }

        _state.value = if (base.appMode == AppMode.YOUTUBE) {
            if (fromBottomNav && base.selectedYTTab == YouTubeTab.YOU) {
                base.copy(showAccountSheet = true)
            } else {
                base.copy(selectedYTTab = YouTubeTab.YOU)
            }
        } else {
            base.copy(showAccountSheet = true)
        }
    }

    fun selectYouTubeTab(tab: YouTubeTab) {
        _state.value = _state.value.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isSearchActive = false,
            isJamActive = false,
            isSupportActive = false,
            isLibraryActive = false,
            selectedYTTab = tab
        )
    }

    fun selectMusicTab(tab: YouTubeMusicTab) {
        _state.value = _state.value.copy(
            activeChannelVideo = null,
            activePlaylist = null,
            isSearchActive = false,
            isJamActive = false,
            isSupportActive = false,
            isLibraryActive = (tab == YouTubeMusicTab.LIBRARY),
            selectedMusicTab = tab
        )
    }

    fun openChannel(video: VideoItem) {
        _state.value = _state.value.copy(activeChannelVideo = video)
    }

    fun closeChannel() {
        _state.value = _state.value.copy(activeChannelVideo = null)
    }

    fun openPlaylist(playlist: UserPlaylist, reopenPlayerOnBack: Boolean = false) {
        _state.value = _state.value.copy(
            activePlaylist = playlist,
            reopenPlayerOnAlbumBack = if (reopenPlayerOnBack) true else _state.value.reopenPlayerOnAlbumBack
        )
    }

    fun openDownloads() {
        openPlaylist(
            UserPlaylist(
                id = "downloads",
                title = "Downloads",
                description = "Offline downloaded tracks",
                videos = emptyList(),
                iconType = "download"
            )
        )
    }

    fun closePlaylist() {
        val cur = _state.value
        val shouldReopenPlayer = cur.reopenPlayerOnAlbumBack
        _state.value = cur.copy(
            activePlaylist = null,
            reopenPlayerOnAlbumBack = false,
            isPlayerExpanded = if (shouldReopenPlayer) true else cur.isPlayerExpanded
        )
    }

    fun clearReopenPlayerFlag() {
        if (_state.value.reopenPlayerOnAlbumBack) {
            _state.value = _state.value.copy(reopenPlayerOnAlbumBack = false)
        }
    }

    fun setAccountSheetVisible(visible: Boolean) {
        _state.value = _state.value.copy(showAccountSheet = visible)
    }

    fun setGoogleAuthDialogVisible(visible: Boolean) {
        _state.value = _state.value.copy(showGoogleAuthDialog = visible)
    }

    fun setSettingsSheetVisible(visible: Boolean) {
        _state.value = _state.value.copy(showSettingsSheet = visible)
    }

    fun setCastSheetVisible(visible: Boolean) {
        _state.value = _state.value.copy(showCastSheet = visible)
    }

    /**
     * Handles back press according to MainScreen overlay/modal priority.
     * Returns true if an overlay/state was popped, false if already at root.
     */
    fun handleBack(): Boolean {
        val cur = _state.value
        if (!cur.canHandleBack) return false

        _state.value = when {
            cur.showGoogleAuthDialog -> cur.copy(showGoogleAuthDialog = false)
            cur.showAccountSheet -> cur.copy(showAccountSheet = false)
            cur.isFullscreen -> cur.copy(isFullscreen = false)
            cur.isPlayerExpanded -> cur.copy(isPlayerExpanded = false)
            cur.activePlaylist != null -> {
                val shouldReopen = cur.reopenPlayerOnAlbumBack
                cur.copy(
                    activePlaylist = null,
                    reopenPlayerOnAlbumBack = false,
                    isPlayerExpanded = if (shouldReopen) true else cur.isPlayerExpanded
                )
            }
            cur.activeChannelVideo != null -> cur.copy(activeChannelVideo = null)
            cur.isSearchActive -> cur.copy(isSearchActive = false)
            cur.isJamActive -> cur.copy(isJamActive = false)
            cur.isSupportActive -> cur.copy(isSupportActive = false)
            cur.isLibraryActive -> cur.copy(isLibraryActive = false)
            cur.appMode == AppMode.YOUTUBE && cur.selectedYTTab != YouTubeTab.HOME ->
                cur.copy(selectedYTTab = YouTubeTab.HOME)
            cur.appMode == AppMode.YOUTUBE_MUSIC && cur.selectedMusicTab != YouTubeMusicTab.HOME ->
                cur.copy(selectedMusicTab = YouTubeMusicTab.HOME)
            else -> return false
        }
        return true
    }
}
