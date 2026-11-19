package com.example.meetpoint

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.TravelMode

/** What the map shows: the selected area, a draft start, and venues in engine order (winner first). */
internal data class MapScene(
    val city: City,
    val start: PointE6? = null,
    val venues: List<Venue> = emptyList(),
    val selectedId: Long? = null,
)

internal typealias MapContent = @Composable (MapScene, (PointE6) -> Unit, (Long) -> Unit) -> Unit

private const val NAME_LIMIT = 30
private val roadModes = listOf(TravelMode.CAR, TravelMode.MOTORBIKE)

@Composable
internal fun MeetupScreen(
    model: MeetupViewModel,
    requestLocation: () -> Unit,
    openDirections: (PointE6) -> Unit,
    modifier: Modifier = Modifier,
    mapContent: MapContent = { scene, tapMap, selectVenue -> MeetupMap(scene, tapMap, selectVenue) },
) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state != MeetupState.Home) { model.back() }
    Box(modifier.fillMaxSize()) {
        when (val screen = state) {
            MeetupState.Home -> HomeScreen(model::selectArea)
            is MeetupState.Friends -> FriendsScreen(screen, model)
            is MeetupState.Draft -> DraftScreen(screen, model, requestLocation, mapContent)
            is MeetupState.Results -> ResultsScreen(screen, model, openDirections, mapContent)
        }
    }
}

@Composable
private fun HomeScreen(selectArea: (City) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.choose_area), style = MaterialTheme.typography.titleMedium)
        City.entries.forEach { city ->
            Button(
                onClick = { selectArea(city) },
                modifier = Modifier.fillMaxWidth().testTag("city-${city.id}"),
            ) { Text(cityName(city)) }
        }
    }
}

@Composable
private fun FriendsScreen(screen: MeetupState.Friends, model: MeetupViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.friend_details, stringResource(R.string.friends_title), cityName(screen.city)),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = model::back) { Text(stringResource(R.string.change_area)) }
        }
        screen.friends.forEachIndexed { index, friend ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.friend_details, friend.name, modeName(friend.origin.mode)),
                    modifier = Modifier.weight(1f).clickable { model.editFriend(index) }.padding(vertical = 12.dp),
                )
                TextButton(onClick = { model.removeFriend(index) }) {
                    Text(stringResource(R.string.remove_friend, friend.name))
                }
            }
        }
        if (screen.friends.size < 2) Text(stringResource(R.string.friends_empty))
        if (!screen.canAddFriend) Text(stringResource(R.string.friends_limit, MAX_FRIENDS))
        OutlinedButton(
            onClick = model::openAddFriend,
            enabled = screen.canAddFriend,
            modifier = Modifier.fillMaxWidth().testTag("open-add-friend"),
        ) { Text(stringResource(R.string.add_friend)) }
        Button(
            onClick = model::showResults,
            enabled = screen.friends.size >= 2,
            modifier = Modifier.fillMaxWidth().testTag("compare-venues"),
        ) { Text(stringResource(R.string.compare_venues)) }
    }
}

@Composable
private fun DraftScreen(
    draft: MeetupState.Draft,
    model: MeetupViewModel,
    requestLocation: () -> Unit,
    mapContent: MapContent,
) {
    // Only saving locks the form; a search or location request is replaced by the next input.
    val editable = draft.operation != DraftOperation.SNAP
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(280.dp)) {
            mapContent(MapScene(draft.city, start = draft.start?.point), model::tapMap) {}
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.add_friend),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = model::back) { Text(stringResource(R.string.back)) }
            }
            OutlinedTextField(
                value = draft.name,
                onValueChange = { model.setName(it.take(NAME_LIMIT)) },
                label = { Text(stringResource(R.string.friend_name)) },
                singleLine = true,
                enabled = editable,
                modifier = Modifier.fillMaxWidth().testTag("friend-name"),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.query,
                    onValueChange = model::setQuery,
                    label = { Text(stringResource(R.string.search_places)) },
                    singleLine = true,
                    enabled = editable,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { model.searchPlaces() }),
                    modifier = Modifier.weight(1f).testTag("place-query"),
                )
                Button(onClick = model::searchPlaces, enabled = editable && draft.query.isNotBlank()) {
                    Text(stringResource(R.string.search))
                }
            }
            draft.options.forEachIndexed { index, option ->
                Text(
                    startLabel(option),
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(enabled = editable, role = Role.Button) { model.chooseStart(option) }
                        .wrapContentHeight(Alignment.CenterVertically)
                        .testTag("place-option-$index"),
                )
            }
            OutlinedButton(
                onClick = requestLocation,
                enabled = editable,
                modifier = Modifier.fillMaxWidth().testTag("current-location"),
            ) { Text(stringResource(R.string.current_location)) }
            Text(stringResource(R.string.map_pick_hint), style = MaterialTheme.typography.bodySmall)
            Column(Modifier.testTag("selected-start")) {
                Text(stringResource(R.string.pick_start), style = MaterialTheme.typography.labelLarge)
                draft.start?.let { Text(startLabel(it)) }
            }
            Text(stringResource(R.string.travel_mode), style = MaterialTheme.typography.labelLarge)
            Column(Modifier.selectableGroup()) {
                roadModes.forEach { mode ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(
                                selected = draft.mode == mode,
                                enabled = editable,
                                role = Role.RadioButton,
                                onClick = { model.setMode(mode) },
                            )
                            .padding(vertical = 4.dp)
                            .testTag("mode-${mode.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = draft.mode == mode, onClick = null)
                        Text(modeName(mode), Modifier.padding(start = 8.dp))
                    }
                }
            }
            draft.operation?.let { operation ->
                Busy(
                    when (operation) {
                        DraftOperation.SEARCH -> R.string.lookup_in_progress
                        DraftOperation.LOCATION -> R.string.locating
                        DraftOperation.SNAP -> R.string.saving_friend
                    },
                )
            }
            draft.notice?.let { NoticeText(it, draft.city) }
            Button(
                onClick = model::addFriend,
                enabled = editable,
                modifier = Modifier.fillMaxWidth().testTag("save-friend"),
            ) { Text(stringResource(R.string.save_friend)) }
        }
    }
}

@Composable
private fun ResultsScreen(
    results: MeetupState.Results,
    model: MeetupViewModel,
    openDirections: (PointE6) -> Unit,
    mapContent: MapContent,
) {
    val scene = MapScene(results.city, venues = results.venues.map { it.venue }, selectedId = results.selectedId)
    val selected = results.venues.firstOrNull { it.venue.id == results.selectedId }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(240.dp)) {
            mapContent(scene, model::tapMap, model::selectVenue)
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.compare_venues),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = model::back) { Text(stringResource(R.string.back)) }
            }
            CategoryPicker(results.category, enabled = !results.busy, onSelect = model::setCategory)
            if (results.busy) Busy(R.string.ranking_venues)
            results.notice?.let { notice ->
                NoticeText(notice, results.city)
                when (notice) {
                    MeetupNotice.NO_REACHABLE_VENUE -> OutlinedButton(onClick = model::back) {
                        Text(stringResource(R.string.edit_friends))
                    }
                    MeetupNotice.LOAD_FAILED -> OutlinedButton(onClick = model::retryResults) {
                        Text(stringResource(R.string.try_again))
                    }
                    else -> Unit
                }
            }
            if (selected != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selected.venue.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { openDirections(selected.venue.point) },
                        modifier = Modifier.testTag("directions"),
                    ) { Text(stringResource(R.string.directions)) }
                }
            }
            results.venues.forEach { ranked ->
                VenueCard(
                    ranked,
                    results.friends,
                    selected = ranked.venue.id == results.selectedId,
                    onSelect = { model.selectVenue(ranked.venue.id) },
                )
            }
        }
    }
}

@Composable
private fun CategoryPicker(category: VenueCategory?, enabled: Boolean, onSelect: (VenueCategory?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Text(stringResource(R.string.venue_category), style = MaterialTheme.typography.labelLarge)
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.testTag("category-picker"),
        ) {
            Text(categoryName(category))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf<VenueCategory?>(null) + VenueCategory.entries).forEach { option ->
                DropdownMenuItem(
                    text = { Text(categoryName(option)) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    modifier = Modifier.testTag("category-${option?.name ?: "all"}"),
                )
            }
        }
    }
}

@Composable
private fun VenueCard(ranked: RankedVenue, friends: List<MeetupFriend>, selected: Boolean, onSelect: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth()
            .testTag("venue-${ranked.venue.id}")
            .selectable(selected = selected, onClick = onSelect),
        colors = if (selected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.longest_estimated_trip, minutes(ranked.longestTrip)),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.friend_details, ranked.venue.name, categoryName(ranked.venue.category)),
                style = MaterialTheme.typography.bodyLarge,
            )
            friends.zip(ranked.perFriendCosts).forEach { (friend, seconds) ->
                Text(
                    stringResource(R.string.friend_estimated_trip, friend.name, minutes(seconds)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (ranked.hasLongTrip) {
                Text(
                    stringResource(R.string.long_trip_warning),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Busy(@StringRes label: Int) {
    Row(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun NoticeText(notice: MeetupNotice, city: City) {
    val text = when (notice) {
        MeetupNotice.LOCATION_DENIED -> stringResource(R.string.location_denied)
        MeetupNotice.LOCATION_UNAVAILABLE -> stringResource(R.string.location_unavailable)
        MeetupNotice.OUTSIDE_AREA -> stringResource(R.string.outside_area, cityName(city))
        MeetupNotice.GEOCODER_UNAVAILABLE -> stringResource(R.string.geocoder_unavailable)
        MeetupNotice.PLACE_NOT_FOUND -> stringResource(R.string.place_not_found)
        MeetupNotice.NAME_REQUIRED -> stringResource(R.string.name_required)
        MeetupNotice.START_REQUIRED -> stringResource(R.string.start_required)
        MeetupNotice.NO_ROAD -> stringResource(R.string.no_road)
        MeetupNotice.LOAD_FAILED -> stringResource(R.string.load_failed)
        MeetupNotice.NO_CATEGORY_RESULTS -> stringResource(R.string.no_category_results)
        MeetupNotice.NO_REACHABLE_VENUE -> stringResource(R.string.no_reachable_venue)
    }
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("notice").semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun startLabel(start: StartPoint): String =
    start.label ?: stringResource(R.string.coordinates, start.point.latitude / 1e6, start.point.longitude / 1e6)

@Composable
private fun cityName(city: City): String = stringResource(
    when (city) {
        City.BANDUNG -> R.string.city_bandung
        City.JABODETABEK -> R.string.city_jabodetabek
    },
)

@Composable
private fun modeName(mode: TravelMode): String = stringResource(
    when (mode) {
        TravelMode.CAR -> R.string.mode_car
        TravelMode.MOTORBIKE -> R.string.mode_motorbike
        TravelMode.TRANSIT -> error("Transit is not offered in the road-mode demo")
    },
)

@Composable
private fun categoryName(category: VenueCategory?): String = stringResource(
    when (category) {
        null -> R.string.all_categories
        VenueCategory.MALL -> R.string.category_mall
        VenueCategory.CAFE -> R.string.category_cafe
        VenueCategory.RESTAURANT -> R.string.category_restaurant
        VenueCategory.FAST_FOOD -> R.string.category_fast_food
        VenueCategory.FOOD_COURT -> R.string.category_food_court
        VenueCategory.BAR -> R.string.category_bar
        VenueCategory.PUB -> R.string.category_pub
    },
)

/** Estimated trip minutes, rounded up so a displayed ETA never understates the estimate. */
private fun minutes(seconds: Long): Int = ((seconds + 59) / 60).toInt()
