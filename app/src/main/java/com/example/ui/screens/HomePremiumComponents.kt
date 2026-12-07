package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.data.model.PlaylistItem
import com.example.data.repository.QuickTmdbMeta
import com.example.ui.components.InlineTrailerPlayer
import com.example.ui.viewmodel.IPTVViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal val HOME_HORIZONTAL_MARGIN = 48.dp
private val POSTER_CARD_WIDTH = 136.dp
private val POSTER_CARD_HEIGHT = 204.dp
private val EXPANDED_CARD_WIDTH = 363.dp // 204 * 16 / 9
private val ROW_CARD_SPACING = 12.dp
private val DESCRIPTION_SLOT_HEIGHT = 76.dp
private val HomeMotionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val HOME_CARD_MORPH_MS = 240

private val BookmarkRibbonShape = GenericShape { size, _ ->
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height)
    lineTo(size.width * 0.5f, size.height * 0.78f)
    lineTo(0f, size.height)
    close()
}

private data class SpotlightCardData(
    val id: String,
    val label: String,
    val backdropUrl: String,
    val mode: String,
    val param: String
)

private data class ServiceCardData(
    val id: String,
    val name: String,
    val providerId: String
)

private data class GenreCardData(
    val id: String,
    val name: String,
    val genreId: String,
    val backdropUrl: String
)

private val homeSpotlights = listOf(
    SpotlightCardData(
        id = "audience_favourites",
        label = "Audience favourites",
        backdropUrl = "https://image.tmdb.org/t/p/w780/xJHokMbljvjADYdit5fK5VQsXEG.jpg",
        mode = "highlight",
        param = "audience_favourites"
    ),
    SpotlightCardData(
        id = "acclaimed_series",
        label = "Acclaimed series",
        backdropUrl = "https://image.tmdb.org/t/p/w780/56v2KjBlU4XaOv9rVYEQypROD7P.jpg",
        mode = "highlight",
        param = "acclaimed_series"
    ),
    SpotlightCardData(
        id = "under_two_hours",
        label = "Under two hours",
        backdropUrl = "https://image.tmdb.org/t/p/w780/nX5XotM9yprCKarRH4fzOq1VM1J.jpg",
        mode = "highlight",
        param = "under_two_hours"
    ),
    SpotlightCardData(
        id = "japanese_animation",
        label = "Japanese animation",
        backdropUrl = "https://image.tmdb.org/t/p/w780/dIWwZW7dJJtqC6CgWzYkNVKIUm8.jpg",
        mode = "highlight",
        param = "japanese_animation"
    )
)

private val homeServices = listOf(
    ServiceCardData(id = "netflix", name = "Netflix", providerId = "8"),
    ServiceCardData(id = "disney_plus", name = "Disney+", providerId = "337"),
    ServiceCardData(id = "apple_tv", name = "Apple TV+", providerId = "350"),
    ServiceCardData(id = "prime_video", name = "Prime Video", providerId = "119"),
    ServiceCardData(id = "hbo_max", name = "HBO Max", providerId = "1899")
)

private val homeGenres = listOf(
    GenreCardData("action", "Ação", "28", "https://image.tmdb.org/t/p/w780/g8sclIV4gj1TZqUpnL82hKOTK3B.jpg"),
    GenreCardData("adventure", "Aventura", "12", "https://image.tmdb.org/t/p/w780/7RyHsO4yDXtBv1zUU3mTpHeQ0d5.jpg"),
    GenreCardData("animation", "Animação", "16", "https://image.tmdb.org/t/p/w780/4HodYYKEIsGOdinkGi2Ucz6X9i0.jpg"),
    GenreCardData("drama", "Drama", "18", "https://image.tmdb.org/t/p/w780/rSPw7tgCH9c6NqICZef4kZjFOQ5.jpg"),
    GenreCardData("crime", "Crime", "80", "https://image.tmdb.org/t/p/w780/tmU7GeKVybMWFButWEGl2M4GeiP.jpg"),
    GenreCardData("horror", "Terror", "27", "https://image.tmdb.org/t/p/w780/2u7zbn8EudG6kLlBzUYqP8RyFU4.jpg"),
    GenreCardData("scifi", "Ficção Científica", "878", "https://image.tmdb.org/t/p/w780/8ZTVqvKDQ8emSGUEMjsS4yHAwrp.jpg"),
    GenreCardData("comedy", "Comédia", "35", "https://image.tmdb.org/t/p/w780/nHf61UzkfFno5X1ofIhugCPus2R.jpg")
)

private data class ActiveDiscoveryRequest(
    val title: String,
    val mode: String,
    val param: String
)

@Composable
fun PremiumHomeTabContent(
    viewModel: IPTVViewModel,
    trendingItems: List<PlaylistItem>,
    popularItems: List<PlaylistItem>,
    bannerIndex: Int,
    onItemPlayOrDetail: (PlaylistItem) -> Unit,
    onContinueWatchingClick: (PlaylistItem) -> Unit,
    onColorExtracted: (Color) -> Unit,
    navBarFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    continueWatchingFirstItemFocusRequester: FocusRequester,
    isHomeTabActive: Boolean
) {
    val homeMovies by viewModel.homeTrendingMovies.collectAsState()
    val homeSeries by viewModel.homeTrendingSeries.collectAsState()
    val homeAnimes by viewModel.homeTrendingAnimes.collectAsState()
    val homeRecent by viewModel.homeRecentlyAdded.collectAsState()
    val homeWeekly by viewModel.homeWeeklyPopularMovies.collectAsState()
    val homeKdramas by viewModel.homeKdramas.collectAsState()
    val homeUpcoming by viewModel.homeUpcomingMovies.collectAsState()
    val trailerItems by viewModel.trailerItems.collectAsState()
    val continueWatchingList by viewModel.continueWatching.collectAsState(initial = emptyList())
    val activeServiceHome by viewModel.activeServiceHome.collectAsState()
    val homeFocusResetTick by viewModel.homeFocusResetTick.collectAsState()

    val filmesEmAlta = remember(homeMovies, trendingItems) {
        if (homeMovies.isNotEmpty()) homeMovies
        else trendingItems.filter { it.type == "movie" }.ifEmpty { trendingItems }
    }
    val seriesEmAlta = remember(homeSeries, trendingItems, popularItems) {
        if (homeSeries.isNotEmpty()) homeSeries
        else (trendingItems + popularItems).filter { it.type == "series" }.distinctBy { it.title }
    }
    val animesEmAlta = remember(homeAnimes) { homeAnimes }
    val top10Filmes = remember(filmesEmAlta) { filmesEmAlta.take(10) }
    val top10Series = remember(seriesEmAlta) { seriesEmAlta.take(10) }
    val adicionadosRecentes = remember(homeRecent, popularItems) {
        if (homeRecent.isNotEmpty()) homeRecent else popularItems
    }
    val maisVistosSemana = remember(homeWeekly, filmesEmAlta) {
        if (homeWeekly.isNotEmpty()) homeWeekly else filmesEmAlta.reversed()
    }
    val novosDoramas = remember(homeKdramas) { homeKdramas }
    val emBreve = remember(homeUpcoming, trailerItems) {
        if (homeUpcoming.isNotEmpty()) homeUpcoming else trailerItems
    }

    val isHomeReady = filmesEmAlta.isNotEmpty() || seriesEmAlta.isNotEmpty() || trendingItems.isNotEmpty() || popularItems.isNotEmpty()

    var activeSectionId by remember { mutableStateOf(viewModel.homeFocusedSectionId) }
    var isTrailerMuted by remember { mutableStateOf(true) }
    var activeDiscovery by remember { mutableStateOf<ActiveDiscoveryRequest?>(null) }

    // Track ServiceHome exit to restore focus right back to the clicked Service card
    var wasServiceOpen by remember { mutableStateOf(false) }
    var restoreServiceIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(activeServiceHome) {
        if (activeServiceHome != null) {
            wasServiceOpen = true
        } else if (wasServiceOpen) {
            wasServiceOpen = false
            activeSectionId = "servicos"
            viewModel.homeFocusedSectionId = "servicos"
            restoreServiceIndex = viewModel.homeFocusedItemIndex
        }
    }

    // Respond to Back/ESC reset signal from MainScreen
    LaunchedEffect(homeFocusResetTick) {
        if (homeFocusResetTick > 0) {
            activeSectionId = "hero_banner"
            viewModel.homeFocusedSectionId = "hero_banner"
            viewModel.homeFocusedItemIndex = 0
        }
    }

    val filmesRowFocusRequester = remember { FocusRequester() }
    val seriesRowFocusRequester = remember { FocusRequester() }
    val animesRowFocusRequester = remember { FocusRequester() }
    val destaquesFocusRequester = remember { FocusRequester() }
    val servicosFocusRequester = remember { FocusRequester() }
    val generosFocusRequester = remember { FocusRequester() }
    val top10FilmesFocusRequester = remember { FocusRequester() }
    val top10SeriesFocusRequester = remember { FocusRequester() }
    val recentesFocusRequester = remember { FocusRequester() }
    val semanaFocusRequester = remember { FocusRequester() }
    val doramasFocusRequester = remember { FocusRequester() }
    val emBreveFocusRequester = remember { FocusRequester() }

    val trailersEnabledOnHome = isHomeTabActive && activeServiceHome == null && activeDiscovery == null

    if (isHomeReady) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black)
        ) {
            // 1. Cartão Flutuante da Tela Inicial (Hero Banner com Trailer inline)
            val activeBannerItems = remember(trendingItems, filmesEmAlta) {
                if (trendingItems.isNotEmpty()) trendingItems else filmesEmAlta
            }

            LaunchedEffect(activeBannerItems) {
                if (activeBannerItems.isNotEmpty()) {
                    viewModel.startBannerTimer(activeBannerItems.size)
                }
            }

            if (activeBannerItems.isNotEmpty()) {
                val safeIndex = bannerIndex % activeBannerItems.size
                val activeBanner = activeBannerItems[safeIndex]

                val nextIndex = (safeIndex + 1) % activeBannerItems.size
                val nextBannerItem = activeBannerItems[nextIndex]
                val nextBackdrop = nextBannerItem.getEffectiveBackdropUrl()
                val nextTitleLogo = nextBannerItem.titleLogoUrl?.takeIf { it.isNotBlank() }
                    ?: nextBannerItem.logo?.takeIf { it.isNotBlank() }
                    ?: nextBannerItem.getEffectiveTitleLogoUrl()
                if (!nextBackdrop.isNullOrEmpty() || !nextTitleLogo.isNullOrEmpty()) {
                    val context = LocalContext.current
                    LaunchedEffect(nextBackdrop, nextTitleLogo) {
                        listOfNotNull(nextBackdrop, nextTitleLogo)
                            .distinct()
                            .forEach { imageUrl ->
                                context.imageLoader.enqueue(
                                    ImageRequest.Builder(context)
                                        .data(imageUrl)
                                        .memoryCachePolicy(CachePolicy.ENABLED)
                                        .diskCachePolicy(CachePolicy.ENABLED)
                                        .build()
                                )
                            }
                    }
                }

                // Restore focus to Hero Banner if user returned from Detail opened from Hero Banner
                LaunchedEffect(viewModel.lastClickedItemId, activeSectionId) {
                    if (viewModel.lastClickedItemId != null && viewModel.homeFocusedSectionId == "hero_banner") {
                        delay(180)
                        runCatching { contentFocusRequester.requestFocus() }
                        viewModel.lastClickedItemId = null
                    }
                }

                FeaturedHeroBanner(
                    item = activeBanner,
                    onNext = { viewModel.nextBanner(activeBannerItems.size) },
                    viewModel = viewModel,
                    onPrev = { viewModel.prevBanner(activeBannerItems.size) },
                    onClick = {
                        viewModel.homeFocusedSectionId = "hero_banner"
                        viewModel.homeFocusedItemIndex = safeIndex
                        onItemPlayOrDetail(activeBanner)
                    },
                    onColorExtracted = onColorExtracted,
                    onUpPressed = { runCatching { navBarFocusRequester.requestFocus() } },
                    onDownPressed = {
                        if (continueWatchingList.isNotEmpty()) {
                            runCatching { continueWatchingFirstItemFocusRequester.requestFocus() }
                        } else {
                            runCatching { filmesRowFocusRequester.requestFocus() }
                        }
                    },
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "hero_banner",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onBannerFocusChange = { focused ->
                        if (focused) {
                            activeSectionId = "hero_banner"
                            viewModel.homeFocusedSectionId = "hero_banner"
                        }
                    },
                    modifier = Modifier.focusRequester(contentFocusRequester)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2. Continue Assistindo (preservado integralmente)
            if (continueWatchingList.isNotEmpty()) {
                ContinueWatchingRowSection(
                    viewModel = viewModel,
                    onPlay = { cwItem ->
                        viewModel.homeFocusedSectionId = "continue_watching"
                        onContinueWatchingClick(cwItem)
                    },
                    firstItemFocusRequester = continueWatchingFirstItemFocusRequester
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Helper to check if a section should restore card focus after returning from DetailScreen
            fun restoreIndexFor(sectionId: String): Int? =
                if (viewModel.lastClickedItemId != null && viewModel.homeFocusedSectionId == sectionId) {
                    viewModel.homeFocusedItemIndex
                } else null

            // 3. Filmes em alta
            if (filmesEmAlta.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "filmes_em_alta",
                    title = "Filmes em alta",
                    items = filmesEmAlta,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "filmes_em_alta",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "filmes_em_alta",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "filmes_em_alta"
                        viewModel.homeFocusedSectionId = "filmes_em_alta"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "filmes_em_alta"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("filmes_em_alta"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = filmesRowFocusRequester,
                    upFocusRequester = if (continueWatchingList.isNotEmpty()) continueWatchingFirstItemFocusRequester else contentFocusRequester,
                    downFocusRequester = if (seriesEmAlta.isNotEmpty()) seriesRowFocusRequester else destaquesFocusRequester
                )
            }

            // 4. Séries em alta
            if (seriesEmAlta.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "series_em_alta",
                    title = "Séries em alta",
                    items = seriesEmAlta,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "series_em_alta",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "series_em_alta",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "series_em_alta"
                        viewModel.homeFocusedSectionId = "series_em_alta"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "series_em_alta"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("series_em_alta"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = seriesRowFocusRequester,
                    upFocusRequester = filmesRowFocusRequester,
                    downFocusRequester = if (animesEmAlta.isNotEmpty()) animesRowFocusRequester else destaquesFocusRequester
                )
            }

            // 5. Animes em alta
            if (animesEmAlta.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "animes_em_alta",
                    title = "Animes em alta",
                    items = animesEmAlta,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "animes_em_alta",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "animes_em_alta",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "animes_em_alta"
                        viewModel.homeFocusedSectionId = "animes_em_alta"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "animes_em_alta"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("animes_em_alta"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = animesRowFocusRequester,
                    upFocusRequester = seriesRowFocusRequester,
                    downFocusRequester = destaquesFocusRequester
                )
            }

            // 6. Destaques
            SpotlightCardsRow(
                title = "Destaques",
                cards = homeSpotlights,
                firstItemFocusRequester = destaquesFocusRequester,
                upFocusRequester = if (animesEmAlta.isNotEmpty()) animesRowFocusRequester else seriesRowFocusRequester,
                downFocusRequester = servicosFocusRequester,
                restoreFocusIndex = restoreIndexFor("destaques"),
                onFocusRestored = { viewModel.lastClickedItemId = null },
                onActivateRow = { idx ->
                    activeSectionId = "destaques"
                    viewModel.homeFocusedSectionId = "destaques"
                    viewModel.homeFocusedItemIndex = idx
                },
                onCardClick = { card, idx ->
                    viewModel.homeFocusedSectionId = "destaques"
                    viewModel.homeFocusedItemIndex = idx
                    activeDiscovery = ActiveDiscoveryRequest(card.label, card.mode, card.param)
                }
            )

            // 7. Serviços -> Opens Full-Screen ServiceHomeOverlay matching Arvio!
            StreamingServicesRow(
                title = "Serviços",
                services = homeServices,
                firstItemFocusRequester = servicosFocusRequester,
                upFocusRequester = destaquesFocusRequester,
                downFocusRequester = generosFocusRequester,
                restoreFocusIndex = restoreServiceIndex ?: restoreIndexFor("servicos"),
                onFocusRestored = {
                    restoreServiceIndex = null
                    viewModel.lastClickedItemId = null
                },
                onActivateRow = { idx ->
                    activeSectionId = "servicos"
                    viewModel.homeFocusedSectionId = "servicos"
                    viewModel.homeFocusedItemIndex = idx
                },
                onServiceClick = { service, idx ->
                    viewModel.homeFocusedSectionId = "servicos"
                    viewModel.homeFocusedItemIndex = idx
                    viewModel.openServiceHome(service.name, service.providerId)
                }
            )

            // 8. Gêneros
            GenresCardsRow(
                title = "Gêneros",
                genres = homeGenres,
                firstItemFocusRequester = generosFocusRequester,
                upFocusRequester = servicosFocusRequester,
                downFocusRequester = if (top10Filmes.isNotEmpty()) top10FilmesFocusRequester else null,
                restoreFocusIndex = restoreIndexFor("generos"),
                onFocusRestored = { viewModel.lastClickedItemId = null },
                onActivateRow = { idx ->
                    activeSectionId = "generos"
                    viewModel.homeFocusedSectionId = "generos"
                    viewModel.homeFocusedItemIndex = idx
                },
                onGenreClick = { genre, idx ->
                    viewModel.homeFocusedSectionId = "generos"
                    viewModel.homeFocusedItemIndex = idx
                    activeDiscovery = ActiveDiscoveryRequest(genre.name, "genre", genre.genreId)
                }
            )

            // 9. Top 10 Filmes Hoje
            if (top10Filmes.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "top10_filmes",
                    title = "Top 10 Filmes Hoje",
                    items = top10Filmes,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "top10_filmes",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "top10_filmes",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "top10_filmes"
                        viewModel.homeFocusedSectionId = "top10_filmes"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "top10_filmes"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    showTop10Badge = true,
                    restoreFocusIndex = restoreIndexFor("top10_filmes"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = top10FilmesFocusRequester,
                    upFocusRequester = generosFocusRequester,
                    downFocusRequester = if (top10Series.isNotEmpty()) top10SeriesFocusRequester else recentesFocusRequester
                )
            }

            // 10. Top 10 Séries Hoje
            if (top10Series.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "top10_series",
                    title = "Top 10 Séries Hoje",
                    items = top10Series,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "top10_series",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "top10_series",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "top10_series"
                        viewModel.homeFocusedSectionId = "top10_series"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "top10_series"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    showTop10Badge = true,
                    restoreFocusIndex = restoreIndexFor("top10_series"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = top10SeriesFocusRequester,
                    upFocusRequester = top10FilmesFocusRequester,
                    downFocusRequester = recentesFocusRequester
                )
            }

            // 11. Adicionados recentemente
            if (adicionadosRecentes.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "adicionados_recentemente",
                    title = "Adicionados recentemente",
                    items = adicionadosRecentes,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "adicionados_recentemente",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "adicionados_recentemente",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "adicionados_recentemente"
                        viewModel.homeFocusedSectionId = "adicionados_recentemente"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "adicionados_recentemente"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("adicionados_recentemente"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = recentesFocusRequester,
                    upFocusRequester = if (top10Series.isNotEmpty()) top10SeriesFocusRequester else top10FilmesFocusRequester,
                    downFocusRequester = semanaFocusRequester
                )
            }

            // 12. Filmes mais vistos da semana
            if (maisVistosSemana.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "mais_vistos_semana",
                    title = "Filmes mais vistos da semana",
                    items = maisVistosSemana,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "mais_vistos_semana",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "mais_vistos_semana",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "mais_vistos_semana"
                        viewModel.homeFocusedSectionId = "mais_vistos_semana"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "mais_vistos_semana"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("mais_vistos_semana"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = semanaFocusRequester,
                    upFocusRequester = recentesFocusRequester,
                    downFocusRequester = if (novosDoramas.isNotEmpty()) doramasFocusRequester else emBreveFocusRequester
                )
            }

            // 13. Novos Doramas / K-Dramas
            if (novosDoramas.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "novos_doramas",
                    title = "Novos Doramas / K-Dramas",
                    items = novosDoramas,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "novos_doramas",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "novos_doramas",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "novos_doramas"
                        viewModel.homeFocusedSectionId = "novos_doramas"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "novos_doramas"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("novos_doramas"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = doramasFocusRequester,
                    upFocusRequester = semanaFocusRequester,
                    downFocusRequester = emBreveFocusRequester
                )
            }

            // 14. Em breve
            if (emBreve.isNotEmpty()) {
                ExpandableTrailerMediaRow(
                    sectionId = "em_breve",
                    title = "Em breve",
                    items = emBreve,
                    viewModel = viewModel,
                    isRowActive = activeSectionId == "em_breve",
                    isTrailerAllowed = trailersEnabledOnHome && activeSectionId == "em_breve",
                    isTrailerMuted = isTrailerMuted,
                    onToggleMute = { isTrailerMuted = !isTrailerMuted },
                    onActivateRow = { idx ->
                        activeSectionId = "em_breve"
                        viewModel.homeFocusedSectionId = "em_breve"
                        viewModel.homeFocusedItemIndex = idx
                    },
                    onItemClick = { clicked, idx ->
                        viewModel.homeFocusedSectionId = "em_breve"
                        viewModel.homeFocusedItemIndex = idx
                        onItemPlayOrDetail(clicked)
                    },
                    restoreFocusIndex = restoreIndexFor("em_breve"),
                    onFocusRestored = { viewModel.lastClickedItemId = null },
                    firstItemFocusRequester = emBreveFocusRequester,
                    upFocusRequester = if (novosDoramas.isNotEmpty()) doramasFocusRequester else semanaFocusRequester,
                    downFocusRequester = null
                )
            }

            Spacer(modifier = Modifier.height(64.dp))
        }

        // Discovery Modal for Destaques / Gêneros
        activeDiscovery?.let { req ->
            HomeDiscoveryDialog(
                request = req,
                viewModel = viewModel,
                onDismiss = { activeDiscovery = null },
                onItemClick = { clickedItem ->
                    activeDiscovery = null
                    onItemPlayOrDetail(clickedItem)
                }
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(620.dp)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color(0xFFE50914))
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Carregando tela inicial...",
                    color = Color.LightGray,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ExpandableTrailerMediaRow(
    sectionId: String,
    title: String,
    items: List<PlaylistItem>,
    viewModel: IPTVViewModel,
    isRowActive: Boolean,
    isTrailerAllowed: Boolean,
    isTrailerMuted: Boolean,
    onToggleMute: () -> Unit,
    onActivateRow: (Int) -> Unit,
    onItemClick: (PlaylistItem, Int) -> Unit,
    showTop10Badge: Boolean = false,
    restoreFocusIndex: Int? = null,
    onFocusRestored: () -> Unit = {},
    firstItemFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    val initialIndex = remember(sectionId) {
        restoreFocusIndex?.coerceIn(0, (items.size - 1).coerceAtLeast(0)) ?: 0
    }
    var activeCardIndex by remember(sectionId) { mutableIntStateOf(initialIndex) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val rowFocusRequesters = remember(sectionId) { mutableMapOf<Int, FocusRequester>() }
    fun requesterFor(idx: Int): FocusRequester =
        if (idx == 0 && firstItemFocusRequester != null) firstItemFocusRequester
        else rowFocusRequesters.getOrPut(idx) { FocusRequester() }

    val activeItem = items.getOrNull(activeCardIndex)

    var resolvedTrailerKey by remember(activeItem?.id, isTrailerAllowed) { mutableStateOf<String?>(null) }
    var isTrailerPlaying by remember(activeItem?.id, isTrailerAllowed) { mutableStateOf(false) }
    val quickMetaById = remember(sectionId) { mutableStateMapOf<Int, QuickTmdbMeta>() }

    LaunchedEffect(activeItem?.id, isRowActive) {
        if (isRowActive && activeItem != null && !quickMetaById.containsKey(activeItem.id)) {
            val meta = viewModel.getQuickTmdbMeta(activeItem)
            if (meta != null) {
                quickMetaById[activeItem.id] = meta
            }
        }
    }

    LaunchedEffect(activeItem?.id, isTrailerAllowed) {
        resolvedTrailerKey = null
        isTrailerPlaying = false
        if (isTrailerAllowed && activeItem != null) {
            delay(650)
            val key = viewModel.getTmdbTrailerKey(activeItem)
            resolvedTrailerKey = key
        }
    }

    // Restore focus to exact clicked card when returning from DetailScreen
    LaunchedEffect(restoreFocusIndex, items.size) {
        if (restoreFocusIndex != null && items.isNotEmpty()) {
            val targetIdx = restoreFocusIndex.coerceIn(0, items.lastIndex)
            activeCardIndex = targetIdx
            delay(200)
            try {
                listState.scrollToItem(targetIdx)
                delay(50)
                requesterFor(targetIdx).requestFocus()
            } catch (_: Exception) {
            } finally {
                onFocusRestored()
            }
        }
    }

    // Bring row cleanly into vertical viewport when activated
    LaunchedEffect(isRowActive, activeCardIndex) {
        if (isRowActive && restoreFocusIndex == null) {
            try {
                val extraBottomPx = with(density) { 80.dp.toPx() }
                bringIntoViewRequester.bringIntoView(
                    androidx.compose.ui.geometry.Rect(
                        left = 0f,
                        top = -with(density) { 64.dp.toPx() },
                        right = 0f,
                        bottom = with(density) { 330.dp.toPx() } + extraBottomPx
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    // Smooth Arvio-style horizontal glide (railOffset) along fixed 136dp slots
    val railOffset = remember(sectionId) { Animatable(0f) }
    var lastAnchor by remember(sectionId) { mutableIntStateOf(if (restoreFocusIndex != null) initialIndex else -1) }
    LaunchedEffect(activeCardIndex, isRowActive) {
        if (!isRowActive) return@LaunchedEffect
        val targetAnchor = activeCardIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        val prevAnchor = lastAnchor
        lastAnchor = targetAnchor
        if (prevAnchor == targetAnchor) return@LaunchedEffect

        val visibleAnchor = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetAnchor }
        val stepDelta = abs(targetAnchor - prevAnchor)
        if (prevAnchor >= 0 && stepDelta in 1..3) {
            val startPx = visibleAnchor?.offset?.toFloat() ?: run {
                val slotPx = with(density) { (POSTER_CARD_WIDTH + ROW_CARD_SPACING).toPx() }
                if (targetAnchor > prevAnchor) slotPx else -slotPx
            }
            railOffset.snapTo(startPx)
            listState.requestScrollToItem(targetAnchor, -railOffset.value.roundToInt())
            railOffset.animateTo(
                targetValue = 0f,
                animationSpec = tween(HOME_CARD_MORPH_MS, easing = HomeMotionEasing)
            ) {
                listState.requestScrollToItem(targetAnchor, -value.roundToInt())
            }
        } else {
            listState.scrollToItem(targetAnchor)
        }
    }

    // Fixed-slot horizontal shift & clip progress (zero re-measurement, zero extra 92dp gap!)
    val extraPx = with(density) { (EXPANDED_CARD_WIDTH - POSTER_CARD_WIDTH).toPx() }
    val openIndex = remember(sectionId) { mutableIntStateOf(-1) }
    val closingIndex = remember(sectionId) { mutableIntStateOf(-1) }
    val openProgress = remember(sectionId) { Animatable(0f) }
    val closingProgress = remember(sectionId) { Animatable(0f) }

    val targetOpen = if (isRowActive && activeCardIndex in items.indices) activeCardIndex else -1
    LaunchedEffect(targetOpen) {
        if (targetOpen == openIndex.intValue) return@LaunchedEffect
        val previous = openIndex.intValue
        val previousProgress = openProgress.value
        openIndex.intValue = targetOpen
        openProgress.snapTo(0f)
        if (previous >= 0 && previousProgress > 0f) {
            closingIndex.intValue = previous
            closingProgress.snapTo(previousProgress)
        }
        val spec = tween<Float>(HOME_CARD_MORPH_MS, easing = HomeMotionEasing)
        coroutineScope {
            launch {
                closingProgress.animateTo(0f, spec)
                closingIndex.intValue = -1
            }
            if (targetOpen >= 0) {
                launch { openProgress.animateTo(1f, spec) }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
            .padding(top = 8.dp, bottom = 6.dp)
            .testTag("home_row_$sectionId")
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = HOME_HORIZONTAL_MARGIN, end = HOME_HORIZONTAL_MARGIN, bottom = 10.dp)
        )

        LazyRow(
            state = listState,
            contentPadding = PaddingValues(start = HOME_HORIZONTAL_MARGIN, end = EXPANDED_CARD_WIDTH + POSTER_CARD_WIDTH * 2),
            horizontalArrangement = Arrangement.spacedBy(ROW_CARD_SPACING),
            verticalAlignment = Alignment.Top
        ) {
            itemsIndexed(items, key = { index, item -> "${sectionId}_${item.id}_$index" }) { index, item ->
                val isOpen = openIndex.intValue == index
                val isClosing = closingIndex.intValue == index
                val isWide = isOpen || isClosing
                val isExpanded = isRowActive && index == activeCardIndex

                val itemFocusRequester = remember(sectionId, index, firstItemFocusRequester) {
                    requesterFor(index)
                }

                // Fixed poster-width slot; cards after an open/closing card shift right smoothly in graphicsLayer
                Box(
                    modifier = Modifier
                        .zIndex(if (isWide) 1f else 0f)
                        .size(POSTER_CARD_WIDTH, POSTER_CARD_HEIGHT)
                        .graphicsLayer {
                            var shift = 0f
                            val open = openIndex.intValue
                            if (open in 0 until index) shift += openProgress.value
                            val closing = closingIndex.intValue
                            if (closing in 0 until index) shift += closingProgress.value
                            translationX = shift * extraPx * (if (isRtl) -1f else 1f)
                        }
                ) {
                    val revealModifier = if (isWide) {
                        val progress = if (isOpen) openProgress else closingProgress
                        Modifier
                            .fixedWideSlot(EXPANDED_CARD_WIDTH, POSTER_CARD_HEIGHT)
                            .cardRevealClipAndRing(POSTER_CARD_WIDTH, EXPANDED_CARD_WIDTH, progress::value, ring = isOpen)
                    } else {
                        val borderColor by animateColorAsState(
                            targetValue = Color.White.copy(alpha = 0.08f),
                            animationSpec = tween(150),
                            label = "posterBorder"
                        )
                        Modifier
                            .matchParentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                    }

                    Box(
                        modifier = revealModifier
                            .focusRequester(itemFocusRequester)
                            .background(Color(0xFF0D0D0F))
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    activeCardIndex = index
                                    onActivateRow(index)
                                }
                            }
                            .pointerInput(index, sectionId) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Enter) {
                                            activeCardIndex = index
                                            onActivateRow(index)
                                        }
                                    }
                                }
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.type == KeyEventType.KeyDown) {
                                    when (keyEvent.key) {
                                        Key.DirectionUp -> {
                                            if (upFocusRequester != null) {
                                                runCatching { upFocusRequester.requestFocus() }.isSuccess
                                            } else false
                                        }
                                        Key.DirectionDown -> {
                                            if (downFocusRequester != null) {
                                                runCatching { downFocusRequester.requestFocus() }.isSuccess
                                            } else false
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                            .focusable()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                val itemMeta = quickMetaById[item.id]
                                val cachedLogo = itemMeta?.clearLogoUrl?.takeIf {
                                    it.isNotBlank() && !it.endsWith(".jpg", ignoreCase = true)
                                } ?: viewModel.getCachedTitleLogo(item)
                                val enrichedItem = item.copy(
                                    titleLogoUrl = item.titleLogoUrl?.takeIf { it.isNotBlank() } ?: cachedLogo,
                                    clearLogoUrl = item.clearLogoUrl?.takeIf { it.isNotBlank() } ?: cachedLogo,
                                    description = item.description?.takeIf { it.isNotBlank() } ?: itemMeta?.description,
                                    runtime = item.runtime?.takeIf { it.isNotBlank() } ?: itemMeta?.runtime
                                )
                                onItemClick(enrichedItem, index)
                            }
                            .testTag("home_card_${sectionId}_$index")
                    ) {
                        // Native Media3 ExoPlayer Inline Trailer behind backdrop ONLY when expanded & active
                        if (isExpanded && isTrailerAllowed && !resolvedTrailerKey.isNullOrBlank()) {
                            InlineTrailerPlayer(
                                youtubeKey = resolvedTrailerKey!!,
                                muted = isTrailerMuted,
                                isActive = true,
                                onPlaybackStarted = { isTrailerPlaying = true },
                                onPlaybackError = { isTrailerPlaying = false },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        val backdropCoverAlpha by animateFloatAsState(
                            targetValue = if (isExpanded && isTrailerPlaying) 0f else 1f,
                            animationSpec = tween(durationMillis = 450),
                            label = "cardBackdropFade"
                        )

                        val kenBurnsScale = if (isExpanded && !isTrailerPlaying) {
                            val infiniteTransition = rememberInfiniteTransition(label = "cardKenBurns")
                            infiniteTransition.animateFloat(
                                initialValue = 1.0f,
                                targetValue = 1.05f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(durationMillis = 8500),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "cardKenBurnsScale"
                            ).value
                        } else {
                            1.0f
                        }

                        val imageUrl = if (isWide) {
                            item.getEffectiveBackdropUrl()?.takeIf { it.isNotBlank() }
                                ?: item.getEffectiveLogoUrl()
                        } else {
                            item.posterUrl?.takeIf { it.isNotBlank() }
                                ?: item.logoUrl?.takeIf { it.isNotBlank() }
                                ?: item.getEffectiveLogoUrl()
                        }

                        if (!imageUrl.isNullOrBlank()) {
                            val context = LocalContext.current
                            val request = remember(imageUrl, isWide) {
                                ImageRequest.Builder(context)
                                    .data(imageUrl)
                                    .size(
                                        width = if (isWide) 780 else 300,
                                        height = if (isWide) 440 else 450
                                    )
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
                                    .graphicsLayer {
                                        alpha = backdropCoverAlpha
                                        scaleX = kenBurnsScale
                                        scaleY = kenBurnsScale
                                    }
                            )
                        }

                        if (isWide) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.25f),
                                                Color.Black.copy(alpha = 0.85f)
                                            )
                                        )
                                    )
                            )
                        }

                        // Top-left Yellow Bookmark Rank Ribbon for Top 10 sections
                        if (showTop10Badge && index < 10) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = 10.dp)
                                    .width(26.dp)
                                    .height(36.dp)
                                    .clip(BookmarkRibbonShape)
                                    .background(Color(0xFFF5B81D)),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    color = Color(0xFF111111),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        // Mute / Unmute toggle button in top-right when trailer is playing
                        if (isExpanded && isTrailerPlaying && !resolvedTrailerKey.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                                    .focusProperties { canFocus = false }
                                    .clickable { onToggleMute() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isTrailerMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                    contentDescription = if (isTrailerMuted) "Ativar som do trailer" else "Silenciar trailer",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Bottom-Left Title Logo inside expanded card
                        if (isWide) {
                            val itemMeta = quickMetaById[item.id]
                            val effectiveLogoUrl = itemMeta?.clearLogoUrl?.takeIf {
                                it.isNotBlank() && !it.endsWith(".jpg", ignoreCase = true)
                            }
                                ?: item.titleLogoUrl?.takeIf { it.isNotBlank() }
                                ?: item.clearLogoUrl?.takeIf { it.isNotBlank() }
                                ?: item.getEffectiveTitleLogoUrl()

                            var logoFailed by remember(effectiveLogoUrl) { mutableStateOf(false) }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                                    .widthIn(max = 195.dp)
                                    .heightIn(max = 64.dp),
                                contentAlignment = Alignment.BottomStart
                            ) {
                                if (!effectiveLogoUrl.isNullOrBlank() && !logoFailed) {
                                    AsyncImage(
                                        model = effectiveLogoUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Fit,
                                        alignment = Alignment.BottomStart,
                                        modifier = Modifier
                                            .widthIn(max = 190.dp)
                                            .heightIn(max = 60.dp),
                                        onState = { state ->
                                            if (state is AsyncImagePainter.State.Error) {
                                                logoFailed = true
                                            }
                                        }
                                    )
                                } else {
                                    Text(
                                        text = item.cleanTitle ?: item.title,
                                        style = TextStyle(
                                            color = Color.White,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = FontFamily.SansSerif,
                                            shadow = Shadow(
                                                color = Color.Black.copy(alpha = 0.9f),
                                                offset = Offset(1f, 2f),
                                                blurRadius = 6f
                                            )
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fixed-height Metadata & Synopsis slot below LazyRow (exact Arvio rhythm: zero vertical jump!)
        val descAlpha by animateFloatAsState(
            targetValue = if (isRowActive && activeItem != null) 1f else 0f,
            animationSpec = tween(180, easing = HomeMotionEasing),
            label = "rowDescriptionAlpha"
        )
        val lastItemHolder = remember(sectionId) { arrayOfNulls<PlaylistItem>(1) }
        if (isRowActive && activeItem != null) lastItemHolder[0] = activeItem
        val shownItem = if (isRowActive && activeItem != null) activeItem else lastItemHolder[0]

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(DESCRIPTION_SLOT_HEIGHT)
                .graphicsLayer { alpha = descAlpha }
        ) {
            if (shownItem != null && descAlpha > 0.01f) {
                ExpandedCardMetadataFooter(
                    item = shownItem,
                    quickMeta = quickMetaById[shownItem.id],
                    modifier = Modifier
                        .padding(start = HOME_HORIZONTAL_MARGIN + 2.dp, end = HOME_HORIZONTAL_MARGIN, top = 10.dp)
                        .widthIn(max = EXPANDED_CARD_WIDTH + POSTER_CARD_WIDTH + ROW_CARD_SPACING)
                        .fillMaxWidth()
                )
            }
        }
    }
}

private fun Modifier.fixedWideSlot(width: Dp, height: Dp): Modifier =
    layout { measurable, constraints ->
        val w = width.roundToPx()
        val h = height.roundToPx()
        val placeable = measurable.measure(Constraints.fixed(w, h))
        layout(constraints.maxWidth, h) { placeable.placeRelative(0, 0) }
    }

private fun Modifier.cardRevealClipAndRing(
    closedWidth: Dp,
    openWidth: Dp,
    progress: () -> Float,
    ring: Boolean
): Modifier = graphicsLayer {
    val closed = closedWidth.toPx()
    val revealed = closed + (openWidth.toPx() - closed) * progress().coerceIn(0f, 1f)
    val radius = 10.dp.toPx()
    clip = true
    shape = CardRevealShape(revealed, radius)
}.drawWithContent {
    drawContent()
    if (!ring) return@drawWithContent
    val closed = closedWidth.toPx()
    val revealed = closed + (openWidth.toPx() - closed) * progress().coerceIn(0f, 1f)
    val stroke = 2.dp.toPx()
    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - revealed else 0f
    drawRoundRect(
        Color.White,
        Offset(left + stroke / 2f, stroke / 2f),
        Size(revealed - stroke, size.height - stroke),
        CornerRadius(10.dp.toPx() - stroke / 2f),
        style = Stroke(stroke)
    )
}

private class CardRevealShape(private val width: Float, private val radius: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = width.coerceAtMost(size.width)
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
        return Outline.Rounded(
            RoundRect(left, 0f, left + w, size.height, CornerRadius(radius))
        )
    }
}

@Composable
private fun ExpandedCardMetadataFooter(
    item: PlaylistItem,
    quickMeta: QuickTmdbMeta?,
    modifier: Modifier = Modifier
) {
    val typeLabel = if (item.type == "series") "Série" else "Filme"
    val genreLabel = item.genre?.takeIf { it.isNotBlank() }
    val yearLabel = item.year?.take(4)?.takeIf { it.isNotBlank() }
    val runtimeLabel = quickMeta?.runtime ?: item.runtime?.takeIf { it.isNotBlank() }
        ?: if (item.type == "series") "45m" else null
    val certLabel = quickMeta?.certification
    val ratingText = item.rating?.takeIf { it.isNotBlank() && it != "0.0" }
    val synopsis = quickMeta?.description?.takeIf { it.isNotBlank() }
        ?: item.description?.takeIf { it.isNotBlank() }
        ?: "Nenhuma descrição disponível."

    val parts = remember(typeLabel, genreLabel, yearLabel, runtimeLabel, certLabel) {
        buildList {
            add(typeLabel)
            if (!genreLabel.isNullOrBlank()) add(genreLabel)
            if (!yearLabel.isNullOrBlank()) add(yearLabel)
            if (!runtimeLabel.isNullOrBlank()) add(runtimeLabel)
            if (!certLabel.isNullOrBlank()) add(certLabel)
        }
    }

    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = parts.joinToString("  •  "),
                color = Color(0xFFE5E5E5),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (!ratingText.isNullOrBlank()) {
                Text(
                    text = "•",
                    color = Color(0xFF9E9E9E),
                    fontSize = 13.sp
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFFF5C518))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "IMDb",
                        color = Color.Black,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.2).sp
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

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = synopsis,
            color = Color(0xFFB3B3B3),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SpotlightCardsRow(
    title: String,
    cards: List<SpotlightCardData>,
    firstItemFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    downFocusRequester: FocusRequester?,
    restoreFocusIndex: Int? = null,
    onFocusRestored: () -> Unit = {},
    onActivateRow: (Int) -> Unit,
    onCardClick: (SpotlightCardData, Int) -> Unit
) {
    val listState = rememberLazyListState()
    val cardFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    fun requesterFor(idx: Int): FocusRequester =
        if (idx == 0) firstItemFocusRequester else cardFocusRequesters.getOrPut(idx) { FocusRequester() }

    LaunchedEffect(restoreFocusIndex) {
        if (restoreFocusIndex != null && cards.isNotEmpty()) {
            val idx = restoreFocusIndex.coerceIn(0, cards.lastIndex)
            delay(200)
            runCatching {
                listState.scrollToItem(idx)
                delay(50)
                requesterFor(idx).requestFocus()
            }
            onFocusRestored()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 14.dp)
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = HOME_HORIZONTAL_MARGIN, end = HOME_HORIZONTAL_MARGIN, bottom = 12.dp)
        )

        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = HOME_HORIZONTAL_MARGIN),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(cards, key = { _, c -> c.id }) { index, card ->
                var isFocused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (isFocused) 1.03f else 1f,
                    animationSpec = tween(180),
                    label = "spotlightScale"
                )
                val reqModifier = Modifier.focusRequester(remember(index) { requesterFor(index) })
                Box(
                    modifier = Modifier
                        .width(236.dp)
                        .height(132.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .then(reqModifier)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141418))
                        .border(
                            width = if (isFocused) 2.dp else 1.dp,
                            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .onFocusChanged {
                            isFocused = it.isFocused
                            if (it.isFocused) onActivateRow(index)
                        }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionUp -> upFocusRequester?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
                                    Key.DirectionDown -> downFocusRequester?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
                                    else -> false
                                }
                            } else false
                        }
                        .focusable()
                        .clickable { onCardClick(card, index) }
                        .testTag("spotlight_card_${card.id}")
                ) {
                    AsyncImage(
                        model = card.backdropUrl,
                        contentDescription = card.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.3f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.25f)
                                    )
                                )
                            )
                    )
                    FrostedPillBadge(
                        text = card.label,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun StreamingServicesRow(
    title: String,
    services: List<ServiceCardData>,
    firstItemFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    downFocusRequester: FocusRequester?,
    restoreFocusIndex: Int? = null,
    onFocusRestored: () -> Unit = {},
    onActivateRow: (Int) -> Unit,
    onServiceClick: (ServiceCardData, Int) -> Unit
) {
    val listState = rememberLazyListState()
    val serviceFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    fun requesterFor(idx: Int): FocusRequester =
        if (idx == 0) firstItemFocusRequester else serviceFocusRequesters.getOrPut(idx) { FocusRequester() }

    LaunchedEffect(restoreFocusIndex) {
        if (restoreFocusIndex != null && services.isNotEmpty()) {
            val idx = restoreFocusIndex.coerceIn(0, services.lastIndex)
            delay(100)
            runCatching {
                listState.scrollToItem(idx)
                delay(50)
                requesterFor(idx).requestFocus()
            }
            onFocusRestored()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 14.dp)
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = HOME_HORIZONTAL_MARGIN, end = HOME_HORIZONTAL_MARGIN, bottom = 12.dp)
        )

        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = HOME_HORIZONTAL_MARGIN),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(services, key = { _, s -> s.id }) { index, service ->
                var isFocused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (isFocused) 1.03f else 1f,
                    animationSpec = tween(180),
                    label = "serviceScale"
                )
                val reqModifier = Modifier.focusRequester(remember(index) { requesterFor(index) })
                Box(
                    modifier = Modifier
                        .width(236.dp)
                        .height(132.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .then(reqModifier)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0A0A0C))
                        .border(
                            width = if (isFocused) 2.dp else 1.dp,
                            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .onFocusChanged {
                            isFocused = it.isFocused
                            if (it.isFocused) onActivateRow(index)
                        }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionUp -> upFocusRequester?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
                                    Key.DirectionDown -> downFocusRequester?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
                                    else -> false
                                }
                            } else false
                        }
                        .focusable()
                        .clickable { onServiceClick(service, index) }
                        .testTag("service_card_${service.id}")
                ) {
                    ServiceBrandEmblem(
                        serviceId = service.id,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    FrostedPillBadge(
                        text = service.name,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ServiceBrandEmblem(
    serviceId: String,
    modifier: Modifier = Modifier
) {
    when (serviceId) {
        "netflix" -> {
            Box(
                modifier = modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(34.dp, 46.dp)) {
                    val w = size.width
                    val h = size.height
                    val barW = w * 0.28f
                    drawRect(color = Color(0xFFB1060F), size = Size(barW, h))
                    drawRect(
                        color = Color(0xFFB1060F),
                        topLeft = Offset(w - barW, 0f),
                        size = Size(barW, h)
                    )
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(barW, 0f)
                        lineTo(w, h)
                        lineTo(w - barW, h)
                        close()
                    }
                    drawPath(path = path, color = Color(0xFFE50914))
                }
            }
        }
        "disney_plus" -> {
            Box(
                modifier = modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF041C2C), Color(0xFF0A6C7A))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Disney+",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp
                )
            }
        }
        "apple_tv" -> {
            Box(
                modifier = modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF140708)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "tv",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        "prime_video" -> {
            Box(
                modifier = modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0073E6)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "prime",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 14.sp
                    )
                    Text(
                        text = "video",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 14.sp
                    )
                }
            }
        }
        "hbo_max" -> {
            Box(
                modifier = modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0D0D12)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "HBO",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = "max",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GenresCardsRow(
    title: String,
    genres: List<GenreCardData>,
    firstItemFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    downFocusRequester: FocusRequester?,
    restoreFocusIndex: Int? = null,
    onFocusRestored: () -> Unit = {},
    onActivateRow: (Int) -> Unit,
    onGenreClick: (GenreCardData, Int) -> Unit
) {
    val listState = rememberLazyListState()
    val genreFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    fun requesterFor(idx: Int): FocusRequester =
        if (idx == 0) firstItemFocusRequester else genreFocusRequesters.getOrPut(idx) { FocusRequester() }

    LaunchedEffect(restoreFocusIndex) {
        if (restoreFocusIndex != null && genres.isNotEmpty()) {
            val idx = restoreFocusIndex.coerceIn(0, genres.lastIndex)
            delay(200)
            runCatching {
                listState.scrollToItem(idx)
                delay(50)
                requesterFor(idx).requestFocus()
            }
            onFocusRestored()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 14.dp)
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = HOME_HORIZONTAL_MARGIN, end = HOME_HORIZONTAL_MARGIN, bottom = 12.dp)
        )

        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = HOME_HORIZONTAL_MARGIN),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(genres, key = { _, g -> g.id }) { index, genre ->
                var isFocused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (isFocused) 1.03f else 1f,
                    animationSpec = tween(180),
                    label = "genreScale"
                )
                val reqModifier = Modifier.focusRequester(remember(index) { requesterFor(index) })
                Box(
                    modifier = Modifier
                        .width(236.dp)
                        .height(132.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .then(reqModifier)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141418))
                        .border(
                            width = if (isFocused) 2.dp else 1.dp,
                            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .onFocusChanged {
                            isFocused = it.isFocused
                            if (it.isFocused) onActivateRow(index)
                        }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionUp -> upFocusRequester?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
                                    Key.DirectionDown -> downFocusRequester?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
                                    else -> false
                                }
                            } else false
                        }
                        .focusable()
                        .clickable { onGenreClick(genre, index) }
                        .testTag("genre_card_${genre.id}")
                ) {
                    AsyncImage(
                        model = genre.backdropUrl,
                        contentDescription = genre.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.28f))
                    )
                    FrostedPillBadge(
                        text = genre.name,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FrostedPillBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF141414).copy(alpha = 0.72f))
            .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun HomeDiscoveryDialog(
    request: ActiveDiscoveryRequest,
    viewModel: IPTVViewModel,
    onDismiss: () -> Unit,
    onItemClick: (PlaylistItem) -> Unit
) {
    var items by remember(request) { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    var isLoading by remember(request) { mutableStateOf(true) }

    LaunchedEffect(request) {
        isLoading = true
        items = viewModel.fetchDiscoveryCollection(request.mode, request.param, request.title)
        isLoading = false
    }

    BackHandler { onDismiss() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
                .padding(horizontal = HOME_HORIZONTAL_MARGIN, vertical = 24.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = request.title,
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
                            contentDescription = "Fechar",
                            tint = Color.White
                        )
                    }
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color(0xFFE50914))
                    }
                } else if (items.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Nenhum título encontrado nesta categoria.",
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
    }
}
