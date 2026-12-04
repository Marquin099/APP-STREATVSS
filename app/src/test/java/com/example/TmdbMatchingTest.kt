package com.example

import com.example.data.repository.IPTVRepository
import com.example.data.util.cleanSeriesName
import com.example.data.util.groupSeriesList
import com.example.ui.components.getEffectiveTitleLogoUrl as componentsTitleLogo
import com.example.ui.screens.getEffectiveTitleLogoUrl as screensTitleLogo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TmdbMatchingTest {

    @Test
    fun `extractTmdbIdFromJson extracts supported keys and ignores invalid values`() {
        assertEquals("550", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": "550"}""")))
        assertEquals("550", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": 550}""")))
        assertEquals("1399", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb": "1399"}""")))
        assertEquals("4242", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdbid": 4242}""")))
        assertEquals("8888", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdbId": " 8888 "}""")))
        assertEquals("9999", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"stream_tmdb": "9999"}""")))
        assertEquals("210224", IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": "https://www.themoviedb.org/tv/210224"}""")))

        // Falls through invalid primary key to valid fallback key
        assertEquals(
            "777",
            IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": "0", "tmdb": "null", "stream_tmdb": 777}"""))
        )

        // Rejects 0, negative, null, empty, and non-numeric values
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": "0"}""")))
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": 0}""")))
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": -12}""")))
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": ""}""")))
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": null}""")))
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": "null"}""")))
        assertNull(IPTVRepository.extractTmdbIdFromJson(JSONObject("""{"tmdb_id": "abc"}""")))
    }

    @Test
    fun `extractValidYear extracts real years and ignores Xtream added unix timestamps`() {
        assertEquals(2024, IPTVRepository.extractValidYear("1715000000", "Secrets (2024)"))
        assertEquals(2016, IPTVRepository.extractValidYear(null, "Secrets [2016] [4K]"))
        assertEquals(2023, IPTVRepository.extractValidYear("2023-05-12", "Secrets"))
        assertEquals(2021, IPTVRepository.extractValidYear("2021", "Secrets"))
        assertNull(IPTVRepository.extractValidYear("1715000000", "Secrets"))
        assertNull(IPTVRepository.extractValidYear(null, "Secrets"))
    }

    @Test
    fun `selectBestValidatedTmdbCandidate rejects Harry Potter for Secrets and picks exact match`() {
        val harryPotter = JSONObject(
            """
            {
              "id": 672,
              "title": "Harry Potter e a Câmara Secreta",
              "original_title": "Harry Potter and the Chamber of Secrets",
              "release_date": "2002-11-13",
              "popularity": 180.5,
              "poster_path": "/hp.jpg"
            }
            """.trimIndent()
        )
        val secretsMovie = JSONObject(
            """
            {
              "id": 999111,
              "title": "Segredos",
              "original_title": "Secrets",
              "release_date": "2024-03-01",
              "popularity": 8.2,
              "poster_path": "/secrets.jpg"
            }
            """.trimIndent()
        )

        val resultsWithExact = JSONArray().apply {
            put(harryPotter)
            put(secretsMovie)
        }
        val selected = IPTVRepository.selectBestValidatedTmdbCandidate(
            results = resultsWithExact,
            searchTitles = listOf("Secrets"),
            expectedYear = null,
            isSeries = false
        )
        assertEquals(999111, selected?.optInt("id"))

        // If only unrelated popular titles exist, must return null instead of overwriting with wrong movie
        val resultsOnlyUnrelated = JSONArray().apply {
            put(harryPotter)
            put(
                JSONObject(
                    """
                    {
                      "id": 123456,
                      "title": "Segredos Sombrios",
                      "original_title": "Dirty Little Secrets",
                      "release_date": "2022-01-01",
                      "popularity": 25.0
                    }
                    """.trimIndent()
                )
            )
        }
        val noneSelected = IPTVRepository.selectBestValidatedTmdbCandidate(
            results = resultsOnlyUnrelated,
            searchTitles = listOf("Secrets"),
            expectedYear = null,
            isSeries = false
        )
        assertNull(noneSelected)
    }

    @Test
    fun `selectBestValidatedTmdbCandidate enforces release year and sequel numbers`() {
        val wrongYearSecrets = JSONObject(
            """
            {
              "id": 1001,
              "title": "Secrets",
              "original_title": "Secrets",
              "release_date": "1992-05-10",
              "popularity": 40.0
            }
            """.trimIndent()
        )
        val rightYearSecrets = JSONObject(
            """
            {
              "id": 1002,
              "title": "Secrets",
              "original_title": "Secrets",
              "release_date": "2024-02-14",
              "popularity": 5.0
            }
            """.trimIndent()
        )

        val yearResults = JSONArray().apply {
            put(wrongYearSecrets)
            put(rightYearSecrets)
        }
        assertEquals(
            1002,
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = yearResults,
                searchTitles = listOf("Secrets"),
                expectedYear = 2024,
                isSeries = false
            )?.optInt("id")
        )

        // Sequel check: "Homem-Aranha 2" must not match "Homem-Aranha"
        val spider1 = JSONObject(
            """
            {
              "id": 557,
              "title": "Homem-Aranha",
              "original_title": "Spider-Man",
              "release_date": "2002-05-01",
              "popularity": 95.0
            }
            """.trimIndent()
        )
        val onlyFirstPart = JSONArray().apply { put(spider1) }
        assertNull(
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = onlyFirstPart,
                searchTitles = listOf("Homem-Aranha 2"),
                expectedYear = null,
                isSeries = false
            )
        )

        // Exact title match with production/announcement year drift (e.g., 2023/2024 vs 2026 release)
        // succeeds in relaxed Pass 2 while multi-decade mismatches (Secrets 1992 vs 2024) stay rejected.
        val veronikaTv = JSONObject(
            """
            {
              "id": 210224,
              "name": "Verônika com K",
              "original_name": "Verônika com K",
              "first_air_date": "2026-10-22",
              "popularity": 3.6
            }
            """.trimIndent()
        )
        val veronikaResults = JSONArray().apply { put(veronikaTv) }
        assertNull(
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = veronikaResults,
                searchTitles = listOf("Verônika com K"),
                expectedYear = 2023,
                isSeries = true,
                allowExactTitleYearSlack = false
            )
        )
        assertEquals(
            210224,
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = veronikaResults,
                searchTitles = listOf("Verônika com K"),
                expectedYear = 2023,
                isSeries = true,
                allowExactTitleYearSlack = true
            )?.optInt("id")
        )
        assertNull(
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = JSONArray().apply { put(wrongYearSecrets) },
                searchTitles = listOf("Secrets"),
                expectedYear = 2024,
                isSeries = false,
                allowExactTitleYearSlack = true
            )
        )
    }

    @Test
    fun `parseXtreamPanelInfo extracts tmdb_id and metadata from get_vod_info and get_series_info`() {
        val vodInfoJson = """
            {
              "info": {
                "tmdb_id": "1616675",
                "name": "Secrets",
                "cover_big": "https://panel.example.com/secrets.jpg",
                "backdrop_path": ["/secrets_bg.jpg"],
                "releasedate": "2026-01-15",
                "plot": "A ex-trabalhadora sexual Parni construiu uma vida tranquila para a filha.",
                "genre": "Drama,Thriller",
                "cast": "Sha Ine Febriyanti, Abimana Aryasatya",
                "rating": "7.5",
                "duration": "01:45:00"
              },
              "movie_data": {
                "stream_id": 70351,
                "name": "Secrets"
              }
            }
        """.trimIndent()

        val parsedVod = IPTVRepository.parseXtreamPanelInfo(vodInfoJson, isSeries = false)
        assertEquals("1616675", parsedVod?.tmdbId)
        assertEquals("2026-01-15", parsedVod?.year)
        assertEquals("Drama,Thriller", parsedVod?.genre)
        assertEquals("https://image.tmdb.org/t/p/w1280/secrets_bg.jpg", parsedVod?.backdrop)

        val seriesInfoJson = """
            {
              "info": {
                "name": "Doc",
                "tmdb": 255055,
                "releaseDate": "2025-01-07",
                "backdrop_path": "https://image.tmdb.org/t/p/original/doc_bg.jpg"
              }
            }
        """.trimIndent()
        val parsedSeries = IPTVRepository.parseXtreamPanelInfo(seriesInfoJson, isSeries = true)
        assertEquals("255055", parsedSeries?.tmdbId)
        assertEquals("2025-01-07", parsedSeries?.year)
        assertEquals("https://image.tmdb.org/t/p/original/doc_bg.jpg", parsedSeries?.backdrop)
    }

    @Test
    fun `extractXtreamStreamOrSeriesId and stale cache invalidation work correctly`() {
        val movieItem = com.example.data.model.PlaylistItem(
            id = 70351,
            title = "Secrets",
            url = "http://panel.example.com/movie/user/pass/70351.mp4",
            groupName = "Filmes | Netflix",
            type = "movie",
            tmdbId = "672",
            posterUrl = "https://image.tmdb.org/t/p/w500/hp.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/hp_bg.jpg",
            clearLogoUrl = "https://image.tmdb.org/t/p/w500/hp_logo.png",
            description = "Harry Potter...",
            genre = "Aventura / Fantasia",
            year = "2002",
            rating = "7.7",
            metadataLoaded = true,
            lastMetadataUpdate = 1000L
        )
        assertEquals("70351", IPTVRepository.extractXtreamStreamOrSeriesId(movieItem, isSeries = false))

        val seriesItem = com.example.data.model.PlaylistItem(
            id = 10000456,
            title = "Minha Serie",
            url = "http://panel.example.com/series/user/pass/456.mp4",
            groupName = "Séries",
            type = "series"
        )
        assertEquals("456", IPTVRepository.extractXtreamStreamOrSeriesId(seriesItem, isSeries = true))

        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = IPTVRepository(context)
        // Old cached item (lastMetadataUpdate = 1000L < validation cutoff) must be treated as incomplete so it heals automatically
        org.junit.Assert.assertFalse(repo.isMetadataComplete(movieItem))

        // Newly validated item (lastMetadataUpdate = now) must be treated as complete
        val refreshedItem = movieItem.copy(
            tmdbId = "1616675",
            lastMetadataUpdate = System.currentTimeMillis() + 1000L
        )
        org.junit.Assert.assertTrue(repo.isMetadataComplete(refreshedItem))

        // Even with a fresh timestamp, an item whose logo field contains its poster must be marked incomplete so it heals
        val posterPollutedLogoItem = refreshedItem.copy(
            clearLogoUrl = null,
            titleLogoUrl = null,
            logo = "https://image.tmdb.org/t/p/w500/hp.jpg"
        )
        org.junit.Assert.assertFalse(repo.isMetadataComplete(posterPollutedLogoItem))

        // Grouped M3U series_episode entries with stale timestamps must also be marked incomplete
        val staleEpisodeItem = movieItem.copy(
            type = "series_episode",
            groupName = "Séries | GloboPlay",
            title = "Verônika com K S01E01"
        )
        org.junit.Assert.assertFalse(repo.isMetadataComplete(staleEpisodeItem))
    }

    @Test
    fun `selectBestTmdbLogo prioritizes pt-BR, pt, en-US, and neutral logos properly`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = IPTVRepository(context)

        val ptBrAndEn = JSONArray(
            """
            [
              {"file_path": "/en_logo.png", "iso_639_1": "en", "iso_3166_1": "US", "vote_average": 5.0, "vote_count": 10, "aspect_ratio": 2.4, "width": 1200},
              {"file_path": "/ptbr_logo.png", "iso_639_1": "pt", "iso_3166_1": "BR", "vote_average": 0.0, "vote_count": 0, "aspect_ratio": 2.45, "width": 1381}
            ]
            """.trimIndent()
        )
        assertEquals("/ptbr_logo.png", repo.selectBestTmdbLogo(ptBrAndEn))

        val onlyEnAndNull = JSONArray(
            """
            [
              {"file_path": "/neutral.png", "iso_639_1": null, "iso_3166_1": null, "vote_average": 3.0, "vote_count": 1, "aspect_ratio": 2.5, "width": 800},
              {"file_path": "/en_us.png", "iso_639_1": "en", "iso_3166_1": "US", "vote_average": 2.0, "vote_count": 1, "aspect_ratio": 2.5, "width": 900}
            ]
            """.trimIndent()
        )
        assertEquals("/en_us.png", repo.selectBestTmdbLogo(onlyEnAndNull))

        val onlyNeutral = JSONArray(
            """
            [
              {"file_path": "/neutral_only.png", "iso_639_1": null, "iso_3166_1": null, "vote_average": 0.0, "vote_count": 0, "aspect_ratio": 2.0, "width": 600}
            ]
            """.trimIndent()
        )
        assertEquals("/neutral_only.png", repo.selectBestTmdbLogo(onlyNeutral))
    }

    @Test
    fun `getEffectiveTitleLogoUrl never returns vertical poster or backdrop`() {
        val posterUrl = "https://panel.example.com/posters/veronika.jpg"
        val backdropUrl = "https://image.tmdb.org/t/p/w1280/veronika_bg.jpg"
        val itemWithPosterAsLogo = com.example.data.model.PlaylistItem(
            id = 10001234,
            title = "Verônika com K",
            url = "http://panel.example.com/series/user/pass/1234.mp4",
            posterUrl = posterUrl,
            logoUrl = posterUrl,
            backdropUrl = backdropUrl,
            clearLogoUrl = null,
            titleLogoUrl = null,
            logo = posterUrl,
            groupName = "Séries | Globoplay",
            type = "series"
        )

        assertNull(itemWithPosterAsLogo.componentsTitleLogo())
        assertNull(itemWithPosterAsLogo.screensTitleLogo())

        val itemWithRealClearLogo = itemWithPosterAsLogo.copy(
            clearLogoUrl = "https://image.tmdb.org/t/p/w500/veronika_logo.png",
            titleLogoUrl = "https://image.tmdb.org/t/p/w500/veronika_logo.png",
            logo = "https://image.tmdb.org/t/p/w500/veronika_logo.png"
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/veronika_logo.png",
            itemWithRealClearLogo.componentsTitleLogo()
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/veronika_logo.png",
            itemWithRealClearLogo.screensTitleLogo()
        )
    }

    @Test
    fun `Emergencia 53 preserves trailing number and rejects Emergencia Radioativa`() {
        val emergencia53Series = com.example.data.model.PlaylistItem(
            id = 10099999,
            title = "Emergência 53",
            cleanTitle = "Emergência", // stale poisoned cleanTitle from legacy cleaner
            url = "http://panel.example.com/series/user/pass/99999.mp4",
            groupName = "Séries | GloboPlay",
            type = "series"
        )
        assertEquals("Emergência 53", emergencia53Series.cleanSeriesName())

        val grouped = groupSeriesList(listOf(emergencia53Series))
        assertEquals(1, grouped.size)
        assertEquals("Emergência 53", grouped.first().title)
        assertEquals("Emergência 53", grouped.first().cleanTitle)

        // Episode entry should strip S01E01 while keeping "53"
        val episodeItem = emergencia53Series.copy(
            title = "Emergência 53 S01E02",
            type = "series_episode"
        )
        assertEquals("Emergência 53", episodeItem.cleanSeriesName())

        // TMDB candidate validation must reject "Emergência Radioativa" (Netflix 2026) for "Emergência 53"
        val emergenciaRadioativa = JSONObject(
            """
            {
              "id": 999888,
              "name": "Emergência Radioativa",
              "original_name": "Emergência Radioativa",
              "first_air_date": "2026-01-01",
              "origin_country": ["BR"],
              "original_language": "pt",
              "popularity": 85.0
            }
            """.trimIndent()
        )
        val emergencia53Tmdb = JSONObject(
            """
            {
              "id": 777666,
              "name": "Emergência 53",
              "original_name": "Emergência 53",
              "first_air_date": "2026-05-01",
              "origin_country": ["BR"],
              "original_language": "pt",
              "popularity": 12.0
            }
            """.trimIndent()
        )

        val onlyWrongCandidate = JSONArray().apply { put(emergenciaRadioativa) }
        assertNull(
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = onlyWrongCandidate,
                searchTitles = listOf("Emergência 53"),
                expectedYear = null,
                isSeries = true,
                groupNameHint = "Séries | GloboPlay"
            )
        )

        val bothCandidates = JSONArray().apply {
            put(emergenciaRadioativa)
            put(emergencia53Tmdb)
        }
        assertEquals(
            777666,
            IPTVRepository.selectBestValidatedTmdbCandidate(
                results = bothCandidates,
                searchTitles = listOf("Emergência 53"),
                expectedYear = null,
                isSeries = true,
                groupNameHint = "Séries | GloboPlay"
            )?.optInt("id")
        )
    }
}
