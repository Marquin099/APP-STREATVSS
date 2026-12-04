package com.example

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.AppDatabase
import com.example.data.model.PlaylistItem
import com.example.ui.screens.MainScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.IPTVViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FocusNavigationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun seedDb(app: Application) {
        val db = AppDatabase.getDatabase(app)
        runBlocking {
            db.playlistItemDao().insertItems(
                listOf(
                    PlaylistItem(
                        id = 101,
                        title = "Filme Teste 1",
                        url = "http://example.com/movie1.mp4",
                        type = "movie",
                        groupName = "Ação"
                    ),
                    PlaylistItem(
                        id = 102,
                        title = "Filme Teste 2",
                        url = "http://example.com/movie2.mp4",
                        type = "movie",
                        groupName = "Ação"
                    ),
                    PlaylistItem(
                        id = 103,
                        title = "Filme Teste 3",
                        url = "http://example.com/movie3.mp4",
                        type = "movie",
                        groupName = "Ação"
                    ),
                    PlaylistItem(
                        id = 104,
                        title = "Filme Teste 4",
                        url = "http://example.com/movie4.mp4",
                        type = "movie",
                        groupName = "Comédia"
                    ),
                    PlaylistItem(
                        id = 301,
                        title = "Serie Alpha",
                        url = "http://example.com/series1.mp4",
                        type = "series",
                        groupName = "Drama"
                    ),
                    PlaylistItem(
                        id = 302,
                        title = "Serie Beta",
                        url = "http://example.com/series2.mp4",
                        type = "series",
                        groupName = "Sci-Fi"
                    ),
                    PlaylistItem(
                        id = 201,
                        title = "Banner Teste",
                        url = "http://example.com/banner.mp4",
                        type = "movie",
                        groupName = "Tendências"
                    )
                )
            )
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun scenario1_dpadRightRightImmediateDownStaysInFilmesAndFocusesCards() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedDb(app)
        val viewModel = IPTVViewModel(app)

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalIPTVViewModel provides viewModel) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Inicio").performSemanticsAction(SemanticsActions.RequestFocus)
        composeTestRule.waitForIdle()

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
        }
        composeTestRule.waitForIdle()
        assertEquals("Filmes", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Filmes").assertIsFocused()

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        assertEquals("Filmes", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()
        composeTestRule.onNodeWithText("Filmes").assertIsNotFocused()
        composeTestRule.onNodeWithText("Filme Teste 3").assertIsFocused()

        // Navigate Right across cards (0 -> 1 -> 2, triggers page change!)
        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Filme Teste 1").assertIsFocused()
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()

        // Navigate Down to next category
        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Filme Teste 4").assertIsFocused()
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()

        // Navigate Up back to Category 0, then Up again to Filmes tab
        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionUp)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Filme Teste 3").assertIsFocused()
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionUp)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        assertEquals("Filmes", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Filmes").assertIsFocused()
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun scenario2_clickFilmesThenPressDownFocusesMovieCardAndNotInicio() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedDb(app)
        val viewModel = IPTVViewModel(app)

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalIPTVViewModel provides viewModel) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Filmes").performClick()
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        assertEquals("Filmes", viewModel.selectedTab.value)

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()

        assertEquals("Filmes", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()
        composeTestRule.onNodeWithText("Filme Teste 3").assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun scenario3_downFromCard0ToNextCategoryAndSeriesKeepsFocusInTab() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedDb(app)
        val viewModel = IPTVViewModel(app)

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalIPTVViewModel provides viewModel) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Inicio").performSemanticsAction(SemanticsActions.RequestFocus)
        composeTestRule.waitForIdle()

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionRight)
        }
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()

        // Down from Filmes tab to Card 0 in Category 0
        composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Filme Teste 3").assertIsFocused()

        // Down from Card 0 in Category 0 to Category 1 Card 0!
        composeTestRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()
        assertEquals("Filmes", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()
        composeTestRule.onNodeWithText("Filme Teste 4").assertIsFocused()

        // Up to Category 0, Up to Filmes tab, Right to Series, Down into Series
        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionUp)
            pressKey(Key.DirectionUp)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Filmes").assertIsFocused()

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionRight)
        }
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.waitForIdle()
        assertEquals("Series", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Series").assertIsFocused()

        composeTestRule.onRoot().performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()
        assertEquals("Series", viewModel.selectedTab.value)
        composeTestRule.onNodeWithText("Inicio").assertIsNotFocused()
        composeTestRule.onNodeWithText("Serie Alpha").assertIsFocused()
    }
}
