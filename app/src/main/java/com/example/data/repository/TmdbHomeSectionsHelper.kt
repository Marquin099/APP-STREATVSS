package com.example.data.repository

import android.util.Log
import com.example.data.model.PlaylistItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class ServiceHomeFilter { ALL, SERIES, MOVIES }

data class ServiceGenreOption(
    val id: String,
    val label: String,
    val movieGenreId: Int?,
    val seriesGenreId: Int?
)

data class ServiceHomeRow(
    val id: String,
    val title: String,
    val items: List<PlaylistItem>,
    val showTop10: Boolean = false
)

data class ServiceHomeSnapshot(
    val serviceName: String,
    val providerId: String,
    val heroItem: PlaylistItem? = null,
    val rows: List<ServiceHomeRow> = emptyList()
)

data class QuickTmdbMeta(
    val runtime: String? = null,
    val certification: String? = null,
    val clearLogoUrl: String? = null,
    val description: String? = null
)

data class HomeSectionsSnapshot(
    val trendingMovies: List<PlaylistItem> = emptyList(),
    val trendingSeries: List<PlaylistItem> = emptyList(),
    val trendingAnimes: List<PlaylistItem> = emptyList(),
    val recentlyAdded: List<PlaylistItem> = emptyList(),
    val weeklyPopularMovies: List<PlaylistItem> = emptyList(),
    val kdramas: List<PlaylistItem> = emptyList(),
    val upcomingMovies: List<PlaylistItem> = emptyList()
)

class TmdbHomeSectionsHelper(
    private val client: OkHttpClient,
    private val apiKeyProvider: () -> String,
    private val logoFinder: (mediaType: String, tmdbId: Int, apiKey: String) -> String?
) {
    val trailerKeyCache = ConcurrentHashMap<String, String>()
    val quickMetaCache = ConcurrentHashMap<String, QuickTmdbMeta>()

    private val movieGenresPt = mapOf(
        28 to "Ação",
        12 to "Aventura",
        16 to "Animação",
        35 to "Comédia",
        80 to "Crime",
        99 to "Documentário",
        18 to "Drama",
        10751 to "Família",
        14 to "Fantasia",
        36 to "História",
        27 to "Terror",
        10402 to "Música",
        9648 to "Mistério",
        10749 to "Romance",
        878 to "Ficção Científica",
        10770 to "Cinema TV",
        53 to "Suspense",
        10752 to "Guerra",
        37 to "Faroeste"
    )

    private val tvGenresPt = mapOf(
        10759 to "Ação e Aventura",
        16 to "Animação",
        35 to "Comédia",
        80 to "Crime",
        99 to "Documentário",
        18 to "Drama",
        10751 to "Família",
        10762 to "Infantil",
        9648 to "Mistério",
        10763 to "Notícias",
        10764 to "Reality",
        10765 to "Ficção Científica e Fantasia",
        10766 to "Novela",
        10767 to "Talk Show",
        10768 to "Guerra e Política",
        37 to "Faroeste"
    )

    fun mapGenreIds(arr: JSONArray?, isMovie: Boolean): String {
        if (arr == null || arr.length() == 0) return if (isMovie) "Filme" else "Série"
        val map = if (isMovie) movieGenresPt else tvGenresPt
        val names = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optInt(i, -1)
            val label = map[id] ?: movieGenresPt[id] ?: tvGenresPt[id]
            if (label != null && label !in names) {
                names.add(label)
                if (names.size >= 1) break
            }
        }
        return if (names.isNotEmpty()) names.joinToString(" / ") else if (isMovie) "Filme" else "Série"
    }

    private fun formatRuntimeMinutes(minutes: Int): String? {
        if (minutes <= 0) return null
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    private fun parseTmdbList(
        url: String,
        isMovie: Boolean,
        groupName: String,
        idSalt: Int,
        limit: Int = 18
    ): List<PlaylistItem> {
        val list = mutableListOf<PlaylistItem>()
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w("TmdbHomeSections", "HTTP ${response.code} for $url")
                    return emptyList()
                }
                val body = response.body?.string().orEmpty()
                val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
                val count = minOf(results.length(), limit)
                for (i in 0 until count) {
                    val obj = results.optJSONObject(i) ?: continue
                    val tmdbId = obj.optInt("id", 0)
                    if (tmdbId <= 0) continue

                    val itemIsMovie = when (obj.optString("media_type", "")) {
                        "movie" -> true
                        "tv" -> false
                        else -> isMovie
                    }

                    val title = if (itemIsMovie) {
                        obj.optString("title", obj.optString("original_title", ""))
                    } else {
                        obj.optString("name", obj.optString("original_name", ""))
                    }.trim()
                    if (title.isBlank()) continue

                    val posterPath = obj.optString("poster_path", "")
                    val backdropPath = obj.optString("backdrop_path", "")
                    if (posterPath.isBlank() && backdropPath.isBlank()) continue

                    val posterUrl = if (posterPath.isNotBlank()) "https://image.tmdb.org/t/p/w500/${posterPath.trimStart('/')}" else ""
                    val backdropUrl = if (backdropPath.isNotBlank()) "https://image.tmdb.org/t/p/w1280/${backdropPath.trimStart('/')}" else posterUrl
                    val overview = obj.optString("overview", "").trim()
                    val vote = obj.optDouble("vote_average", 0.0)
                    val date = if (itemIsMovie) obj.optString("release_date", "") else obj.optString("first_air_date", "")
                    val yearVal = if (date.length >= 4) date.substring(0, 4) else ""
                    val genreText = mapGenreIds(obj.optJSONArray("genre_ids"), itemIsMovie)

                    // Deterministic positive unique id per section item (never collides with Room IDs or across rows)
                    val uniqueId = idSalt + (tmdbId % 900_000)

                    list.add(
                        PlaylistItem(
                            id = uniqueId,
                            title = title,
                            url = "http://streatv.elementfx.com/get.php",
                            logoUrl = posterUrl,
                            groupName = groupName,
                            type = if (itemIsMovie) "movie" else "series",
                            backdropUrl = backdropUrl,
                            posterUrl = posterUrl,
                            description = overview.ifBlank { null },
                            year = yearVal.ifBlank { null },
                            genre = genreText,
                            rating = if (vote > 0.0) String.format(Locale.US, "%.1f", vote) else null,
                            tmdbId = tmdbId.toString(),
                            metadataLoaded = true,
                            lastMetadataUpdate = System.currentTimeMillis()
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("TmdbHomeSections", "Error parsing TMDB list for $groupName", e)
        }
        return list
    }

    suspend fun fetchAllSectionsFast(): HomeSectionsSnapshot = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()
        coroutineScope {
            val dMovies = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/trending/movie/day?api_key=$key&language=pt-BR",
                    isMovie = true,
                    groupName = "Filmes em alta",
                    idSalt = 510_000_000
                )
            }
            val dSeries = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/trending/tv/day?api_key=$key&language=pt-BR",
                    isMovie = false,
                    groupName = "Séries em alta",
                    idSalt = 520_000_000
                )
            }
            val dAnimes = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/discover/tv?api_key=$key&with_genres=16&with_original_language=ja&sort_by=popularity.desc&language=pt-BR",
                    isMovie = false,
                    groupName = "Animes em alta",
                    idSalt = 530_000_000
                )
            }
            val dRecent = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/movie/now_playing?api_key=$key&language=pt-BR&region=BR",
                    isMovie = true,
                    groupName = "Adicionados recentemente",
                    idSalt = 540_000_000
                )
            }
            val dWeekly = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/trending/movie/week?api_key=$key&language=pt-BR",
                    isMovie = true,
                    groupName = "Filmes mais vistos da semana",
                    idSalt = 550_000_000
                )
            }
            val dKdramas = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/discover/tv?api_key=$key&with_original_language=ko&sort_by=popularity.desc&language=pt-BR",
                    isMovie = false,
                    groupName = "Novos Doramas / K-Dramas",
                    idSalt = 560_000_000
                )
            }
            val dUpcoming = async {
                parseTmdbList(
                    url = "https://api.themoviedb.org/3/movie/upcoming?api_key=$key&language=pt-BR&region=BR",
                    isMovie = true,
                    groupName = "Em breve",
                    idSalt = 570_000_000
                )
            }

            HomeSectionsSnapshot(
                trendingMovies = dMovies.await(),
                trendingSeries = dSeries.await(),
                trendingAnimes = dAnimes.await(),
                recentlyAdded = dRecent.await(),
                weeklyPopularMovies = dWeekly.await(),
                kdramas = dKdramas.await(),
                upcomingMovies = dUpcoming.await()
            )
        }
    }

    fun getCachedQuickMeta(item: PlaylistItem): QuickTmdbMeta? {
        val tmdbId = item.tmdbId?.toIntOrNull() ?: return null
        val isSeries = item.type == "series"
        val mediaType = if (isSeries) "tv" else "movie"
        return quickMetaCache["${mediaType}_$tmdbId"]
    }

    fun cacheQuickMetaLogo(mediaType: String, tmdbId: Int, logoUrl: String?, description: String? = null) {
        if (tmdbId <= 0 || logoUrl.isNullOrBlank()) return
        val cacheKey = "${mediaType}_$tmdbId"
        val existing = quickMetaCache[cacheKey]
        quickMetaCache[cacheKey] = QuickTmdbMeta(
            runtime = existing?.runtime,
            certification = existing?.certification,
            clearLogoUrl = logoUrl,
            description = existing?.description ?: description
        )
    }

    suspend fun enrichItemsWithLogos(items: List<PlaylistItem>, maxItems: Int = 12): List<PlaylistItem> =
        withContext(Dispatchers.IO) {
            val key = apiKeyProvider()
            if (items.isEmpty()) return@withContext items
            coroutineScope {
                items.mapIndexed { idx, item ->
                    async {
                        val tmdbId = item.tmdbId?.toIntOrNull()
                        if (idx < maxItems && tmdbId != null && tmdbId > 0 && item.titleLogoUrl.isNullOrBlank()) {
                            val mediaType = if (item.type == "series") "tv" else "movie"
                            val cached = quickMetaCache["${mediaType}_$tmdbId"]?.clearLogoUrl
                            val logoUrl = cached ?: try {
                                logoFinder(mediaType, tmdbId, key)
                            } catch (e: Exception) {
                                null
                            }
                            if (!logoUrl.isNullOrBlank()) {
                                cacheQuickMetaLogo(mediaType, tmdbId, logoUrl, item.description)
                                item.copy(titleLogoUrl = logoUrl, clearLogoUrl = logoUrl)
                            } else item
                        } else item
                    }
                }.awaitAll()
            }
        }

    suspend fun fetchQuickMeta(item: PlaylistItem): QuickTmdbMeta? = withContext(Dispatchers.IO) {
        val tmdbId = item.tmdbId?.toIntOrNull() ?: return@withContext null
        val isSeries = item.type == "series"
        val mediaType = if (isSeries) "tv" else "movie"
        val cacheKey = "${mediaType}_$tmdbId"
        quickMetaCache[cacheKey]?.let { existing ->
            if (!existing.clearLogoUrl.isNullOrBlank()) return@withContext existing
        }

        val key = apiKeyProvider()
        val append = if (isSeries) "content_ratings" else "release_dates"
        val url = "https://api.themoviedb.org/3/$mediaType/$tmdbId?api_key=$key&language=pt-BR&append_to_response=$append"

        try {
            var runtimeStr: String? = null
            var certStr: String? = null
            var overviewStr: String? = null

            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    val json = JSONObject(body)
                    overviewStr = json.optString("overview", "").trim().takeIf { it.isNotBlank() }

                    if (isSeries) {
                        val epRunTime = json.optJSONArray("episode_run_time")
                        val mins = if (epRunTime != null && epRunTime.length() > 0) epRunTime.optInt(0, 0) else 0
                        runtimeStr = formatRuntimeMinutes(if (mins > 0) mins else 45)

                        val ratings = json.optJSONObject("content_ratings")?.optJSONArray("results")
                        if (ratings != null) {
                            var brRating: String? = null
                            var usRating: String? = null
                            for (i in 0 until ratings.length()) {
                                val r = ratings.optJSONObject(i) ?: continue
                                val iso = r.optString("iso_3166_1", "")
                                val valStr = r.optString("rating", "").trim()
                                if (iso == "BR" && valStr.isNotBlank()) brRating = "BR • $valStr"
                                if (iso == "US" && valStr.isNotBlank()) usRating = "US • $valStr"
                            }
                            certStr = usRating ?: brRating
                        }
                    } else {
                        val mins = json.optInt("runtime", 0)
                        runtimeStr = formatRuntimeMinutes(mins)

                        val releases = json.optJSONObject("release_dates")?.optJSONArray("results")
                        if (releases != null) {
                            var brCert: String? = null
                            var usCert: String? = null
                            for (i in 0 until releases.length()) {
                                val r = releases.optJSONObject(i) ?: continue
                                val iso = r.optString("iso_3166_1", "")
                                val relList = r.optJSONArray("release_dates") ?: continue
                                for (j in 0 until relList.length()) {
                                    val c = relList.optJSONObject(j)?.optString("certification", "")?.trim()
                                    if (!c.isNullOrBlank()) {
                                        if (iso == "BR" && brCert == null) brCert = "BR • $c"
                                        if (iso == "US" && usCert == null) usCert = "US • $c"
                                    }
                                }
                            }
                            certStr = usCert ?: brCert
                        }
                    }
                }
            }

            val logoUrl = if (item.titleLogoUrl.isNullOrBlank() && item.clearLogoUrl.isNullOrBlank()) {
                try {
                    logoFinder(mediaType, tmdbId, key)
                } catch (e: Exception) {
                    null
                }
            } else {
                item.clearLogoUrl ?: item.titleLogoUrl
            }

            val meta = QuickTmdbMeta(
                runtime = runtimeStr,
                certification = certStr,
                clearLogoUrl = logoUrl,
                description = overviewStr
            )
            quickMetaCache[cacheKey] = meta
            return@withContext meta
        } catch (e: Exception) {
            Log.w("TmdbHomeSections", "Failed quick meta for $mediaType/$tmdbId: ${e.message}")
            return@withContext null
        }
    }

    suspend fun fetchDiscoveryCollection(mode: String, param: String, title: String): List<PlaylistItem> =
        withContext(Dispatchers.IO) {
            val key = apiKeyProvider()
            when (mode) {
                "highlight" -> when (param) {
                    "audience_favourites" -> parseTmdbList(
                        "https://api.themoviedb.org/3/discover/movie?api_key=$key&language=pt-BR&sort_by=vote_average.desc&vote_count.gte=5000",
                        isMovie = true,
                        groupName = title,
                        idSalt = 581_000_000,
                        limit = 20
                    )
                    "acclaimed_series" -> parseTmdbList(
                        "https://api.themoviedb.org/3/discover/tv?api_key=$key&language=pt-BR&sort_by=vote_average.desc&vote_count.gte=1500",
                        isMovie = false,
                        groupName = title,
                        idSalt = 582_000_000,
                        limit = 20
                    )
                    "under_two_hours" -> parseTmdbList(
                        "https://api.themoviedb.org/3/discover/movie?api_key=$key&language=pt-BR&with_runtime.lte=119&sort_by=popularity.desc&vote_count.gte=500",
                        isMovie = true,
                        groupName = title,
                        idSalt = 583_000_000,
                        limit = 20
                    )
                    "japanese_animation" -> parseTmdbList(
                        "https://api.themoviedb.org/3/discover/tv?api_key=$key&language=pt-BR&with_genres=16&with_original_language=ja&sort_by=vote_average.desc&vote_count.gte=300",
                        isMovie = false,
                        groupName = title,
                        idSalt = 584_000_000,
                        limit = 20
                    )
                    else -> emptyList()
                }
                "provider" -> coroutineScope {
                    val m = async {
                        parseTmdbList(
                            "https://api.themoviedb.org/3/discover/movie?api_key=$key&language=pt-BR&with_watch_providers=$param&watch_region=BR&sort_by=popularity.desc",
                            isMovie = true,
                            groupName = title,
                            idSalt = 585_000_000,
                            limit = 12
                        )
                    }
                    val s = async {
                        parseTmdbList(
                            "https://api.themoviedb.org/3/discover/tv?api_key=$key&language=pt-BR&with_watch_providers=$param&watch_region=BR&sort_by=popularity.desc",
                            isMovie = false,
                            groupName = title,
                            idSalt = 586_000_000,
                            limit = 12
                        )
                    }
                    val movies = m.await()
                    val series = s.await()
                    val combined = mutableListOf<PlaylistItem>()
                    val maxLen = maxOf(movies.size, series.size)
                    for (i in 0 until maxLen) {
                        if (i < movies.size) combined.add(movies[i])
                        if (i < series.size) combined.add(series[i])
                    }
                    combined
                }
                "genre" -> coroutineScope {
                    val m = async {
                        parseTmdbList(
                            "https://api.themoviedb.org/3/discover/movie?api_key=$key&language=pt-BR&with_genres=$param&sort_by=popularity.desc",
                            isMovie = true,
                            groupName = title,
                            idSalt = 587_000_000,
                            limit = 12
                        )
                    }
                    val s = async {
                        parseTmdbList(
                            "https://api.themoviedb.org/3/discover/tv?api_key=$key&language=pt-BR&with_genres=$param&sort_by=popularity.desc",
                            isMovie = false,
                            groupName = title,
                            idSalt = 588_000_000,
                            limit = 12
                        )
                    }
                    val movies = m.await()
                    val series = s.await()
                    val combined = mutableListOf<PlaylistItem>()
                    val maxLen = maxOf(movies.size, series.size)
                    for (i in 0 until maxLen) {
                        if (i < movies.size) combined.add(movies[i])
                        if (i < series.size) combined.add(series[i])
                    }
                    combined
                }
                else -> emptyList()
            }
        }

    val serviceGenreOptions: List<ServiceGenreOption> = listOf(
        ServiceGenreOption("action", "Ação e Aventura", 28, 10759),
        ServiceGenreOption("comedy", "Comédia", 35, 35),
        ServiceGenreOption("crime", "Crime", 80, 80),
        ServiceGenreOption("drama", "Drama", 18, 18),
        ServiceGenreOption("scifi", "Ficção Científica", 878, 10765),
        ServiceGenreOption("animation", "Animação", 16, 16),
        ServiceGenreOption("horror", "Terror", 27, null),
        ServiceGenreOption("romance", "Romance", 10749, null)
    )

    private val originalsNetworksByProvider = mapOf(
        "8" to "213",       // Netflix
        "337" to "2739",    // Disney+
        "350" to "2552",    // Apple TV+
        "119" to "1024",    // Prime Video (BR/global)
        "9" to "1024",      // Prime Video (US)
        "1899" to "3186|49" // HBO Max
    )

    private fun interleaveLists(a: List<PlaylistItem>, b: List<PlaylistItem>, limit: Int = 20): List<PlaylistItem> {
        val out = mutableListOf<PlaylistItem>()
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            if (i < a.size) out.add(a[i])
            if (i < b.size) out.add(b[i])
            if (out.size >= limit) break
        }
        return out.distinctBy { "${it.type}_${it.tmdbId ?: it.title}" }.take(limit)
    }

    private fun discoverServiceWithFallback(
        key: String,
        endpoint: String,
        isMovie: Boolean,
        providerId: String,
        extraParams: String,
        groupName: String,
        idSalt: Int,
        limit: Int = 18
    ): List<PlaylistItem> {
        val brUrl = "https://api.themoviedb.org/3/discover/$endpoint?api_key=$key&language=pt-BR&with_watch_providers=$providerId&watch_region=BR&$extraParams"
        val brItems = parseTmdbList(brUrl, isMovie = isMovie, groupName = groupName, idSalt = idSalt, limit = limit)
        if (brItems.size >= 4) return brItems
        val usUrl = "https://api.themoviedb.org/3/discover/$endpoint?api_key=$key&language=pt-BR&with_watch_providers=$providerId&watch_region=US&$extraParams"
        val usItems = parseTmdbList(usUrl, isMovie = isMovie, groupName = groupName, idSalt = idSalt + 1000, limit = limit)
        return (brItems + usItems).distinctBy { "${it.type}_${it.tmdbId ?: it.title}" }.take(limit)
    }

    suspend fun fetchServiceHomeSections(
        providerId: String,
        serviceName: String,
        filter: ServiceHomeFilter = ServiceHomeFilter.ALL
    ): ServiceHomeSnapshot = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val todayStr = df.format(cal.time)
        cal.add(Calendar.YEAR, -3)
        val popularSinceStr = df.format(cal.time)
        val calGenre = Calendar.getInstance().apply { add(Calendar.YEAR, -5) }
        val genreSinceStr = df.format(calGenre.time)

        val effectiveProvider = if (providerId == "119") "119|9" else providerId
        val networks = originalsNetworksByProvider[providerId]
        val baseSalt = 590_000_000 + (providerId.toIntOrNull()?.rem(500) ?: 100) * 10000

        coroutineScope {
            val top10SeriesDef = async {
                if (filter == ServiceHomeFilter.MOVIES) emptyList() else
                    discoverServiceWithFallback(
                        key = key, endpoint = "tv", isMovie = false, providerId = effectiveProvider,
                        extraParams = "sort_by=popularity.desc&first_air_date.gte=$popularSinceStr&first_air_date.lte=$todayStr&vote_count.gte=20",
                        groupName = "Top 10 séries em $serviceName", idSalt = baseSalt + 100, limit = 10
                    )
            }
            val top10MoviesDef = async {
                if (filter == ServiceHomeFilter.SERIES) emptyList() else
                    discoverServiceWithFallback(
                        key = key, endpoint = "movie", isMovie = true, providerId = effectiveProvider,
                        extraParams = "sort_by=popularity.desc&primary_release_date.gte=$popularSinceStr&primary_release_date.lte=$todayStr&vote_count.gte=20",
                        groupName = "Top 10 filmes em $serviceName", idSalt = baseSalt + 200, limit = 10
                    )
            }
            val newMoviesDef = async {
                if (filter == ServiceHomeFilter.SERIES) emptyList() else
                    discoverServiceWithFallback(
                        key = key, endpoint = "movie", isMovie = true, providerId = effectiveProvider,
                        extraParams = "sort_by=primary_release_date.desc&primary_release_date.lte=$todayStr&vote_count.gte=15",
                        groupName = "Novidades em $serviceName", idSalt = baseSalt + 300, limit = 12
                    )
            }
            val newSeriesDef = async {
                if (filter == ServiceHomeFilter.MOVIES) emptyList() else
                    discoverServiceWithFallback(
                        key = key, endpoint = "tv", isMovie = false, providerId = effectiveProvider,
                        extraParams = "sort_by=first_air_date.desc&first_air_date.lte=$todayStr&vote_count.gte=15",
                        groupName = "Novidades em $serviceName", idSalt = baseSalt + 400, limit = 12
                    )
            }
            val originalsDef = async {
                if (filter == ServiceHomeFilter.MOVIES || networks.isNullOrBlank()) emptyList() else
                    parseTmdbList(
                        url = "https://api.themoviedb.org/3/discover/tv?api_key=$key&language=pt-BR&with_networks=$networks&sort_by=popularity.desc&first_air_date.gte=$genreSinceStr&first_air_date.lte=$todayStr&vote_count.gte=20",
                        isMovie = false, groupName = "Originais $serviceName", idSalt = baseSalt + 500, limit = 20
                    )
            }
            val topRatedSeriesDef = async {
                if (filter == ServiceHomeFilter.MOVIES) emptyList() else
                    discoverServiceWithFallback(
                        key = key, endpoint = "tv", isMovie = false, providerId = effectiveProvider,
                        extraParams = "sort_by=vote_average.desc&vote_count.gte=250",
                        groupName = "Séries mais bem avaliadas", idSalt = baseSalt + 600, limit = 20
                    )
            }
            val topRatedMoviesDef = async {
                if (filter == ServiceHomeFilter.SERIES) emptyList() else
                    discoverServiceWithFallback(
                        key = key, endpoint = "movie", isMovie = true, providerId = effectiveProvider,
                        extraParams = "sort_by=vote_average.desc&vote_count.gte=400",
                        groupName = "Filmes mais bem avaliados", idSalt = baseSalt + 700, limit = 20
                    )
            }
            val genreDefs = serviceGenreOptions.take(6).mapIndexed { idx, genre ->
                async {
                    val m = if (filter != ServiceHomeFilter.SERIES && genre.movieGenreId != null) {
                        discoverServiceWithFallback(
                            key = key, endpoint = "movie", isMovie = true, providerId = effectiveProvider,
                            extraParams = "sort_by=popularity.desc&with_genres=${genre.movieGenreId}&primary_release_date.gte=$genreSinceStr&vote_count.gte=20",
                            groupName = genre.label, idSalt = baseSalt + 800 + idx * 50, limit = 12
                        )
                    } else emptyList()
                    val s = if (filter != ServiceHomeFilter.MOVIES && genre.seriesGenreId != null) {
                        discoverServiceWithFallback(
                            key = key, endpoint = "tv", isMovie = false, providerId = effectiveProvider,
                            extraParams = "sort_by=popularity.desc&with_genres=${genre.seriesGenreId}&first_air_date.gte=$genreSinceStr&vote_count.gte=20",
                            groupName = genre.label, idSalt = baseSalt + 825 + idx * 50, limit = 12
                        )
                    } else emptyList()
                    val combined = when (filter) {
                        ServiceHomeFilter.MOVIES -> m
                        ServiceHomeFilter.SERIES -> s
                        ServiceHomeFilter.ALL -> interleaveLists(s, m, 20)
                    }
                    ServiceHomeRow(
                        id = "service_genre_${genre.id}",
                        title = genre.label,
                        items = combined,
                        showTop10 = false
                    )
                }
            }

            val top10Series = top10SeriesDef.await()
            val top10Movies = top10MoviesDef.await()
            val newItems = when (filter) {
                ServiceHomeFilter.MOVIES -> newMoviesDef.await()
                ServiceHomeFilter.SERIES -> newSeriesDef.await()
                ServiceHomeFilter.ALL -> interleaveLists(newMoviesDef.await(), newSeriesDef.await(), 20)
            }
            val originals = originalsDef.await()
            val topRatedSeries = topRatedSeriesDef.await()
            val topRatedMovies = topRatedMoviesDef.await()
            val genreRows = genreDefs.awaitAll().filter { it.items.isNotEmpty() }

            val rows = buildList {
                if (top10Series.isNotEmpty()) {
                    add(ServiceHomeRow("service_top10_series", "Top 10 séries em $serviceName", top10Series, showTop10 = true))
                }
                if (top10Movies.isNotEmpty()) {
                    add(ServiceHomeRow("service_top10_movies", "Top 10 filmes em $serviceName", top10Movies, showTop10 = true))
                }
                if (newItems.isNotEmpty()) {
                    add(ServiceHomeRow("service_new", "Novidades em $serviceName", newItems, showTop10 = false))
                }
                if (originals.isNotEmpty()) {
                    add(ServiceHomeRow("service_originals", "Originais $serviceName", originals, showTop10 = false))
                }
                if (topRatedSeries.isNotEmpty()) {
                    add(ServiceHomeRow("service_top_rated_series", "Séries mais bem avaliadas", topRatedSeries, showTop10 = false))
                }
                if (topRatedMovies.isNotEmpty()) {
                    add(ServiceHomeRow("service_top_rated_movies", "Filmes mais bem avaliados", topRatedMovies, showTop10 = false))
                }
                addAll(genreRows)
            }

            val heroCandidate = rows.firstNotNullOfOrNull { row ->
                row.items.firstOrNull { !it.backdropUrl.isNullOrBlank() }
            }
            val enrichedRows = rows.mapIndexed { idx, row ->
                async {
                    if (idx < 3) {
                        row.copy(items = enrichItemsWithLogos(row.items, row.items.size))
                    } else {
                        row
                    }
                }
            }.awaitAll()

            val enrichedHero = heroCandidate?.let { hero ->
                enrichItemsWithLogos(listOf(hero), 1).firstOrNull() ?: hero
            }

            ServiceHomeSnapshot(
                serviceName = serviceName,
                providerId = providerId,
                heroItem = enrichedHero,
                rows = enrichedRows
            )
        }
    }

    suspend fun fetchServiceFilteredGrid(
        providerId: String,
        mediaType: String,
        genreId: String? = null
    ): List<PlaylistItem> = withContext(Dispatchers.IO) {
        val key = apiKeyProvider()
        val effectiveProvider = if (providerId == "119") "119|9" else providerId
        val genreParam = genreId?.let { "&with_genres=$it" }.orEmpty()
        coroutineScope {
            val moviesDef = if (mediaType == "series") null else async {
                discoverServiceWithFallback(
                    key = key, endpoint = "movie", isMovie = true, providerId = effectiveProvider,
                    extraParams = "sort_by=popularity.desc&vote_count.gte=15$genreParam",
                    groupName = "Filmes", idSalt = 595_000_000, limit = 24
                )
            }
            val seriesDef = if (mediaType == "movie") null else async {
                discoverServiceWithFallback(
                    key = key, endpoint = "tv", isMovie = false, providerId = effectiveProvider,
                    extraParams = "sort_by=popularity.desc&vote_count.gte=15$genreParam",
                    groupName = "Séries", idSalt = 596_000_000, limit = 24
                )
            }
            val m = moviesDef?.await().orEmpty()
            val s = seriesDef?.await().orEmpty()
            when (mediaType) {
                "movie" -> m
                "series" -> s
                else -> interleaveLists(m, s, 40)
            }
        }
    }
}
