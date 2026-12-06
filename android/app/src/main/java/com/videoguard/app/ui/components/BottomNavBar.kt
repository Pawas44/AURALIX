package com.videoguard.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.videoguard.app.data.AccountRepository
import com.videoguard.app.data.ListenTogetherEngine
import com.videoguard.app.model.AppMode
import com.videoguard.app.model.YouTubeMusicTab
import com.videoguard.app.model.YouTubeTab

private val NavBarCharcoalBg = Color(0xFF181818)
private val NavItemActiveColor = Color.White
private val NavItemInactiveColor = Color(0xFF8E8E93)

@Composable
fun BottomNavBar(
    currentMode: AppMode,
    selectedYTTab: YouTubeTab = YouTubeTab.HOME,
    selectedMusicTab: YouTubeMusicTab = YouTubeMusicTab.HOME,
    isSearchActive: Boolean = false,
    isJamActive: Boolean = false,
    isSupportActive: Boolean = false,
    isLibraryActive: Boolean = false,
    onHomeClick: () -> Unit = {},
    onSearchClick: () -> Unit = {},
    onJamClick: () -> Unit = {},
    onLibraryClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onSupportClick: () -> Unit = {},
    onYTTabSelected: (YouTubeTab) -> Unit = {},
    onMusicTabSelected: (YouTubeMusicTab) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isMusic = currentMode == AppMode.YOUTUBE_MUSIC
    val isInRoom by ListenTogetherEngine.isInRoom.collectAsState()

    val isHomeSelected = !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && if (!isMusic) {
        selectedYTTab == YouTubeTab.HOME
    } else {
        selectedMusicTab == YouTubeMusicTab.HOME
    }

    val isSearchSelected = isSearchActive

    val isJamSelected = isJamActive

    val isLibrarySelected = !isSearchActive && !isJamActive && !isSupportActive && (isLibraryActive || (isMusic && selectedMusicTab == YouTubeMusicTab.LIBRARY))

    val isAccountSelected = !isSearchActive && !isJamActive && !isSupportActive && !isLibraryActive && (selectedYTTab == YouTubeTab.YOU && !isMusic)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(NavBarCharcoalBg)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = Color.White.copy(alpha = 0.08f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Home
            BottomNavItem(
                title = "Home",
                icon = Icons.Outlined.Home,
                isSelected = isHomeSelected,
                onClick = {
                    onHomeClick()
                    onYTTabSelected(YouTubeTab.HOME)
                    onMusicTabSelected(YouTubeMusicTab.HOME)
                }
            )

            // 2. Search
            BottomNavItem(
                title = "Search",
                icon = Icons.Outlined.Search,
                isSelected = isSearchSelected,
                onClick = onSearchClick
            )

            // 3. Jam
            BottomJamNavItem(
                title = "Jam",
                isSelected = isJamSelected,
                isInRoom = isInRoom,
                onClick = onJamClick
            )

            // 4. Library
            BottomNavItem(
                title = "Library",
                icon = Icons.Outlined.VideoLibrary,
                isSelected = isLibrarySelected,
                onClick = {
                    onLibraryClick()
                    onMusicTabSelected(YouTubeMusicTab.LIBRARY)
                }
            )

            // 5. Account
            BottomAccountNavItem(
                title = "Account",
                isSelected = isAccountSelected,
                onClick = {
                    onAccountClick()
                    onYTTabSelected(YouTubeTab.YOU)
                }
            )
        }
    }
}

@Composable
private fun RowScope.BottomJamNavItem(
    title: String,
    isSelected: Boolean,
    isInRoom: Boolean,
    onClick: () -> Unit
) {
    val liveDotColor = Color(0xFF06B6D4)
    val contentTint by animateColorAsState(
        targetValue = when {
            isSelected -> NavItemActiveColor
            isInRoom -> liveDotColor
            else -> NavItemInactiveColor
        },
        animationSpec = tween(durationMillis = 180),
        label = "jamTint"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(23.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Podcasts,
                    contentDescription = title,
                    tint = contentTint,
                    modifier = Modifier.size(22.dp)
                )

                if (isInRoom) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .align(Alignment.TopEnd)
                            .clip(CircleShape)
                            .background(liveDotColor)
                            .border(1.dp, NavBarCharcoalBg, CircleShape)
                    )
                }
            }

            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = contentTint,
                    fontSize = 10.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
                if (isInRoom) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(liveDotColor.copy(alpha = 0.22f))
                            .padding(horizontal = 3.dp, vertical = 0.5.dp)
                    ) {
                        Text(
                            text = "LIVE",
                            color = liveDotColor,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.BottomNavItem(
    title: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val contentTint by animateColorAsState(
        targetValue = if (isSelected) NavItemActiveColor else NavItemInactiveColor,
        animationSpec = tween(durationMillis = 180),
        label = "navTint"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = contentTint,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = title,
                color = contentTint,
                fontSize = 10.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun RowScope.BottomAccountNavItem(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val currentAccount by AccountRepository.currentAccount.collectAsState()
    val isIncognito by AccountRepository.isIncognito.collectAsState()
    val account = currentAccount
    val contentTint by animateColorAsState(
        targetValue = if (isSelected) NavItemActiveColor else NavItemInactiveColor,
        animationSpec = tween(durationMillis = 180),
        label = "accTint"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isIncognito) {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = title,
                        tint = contentTint,
                        modifier = Modifier.size(21.dp)
                    )
                } else if (account != null && !account.avatarUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = account.avatarUrl,
                        contentDescription = account.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .then(
                                if (isSelected) Modifier.border(1.5.dp, NavItemActiveColor, CircleShape)
                                else Modifier.border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            )
                    )
                } else if (account != null) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(account.avatarBgColorHex))
                            .then(
                                if (isSelected) Modifier.border(1.5.dp, NavItemActiveColor, CircleShape)
                                else Modifier.border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = account.initial,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Outlined.AccountCircle,
                        contentDescription = title,
                        tint = contentTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = title,
                color = contentTint,
                fontSize = 10.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}
