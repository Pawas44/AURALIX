package com.auralix.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest

/**
 * Displays artwork cleanly across song switches without flashing dark/empty while
 * the next track's image loads. Holds the previously settled image underneath
 * until the incoming image finishes decoding, then crossfades smoothly.
 */
@Composable
fun SmoothArtworkImage(
    imageUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    crossfadeDurationMs: Int = 260,
    colorFilter: ColorFilter? = null
) {
    val context = LocalContext.current
    var settledUrl by remember { mutableStateOf(imageUrl) }

    Box(modifier = modifier) {
        if (settledUrl.isNotBlank() && settledUrl != imageUrl) {
            val previousRequest = remember(context, settledUrl) {
                ImageRequest.Builder(context)
                    .data(settledUrl)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = previousRequest,
                contentDescription = null,
                contentScale = contentScale,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
        }

        val activeRequest = remember(context, imageUrl, crossfadeDurationMs) {
            ImageRequest.Builder(context)
                .data(imageUrl)
                .crossfade(crossfadeDurationMs)
                .build()
        }
        AsyncImage(
            model = activeRequest,
            contentDescription = contentDescription,
            contentScale = contentScale,
            colorFilter = colorFilter,
            onSuccess = {
                settledUrl = imageUrl
            },
            onError = {
                settledUrl = imageUrl
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
