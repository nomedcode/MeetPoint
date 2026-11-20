package com.example.meetpoint

import android.view.View
import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.SearchResult
import com.example.meetpoint.engine.search.TravelMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MeetupFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun addsFriendsAndShowsEstimatedEtas() {
        val source = FakeData()
        var directions: PointE6? = null
        var mapMounts = 0
        var mapAttachments = 0
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(
                    model,
                    requestLocation = model::locationDenied,
                    openDirections = { directions = it },
                    mapContent = { scene, tapMap, selectVenue ->
                        DisposableEffect(Unit) {
                            mapMounts++
                            onDispose { }
                        }
                        // Centered so the screen's own map controls (the back button) never cover a fake pin.
                        Column(
                            Modifier.fillMaxSize().testTag("test-map"),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AndroidView(
                                factory = { context ->
                                    object : View(context) {
                                        override fun onAttachedToWindow() {
                                            super.onAttachedToWindow()
                                            mapAttachments++
                                        }
                                    }
                                },
                                modifier = Modifier.size(1.dp),
                            )
                            if (scene.venues.isEmpty()) {
                                TextButton(onClick = { tapMap(source.start) }, modifier = Modifier.testTag("map-tap")) {
                                    Text("Test start")
                                }
                            } else {
                                Text(scene.venues.first().id.toString(), Modifier.testTag("map-winner"))
                                scene.venues.forEach { venue ->
                                    TextButton(
                                        onClick = { selectVenue(venue.id) },
                                        modifier = Modifier.testTag("pin-${venue.id}"),
                                    ) { Text(venue.name) }
                                }
                            }
                        }
                    },
                )
            }
        }
        compose.onNodeWithTag("city-bandung").performClick()
        for (name in listOf("Dewi", "Rafi")) {
            compose.onNodeWithTag("open-add-friend").performClick()
            compose.onNodeWithTag("friend-name").performTextInput(name)
            compose.onNodeWithTag("map-tap").performClick()
            compose.onNodeWithTag("save-friend").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithTag("compare-venues").performClick()
        compose.runOnIdle {
            assertEquals("Map mounts across screen transitions", 1, mapMounts)
            assertEquals("Native map attachments across screen transitions", 1, mapAttachments)
        }

        // The engine ranks venue 5 first even though its longest trip is longer: the UI must not re-sort.
        compose.onNodeWithTag("venue-5").assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        compose.onNodeWithTag("map-winner").assertTextEquals("5")
        assertTrue(top("venue-5") < top("venue-2"))
        assertCard(5, longest = 121, dewi = 121, rafi = 2, warning = true)
        assertCard(2, longest = 6, dewi = 6, rafi = 2, warning = false)

        compose.onNodeWithTag("pin-2").performClick()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("map-winner").assertTextEquals("5")
        compose.onNodeWithTag("venue-5").performClick()
        compose.onNodeWithTag("venue-5").assertIsSelected()
        compose.onNodeWithTag("pin-2").performClick()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }

        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        compose.onNodeWithTag("pin-5").assertDoesNotExist()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("map-winner").assertTextEquals("2")
    }

    @Test
    fun cardsStayUsableWhenMapFailsToLoad() {
        val source = FakeData()
        var directions: PointE6? = null
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(
                    model,
                    requestLocation = model::locationDenied,
                    openDirections = { directions = it },
                    mapContent = { scene, tapMap, selectVenue ->
                        MeetupMap(scene, tapMap, selectVenue, styleUrl = "https://127.0.0.1:9/style.json")
                    },
                )
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
            model.showResults()
        }
        val unavailable = context.getString(R.string.map_unavailable)
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTextCount(unavailable) > 0
        }
        compose.onNodeWithText(unavailable).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.map_attribution)).assertIsDisplayed()
        compose.onNodeWithTag("venue-2").performClick()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }
        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        compose.onNodeWithTag("venue-5").assertDoesNotExist()
        compose.onNodeWithTag("venue-2").assertIsSelected()
    }

    @Test
    fun overlappingRealMapPinsCanEachSelectTheirVenue() {
        val point = PointE6(-6_900_000, 107_600_000)
        val venues = (1L..5L).map { Venue(it, "Venue $it", VenueCategory.CAFE, point, 0) }
        val selected = mutableStateOf<Long?>(null)
        compose.setContent {
            MeetPointTheme {
                MeetupMap(MapScene(City.BANDUNG, venues = venues), tapMap = {}, selectVenue = { selected.value = it })
            }
        }
        compose.waitUntil(30_000) { compose.onAllNodesWithTextCount(context.getString(R.string.map_loading)) == 0 }
        val gap = 32f * context.resources.displayMetrics.density
        val positions = spreadMapPins(List(5) { MapPinPosition(0f, 0f) }, gap)
        for ((index, position) in positions.withIndex()) {
            compose.onNodeWithTag("meetup-map").performTouchInput {
                click(Offset(center.x + position.x, center.y + position.y))
            }
            compose.waitUntil(5_000) { selected.value == venues[index].id }
        }
    }

    @Test
    fun realMapPinSelectsCardAndDirectionsUseOriginalVenue() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        var directions: PointE6? = null
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = { directions = it })
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
            model.showResults()
        }
        compose.waitUntil(30_000) { compose.onAllNodesWithTextCount(context.getString(R.string.map_loading)) == 0 }
        val gap = 32f * context.resources.displayMetrics.density
        compose.onNodeWithTag("meetup-map").performTouchInput { click(Offset(center.x - gap, center.y)) }
        compose.waitUntil(5_000) { (model.state.value as? MeetupState.Results)?.selectedId == source.cafe.venue.id }
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }
    }

    @Test
    fun backOffersToKeepOrDiscardFriendChanges() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> })
            }
        }
        compose.runOnIdle {
            model.selectArea(City.BANDUNG)
            model.openAddFriend()
            model.setName("Dewi")
            model.tapMap(source.start)
        }
        compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
        compose.onNodeWithText(context.getString(R.string.discard_draft_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.keep_editing)).performClick()
        compose.runOnIdle { assertEquals("Dewi", (model.state.value as MeetupState.Draft).name) }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText(context.getString(R.string.discard_draft_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.discard_draft)).performClick()
        compose.onNodeWithTag("open-add-friend").assertIsDisplayed()
        compose.runOnIdle { assertTrue((model.state.value as MeetupState.Friends).friends.isEmpty()) }
    }

    @Test
    fun iconBackButtonsAreLabelledAndReturn() {
        val source = FakeData()
        val model = MeetupViewModel(source)
        compose.setContent {
            MeetPointTheme {
                MeetupScreen(model, requestLocation = {}, openDirections = {}, mapContent = { _, _, _ -> })
            }
        }
        val back = compose.onNodeWithContentDescription(context.getString(R.string.back))
        compose.onNodeWithTag("city-bandung").performClick()
        compose.onNodeWithTag("open-add-friend").performClick()
        back.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        compose.onNodeWithTag("open-add-friend").assertIsDisplayed()

        compose.runOnIdle {
            for (name in listOf("Dewi", "Rafi")) {
                model.openAddFriend()
                model.setName(name)
                model.tapMap(source.start)
                model.addFriend()
            }
        }
        compose.onNodeWithTag("compare-venues").performClick()
        compose.onNodeWithTag("venue-5").assertIsSelected()
        back.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        val removeDewi = compose.onNodeWithContentDescription(context.getString(R.string.remove_friend, "Dewi"))
        removeDewi.assertIsDisplayed().performClick()
        removeDewi.assertDoesNotExist()
        compose.onNodeWithTag("compare-venues").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.change_area)).performClick()
        compose.onNodeWithTag("city-jabodetabek").assertIsDisplayed()
    }

    @Test
    fun findsLocalPlaceBeforeGeocoderAndRejectsOtherAreaStarts() = runBlocking {
        val container = AppContainer(context)
        val lookup = container.lookup(City.BANDUNG, "Stasiun Bandung")
        assertNull(lookup.notice)
        assertTrue(lookup.options.isNotEmpty())
        assertTrue(lookup.options.all { City.BANDUNG.contains(it.point) })
        val jakarta = PointE6(-6_175_400, 106_827_100)
        assertNull(container.snap(City.BANDUNG, jakarta, TravelMode.CAR))
        assertNull(container.snap(City.BANDUNG, lookup.options.first().point, TravelMode.TRANSIT))
        assertTrue(container.snap(City.BANDUNG, lookup.options.first().point, TravelMode.CAR) != null)
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun inCard(id: Long, text: String): SemanticsNodeInteraction =
        compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("venue-$id")), useUnmergedTree = true)

    private fun assertCard(id: Long, longest: Int, dewi: Int, rafi: Int, warning: Boolean) {
        val headline = inCard(id, context.getString(R.string.longest_estimated_trip, longest))
        headline.assertIsDisplayed()
        inCard(id, context.getString(R.string.friend_estimated_trip, "Dewi", dewi)).assertIsDisplayed()
        inCard(id, context.getString(R.string.friend_estimated_trip, "Rafi", rafi)).assertIsDisplayed()
        val name = if (id == 5L) "Warung" else "Kedai"
        val nameTop = compose.onNode(hasText(name, substring = true) and hasAnyAncestor(hasTestTag("venue-$id")), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue(headline.fetchSemanticsNode().boundsInRoot.top < nameTop)
        val warningNode = inCard(id, context.getString(R.string.long_trip_warning))
        if (warning) warningNode.assertIsDisplayed() else warningNode.assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private class FakeData : MeetupDataSource {
        val start = PointE6(-6_900_000, 107_600_000)
        val restaurant = RankedVenue(
            Venue(5, "Warung", VenueCategory.RESTAURANT, start, 0),
            listOf(7_201, 61),
        )
        val cafe = RankedVenue(
            Venue(2, "Kedai", VenueCategory.CAFE, start.copy(latitude = start.latitude + 10), 0),
            listOf(301, 120),
        )

        override suspend fun lookup(city: City, query: String) = PlaceLookup(emptyList())
        override suspend fun currentLocation(): PointE6? = null
        override suspend fun snap(city: City, point: PointE6, mode: TravelMode) = Origin(0, mode)
        override suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>) =
            SearchResult(listOf(restaurant, cafe).filter { it.venue.category in categories }, 5, true)
    }
}
