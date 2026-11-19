package com.example.meetpoint

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.Origin
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.SearchResult
import com.example.meetpoint.engine.search.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MeetupFlowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun addsFriendsAndShowsEstimatedEtas() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = FakeData()
        var directions: PointE6? = null
        val model = MeetupViewModel(source)
        compose.setContent {
            MaterialTheme {
                MeetupScreen(
                        model,
                        requestLocation = model::locationDenied,
                        openDirections = { directions = it },
                        mapContent = { scene, tapMap, selectVenue ->
                            Column(Modifier.testTag("test-map")) {
                                if (scene.venues.isEmpty()) {
                                    TextButton(onClick = { tapMap(source.start) }, modifier = Modifier.testTag("map-tap")) {
                                        Text("Test start")
                                    }
                                } else {
                                    Text(context.getString(R.string.map_unavailable))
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
        compose.onNodeWithText(context.getString(R.string.map_unavailable)).assertIsDisplayed()
        compose.onNodeWithTag("venue-1").assertIsSelected()
        compose.onNodeWithText(context.getString(R.string.longest_estimated_trip, 3)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.friend_estimated_trip, "Dewi", 3)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.friend_estimated_trip, "Rafi", 2)).assertIsDisplayed()
        val headline = compose.onNodeWithText(context.getString(R.string.longest_estimated_trip, 3), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top
        val eta = compose.onNodeWithText(context.getString(R.string.friend_estimated_trip, "Dewi", 3), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue(headline < eta)
        val first = compose.onNodeWithTag("venue-1").fetchSemanticsNode().boundsInRoot.top
        val second = compose.onNodeWithTag("venue-2").fetchSemanticsNode().boundsInRoot.top
        assertTrue(first < second)

        compose.onNodeWithTag("pin-2").performClick()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithText("1").assertIsDisplayed()
        compose.onNodeWithTag("venue-1").performClick()
        compose.onNodeWithTag("venue-1").assertIsSelected()
        compose.onNodeWithTag("pin-2").performClick()
        compose.onNodeWithTag("directions").performClick()
        compose.runOnIdle { assertEquals(source.cafe.venue.point, directions) }

        compose.onNodeWithTag("category-picker").performClick()
        compose.onNodeWithTag("category-CAFE").performClick()
        compose.onNodeWithTag("venue-1").assertDoesNotExist()
        compose.onNodeWithTag("venue-2").assertIsSelected()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.map_unavailable)).assertIsDisplayed()
    }

    private class FakeData : MeetupDataSource {
        val start = PointE6(-6_900_000, 107_600_000)
        val restaurant = RankedVenue(
            Venue(1, "Warung", VenueCategory.RESTAURANT, start, 0),
            listOf(180, 120),
        )
        val cafe = RankedVenue(
            Venue(2, "Kedai", VenueCategory.CAFE, start.copy(latitude = start.latitude + 10), 0),
            listOf(240, 240),
        )

        override suspend fun lookup(city: City, query: String) = PlaceLookup(emptyList())
        override suspend fun currentLocation(): PointE6? = null
        override suspend fun snap(city: City, point: PointE6, mode: TravelMode) = Origin(0, mode)
        override suspend fun rank(city: City, friends: List<Origin>, categories: Set<VenueCategory>) =
            SearchResult(listOf(restaurant, cafe).filter { it.venue.category in categories }, 5, true)
    }
}
