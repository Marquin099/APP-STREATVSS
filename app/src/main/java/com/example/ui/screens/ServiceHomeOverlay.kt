package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.data.model.PlaylistItem
import com.example.data.repository.QuickTmdbMeta
import com.example.data.repository.ServiceHomeFilter
import com.example.data.repository.ServiceHomeSnapshot
import com.example.ui.components.InlineTrailerPlayer
import com.example.ui.viewmodel.IPTVViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ServiceHomeOverlay(
    serviceName: String,
    providerId: String,
    viewModel: IPTVViewModel,
    onClose: () -> Unit,
    onItemClick: (PlaylistItem) -> Unit
) {
    var selectedFilter by remember(providerId) { mutableStateOf(viewModel.serviceHomeSelectedFilter) }
    var snapshot by remember(providerId) { mutableStateOf<ServiceHomeSnapshot?>(null) }
    var isLoading by remember(providerId) { mutableStateOf(true) }
    var showFilterGrid by remember(providerId) { mutableStateOf(false) }

    var activeSectionId by remember(providerId) { mutableStateOf(viewModel.serviceHomeFocusedSectionId) }
    var isTrailerMuted by remember { mutableStateOf(true) }
    val scrollState = remember(providerId) { ScrollState(viewModel.serviceHomeScrollPosition) }
    val coroutineScope = rememberCoroutineScope()

    val headerAllFocusRequester = remember { FocusRequester() }
    val heroPlayFocusRequester = remember { FocusRequester() }
    val rowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    LaunchedEffect(providerId, selectedFilter) {
        viewModel.serviceHomeSelectedFilter = selectedFilter
        isLoading = true
        snapshot = viewModel.fetchServiceHomeSections(providerId, serviceName, selectedFilter)
        isLoading = false
    }

    LaunchedEffect(snapshot, showFilterGrid) {
        if (snapshot != null && !showFilterGrid) {
            delay(100)
            if (viewModel.lastClickedServiceItemId != null) {
                try {
                    scrollState.scrollTo(viewModel.serviceHomeScrollPosition)
                } catch (_: Exception) {
                }
            } else if (activeSectionId == "service_hero") {
                try {
                    heroPlayFocusRequester.requestFocus()
                } catch (_: Exception) {
                    try {
                        headerAllFocusRequester.requestFocus()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    LaunchedEffect(scrollState.value, scrollState.isScrollInProgress) {
        if (scrollState.isScrollInProgress || scrollState.value > 0) {
            viewModel.serviceHomeScrollPosition = scrollState.value
        }
    }

    BackHandler {
        if (showFilterGrid) {
            showFilterGrid = false
        } else {
            onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown &&
                    (keyEvent.key == Key.Back || keyEvent.key == Key.Escape)
                ) {
                    if (showFilterGrid) {
                        showFilterGrid = false
                    } else {
                        onClose()
                    }
                    true
                } else {
                    false
                }
            }
            .testTag("service_home_screen_$providerId")
    ) {
        if (showFilterGrid) {
            ServiceFilterGridOverlay(
                serviceName = serviceName,
                providerId = providerId,
                initialFilter = selectedFilter,
                viewModel = viewModel,
                onDismiss = { showFilterGrid = false },
                onItemClick = { clicked ->
                    viewModel.lastClickedServiceItemId = clicked.id
                    onItemClick(clicked)
                }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(bottom = 48.dp)
            ) {
                Spacer(modifier = Modifier.height(74.dp))

                val currentSnap = snapshot
                if (isLoading && currentSnap == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(520.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color(0xFFE50914))
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Carregando catálogo $serviceName...",
                                color = Color.LightGray,
                                fontSize = 14.sp
                            )
                        }
                    }
                } else if (currentSnap != null && currentSnap.rows.isEmpty() && currentSnap.heroItem == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Nenhum título encontrado em $serviceName.",
                            color = Color.LightGray,
                            fontSize = 16.sp
                        )
                    }
                } else if (currentSnap != null) {
                    val firstRowId = currentSnap.rows.firstOrNull()?.id
                    val firstRowRequester = firstRowId?.let {
                        rowFocusRequesters.getOrPut(it) { FocusRequester() }
                    }

                    currentSnap.heroItem?.let { hero ->
                        ServiceHeroBillboard(
                            item = hero,
                            viewModel = viewModel,
                            isTrailerAllowed = activeSectionId == "service_hero" && !showFilterGrid,
                            isTrailerMuted = isTrailerMuted,
                            onToggleMute = { isTrailerMuted = !isTrailerMuted },
                            playFocusRequester = heroPlayFocusRequester,
                            upFocusRequester = headerAllFocusRequester,
                            downFocusRequester = firstRowRequester,
                            onFocused = {
                                activeSectionId = "service_hero"
                                viewModel.serviceHomeFocusedSectionId = "service_hero"
                            },
                            onPlay = {
                                viewModel.serviceHomeScrollPosition = scrollState.value
                                viewModel.serviceHomeFocusedSectionId = "service_hero"
                                viewModel.lastClickedServiceItemId = hero.id
                                onItemClick(hero)
                            },
                            onMoreInfo = {
                                viewModel.serviceHomeScrollPosition = scrollState.value
                                viewModel.serviceHomeFocusedSectionId = "service_hero"
                                viewModel.lastClickedServiceItemId = hero.id
                                onItemClick(hero)
                            }
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                    }

                    val rows = currentSnap.rows
                    rows.forEachIndexed { idx, row ->
                        val thisReq = rowFocusRequesters.getOrPut(row.id) { FocusRequester() }
                        val upReq = if (idx == 0) heroPlayFocusRequester else rowFocusRequesters.getOrPut(rows[idx - 1].id) { FocusRequester() }
                        val downReq = if (idx < rows.lastIndex) rowFocusRequesters.getOrPut(rows[idx + 1].id) { FocusRequester() } else null

                        val shouldRestoreThisRow = viewModel.lastClickedServiceItemId != null &&
                            viewModel.serviceHomeFocusedSectionId == row.id

                        ExpandableTrailerMediaRow(
                            sectionId = row.id,
                            title = row.title,
                            items = row.items,
                            viewModel = viewModel,
                            isRowActive = activeSectionId == row.id,
                            isTrailerAllowed = activeSectionId == row.id && !showFilterGrid,
                            isTrailerMuted = isTrailerMuted,
                            onToggleMute = { isTrailerMuted = !isTrailerMuted },
                            onActivateRow = { index ->
                                activeSectionId = row.id
                                viewModel.serviceHomeFocusedSectionId = row.id
                                viewModel.serviceHomeFocusedItemIndex = index
                            },
                            onItemClick = { clickedItem, clickedIndex ->
                                viewModel.serviceHomeScrollPosition = scrollState.value
                                viewModel.serviceHomeFocusedSectionId = row.id
                                viewModel.serviceHomeFocusedItemIndex = clickedIndex
                                viewModel.lastClickedServiceItemId = clickedItem.id
                                onItemClick(clickedItem)
                            },
                            showTop10Badge = row.showTop10,
                            restoreFocusIndex = if (shouldRestoreThisRow) viewModel.serviceHomeFocusedItemIndex else null,
                            onFocusRestored = { viewModel.lastClickedServiceItemId = null },
                            firstItemFocusRequester = thisReq,
                            upFocusRequester = upReq,
                            downFocusRequester = downReq
                        )
                    }
                }
            }

            // Top Floating Service Header Bar (matching ServiceHomeScreen reference)
            ServiceHomeHeaderBar(
                serviceName = serviceName,
                selectedFilter = selectedFilter,
                allTabFocusRequester = headerAllFocusRequester,
                downFocusRequester = heroPlayFocusRequester,
                onBack = onClose,
                onSelectFilter = { filter ->
                    if (selectedFilter != filter) {
                        selectedFilter = filter
                        activeSectionId = "service_hero"
                        coroutineScope.launch {
                            try {
                                scrollState.scrollTo(0)
                            } catch (_: Exception) {
                            }
                        }
                    }
                },
                onOpenFilterGrid = { showFilterGrid = true },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.92f),
                                Color.Black.copy(alpha = 0.65f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(horizontal = 48.dp, vertical = 18.dp)
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ServiceHomeHeaderBar(
    serviceName: String,
    selectedFilter: ServiceHomeFilter,
    allTabFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onBack: () -> Unit,
    onSelectFilter: (ServiceHomeFilter) -> Unit,
    onOpenFilterGrid: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        Text(
            text = serviceName,
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )

        Spacer(modifier = Modifier.width(12.dp))

        ServiceFilterPillButton(
            label = "Todos",
            isSelected = selectedFilter == ServiceHomeFilter.ALL,
            onClick = { onSelectFilter(ServiceHomeFilter.ALL) },
            modifier = Modifier
                .focusRequester(allTabFocusRequester)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                        runCatching { downFocusRequester.requestFocus() }
                        true
                    } else false
                }
        )

        ServiceFilterPillButton(
            label = "Séries TV",
            isSelected = selectedFilter == ServiceHomeFilter.SERIES,
            onClick = { onSelectFilter(ServiceHomeFilter.SERIES) },
            modifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                    runCatching { downFocusRequester.requestFocus() }
                    true
                } else false
            }
        )

        ServiceFilterPillButton(
            label = "Filmes",
            isSelected = selectedFilter == ServiceHomeFilter.MOVIES,
            onClick = { onSelectFilter(ServiceHomeFilter.MOVIES) },
            modifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                    runCatching { downFocusRequester.requestFocus() }
                    true
                } else false
            }
        )

        Spacer(modifier = Modifier.width(6.dp))

        ServiceFilterPillButton(
            label = "Filtrar",
            isSelected = false,
            icon = Icons.Default.Tune,
            onClick = onOpenFilterGrid,
            modifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                    runCatching { downFocusRequester.requestFocus() }
                    true
                } else false
            }
        )
    }
}

@Composable
private fun ServiceFilterPillButton(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    val bgColor = when {
        isFocused -> Color.White
        isSelected -> Color.White.copy(alpha = 0.22f)
        else -> Color.Transparent
    }
    val textColor = if (isFocused) Color.Black else Color.White

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(
                width = 1.dp,
                color = if (isFocused || isSelected) Color.Transparent else Color.White.copy(alpha = 0.32f),
                shape = shape
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                color = textColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ServiceHeroBillboard(
    item: PlaylistItem,
    viewModel: IPTVViewModel,
    isTrailerAllowed: Boolean,
    isTrailerMuted: Boolean,
    onToggleMute: () -> Unit,
    playFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onPlay: () -> Unit,
    onMoreInfo: () -> Unit
) {
    var trailerKey by remember(item.id, isTrailerAllowed) { mutableStateOf<String?>(null) }
    var isTrailerPlaying by remember(item.id, isTrailerAllowed) { mutableStateOf(false) }
    var quickMeta by remember(item.id) { mutableStateOf<QuickTmdbMeta?>(null) }

    var isPlayFocused by remember { mutableStateOf(false) }
    var isInfoFocused by remember { mutableStateOf(false) }
    val infoFocusRequester = remember { FocusRequester() }

    LaunchedEffect(item.id) {
        quickMeta = viewModel.getQuickTmdbMeta(item)
    }

    LaunchedEffect(item.id, isTrailerAllowed) {
        trailerKey = null
        isTrailerPlaying = false
        if (isTrailerAllowed) {
            delay(800)
            trailerKey = viewModel.getTmdbTrailerKey(item)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp)
            .height(420.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0A0A0D))
            .border(
                width = if (isPlayFocused || isInfoFocused) 2.dp else 1.dp,
                color = if (isPlayFocused || isInfoFocused) Color.White else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        if (isTrailerAllowed && !trailerKey.isNullOrBlank()) {
            InlineTrailerPlayer(
                youtubeKey = trailerKey!!,
                muted = isTrailerMuted,
                isActive = true,
                onPlaybackStarted = { isTrailerPlaying = true },
                onPlaybackError = { isTrailerPlaying = false },
                modifier = Modifier.fillMaxSize()
            )
        }

        val backdropAlpha by animateFloatAsState(
            targetValue = if (isTrailerPlaying) 0f else 1f,
            animationSpec = tween(450),
            label = "serviceHeroBackdrop"
        )

        val backdropUrl = item.getEffectiveBackdropUrl()
        if (!backdropUrl.isNullOrBlank()) {
            val ctx = LocalContext.current
            val request = remember(backdropUrl) {
                ImageRequest.Builder(ctx)
                    .data(backdropUrl)
                    .size(1280, 720)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = backdropAlpha }
            )
        }

        // Scrim gradients matching the reference floating hero billboard
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.88f),
                            Color.Black.copy(alpha = 0.35f),
                            Color.Transparent
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.28f),
                            Color.Black.copy(alpha = 0.94f)
                        )
                    )
                )
        )

        if (isTrailerPlaying && !trailerKey.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .focusProperties { canFocus = false }
                    .clickable { onToggleMute() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isTrailerMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                    contentDescription = "Som do trailer",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.62f)
                .padding(28.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            val clearLogoUrl = quickMeta?.clearLogoUrl?.takeIf {
                it.isNotBlank() && !it.endsWith(".jpg", ignoreCase = true)
            }
                ?: item.titleLogoUrl?.takeIf { it.isNotBlank() }
                ?: item.clearLogoUrl?.takeIf { it.isNotBlank() }
                ?: item.getEffectiveTitleLogoUrl()

            var logoError by remember(clearLogoUrl) { mutableStateOf(false) }

            if (!clearLogoUrl.isNullOrBlank() && !logoError) {
                AsyncImage(
                    model = clearLogoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .heightIn(max = 96.dp)
                        .padding(bottom = 10.dp),
                    onState = { st ->
                        if (st is AsyncImagePainter.State.Error) logoError = true
                    }
                )
            } else {
                Text(
                    text = item.cleanTitle ?: item.title,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.SansSerif,
                        shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(2f, 3f), 8f)
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            val typeLabel = if (item.type == "series") "Série" else "Filme"
            val parts = buildList {
                add(typeLabel)
                item.genre?.takeIf { it.isNotBlank() }?.let { add(it) }
                item.year?.take(4)?.takeIf { it.isNotBlank() }?.let { add(it) }
                quickMeta?.runtime?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            val ratingText = item.rating?.takeIf { it.isNotBlank() && it != "0.0" }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = parts.joinToString("  •  "),
                    color = Color(0xFFE5E5E5),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                if (!ratingText.isNullOrBlank()) {
                    Text(text = "•", color = Color(0xFF9E9E9E), fontSize = 13.sp)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFFF5C518))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "IMDb",
                            color = Color.Black,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Text(
                        text = ratingText,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Text(
                text = quickMeta?.description?.takeIf { it.isNotBlank() }
                    ?: item.description?.takeIf { it.isNotBlank() }
                    ?: "Confira os destaques disponíveis neste serviço.",
                color = Color(0xFFD0D0D0),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Reproduzir primary pill
                Box(
                    modifier = Modifier
                        .focusRequester(playFocusRequester)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (isPlayFocused) Color.White else Color.White.copy(alpha = 0.88f))
                        .border(
                            width = if (isPlayFocused) 2.dp else 0.dp,
                            color = if (isPlayFocused) Color.White else Color.Transparent,
                            shape = RoundedCornerShape(24.dp)
                        )
                        .onFocusChanged {
                            isPlayFocused = it.isFocused
                            if (it.isFocused) onFocused()
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown) {
                                when (ev.key) {
                                    Key.DirectionUp -> {
                                        runCatching { upFocusRequester.requestFocus() }
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        if (downFocusRequester != null) {
                                            runCatching { downFocusRequester.requestFocus() }
                                            true
                                        } else false
                                    }
                                    Key.DirectionRight -> {
                                        runCatching { infoFocusRequester.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        }
                        .focusable()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onPlay() }
                        .padding(horizontal = 22.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Reproduzir",
                            color = Color.Black,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Mais informações secondary pill
                Box(
                    modifier = Modifier
                        .focusRequester(infoFocusRequester)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (isInfoFocused) Color.White else Color.White.copy(alpha = 0.16f))
                        .border(
                            width = 1.dp,
                            color = if (isInfoFocused) Color.White else Color.White.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(24.dp)
                        )
                        .onFocusChanged {
                            isInfoFocused = it.isFocused
                            if (it.isFocused) onFocused()
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown) {
                                when (ev.key) {
                                    Key.DirectionUp -> {
                                        runCatching { upFocusRequester.requestFocus() }
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        if (downFocusRequester != null) {
                                            runCatching { downFocusRequester.requestFocus() }
                                            true
                                        } else false
                                    }
                                    Key.DirectionLeft -> {
                                        runCatching { playFocusRequester.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        }
                        .focusable()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onMoreInfo() }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = if (isInfoFocused) Color.Black else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Mais informações",
                            color = if (isInfoFocused) Color.Black else Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceFilterGridOverlay(
    serviceName: String,
    providerId: String,
    initialFilter: ServiceHomeFilter,
    viewModel: IPTVViewModel,
    onDismiss: () -> Unit,
    onItemClick: (PlaylistItem) -> Unit
) {
    var mediaType by remember {
        mutableStateOf(
            when (initialFilter) {
                ServiceHomeFilter.SERIES -> "series"
                ServiceHomeFilter.MOVIES -> "movie"
                ServiceHomeFilter.ALL -> "all"
            }
        )
    }
    var selectedGenreId by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    val genres = remember {
        listOf(
            null to "Todos os gêneros",
            "28" to "Ação",
            "35" to "Comédia",
            "80" to "Crime",
            "18" to "Drama",
            "878" to "Ficção Científica",
            "16" to "Animação",
            "27" to "Terror",
            "10749" to "Romance"
        )
    }

    LaunchedEffect(providerId, mediaType, selectedGenreId) {
        isLoading = true
        val effectiveGenre = if (mediaType == "series") {
            when (selectedGenreId) {
                "28" -> "10759"
                "878" -> "10765"
                else -> selectedGenreId
            }
        } else selectedGenreId
        items = viewModel.fetchServiceFilteredGrid(providerId, mediaType, effectiveGenre)
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 48.dp, vertical = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$serviceName • Explorar catálogo",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Fechar filtro",
                    tint = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ServiceFilterPillButton(
                label = "Todos",
                isSelected = mediaType == "all",
                onClick = { mediaType = "all" }
            )
            ServiceFilterPillButton(
                label = "Filmes",
                isSelected = mediaType == "movie",
                onClick = { mediaType = "movie" }
            )
            ServiceFilterPillButton(
                label = "Séries",
                isSelected = mediaType == "series",
                onClick = { mediaType = "series" }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(genres) { _, (gId, gLabel) ->
                ServiceFilterPillButton(
                    label = gLabel,
                    isSelected = selectedGenreId == gId,
                    onClick = { selectedGenreId = gId }
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFFE50914))
            }
        } else if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Nenhum título encontrado para esse filtro.",
                    color = Color.Gray,
                    fontSize = 16.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 136.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(items, key = { index, item -> "${item.id}_$index" }) { _, item ->
                    TMDBPosterCard(
                        item = item,
                        onClick = { onItemClick(item) }
                    )
                }
            }
        }
    }
}
