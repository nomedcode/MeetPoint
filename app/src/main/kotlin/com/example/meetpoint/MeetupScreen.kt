package com.example.meetpoint

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.PointE6
import com.example.meetpoint.engine.data.Venue
import com.example.meetpoint.engine.data.VenueCategory
import com.example.meetpoint.engine.search.RankedVenue
import com.example.meetpoint.engine.search.TravelMode
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class MapScene(
    val city: City?,
    val start: PointE6? = null,
    val venues: List<Venue> = emptyList(),
    val selectedId: Long? = null,
    val ranking: Boolean = false,
    val playback: ReplayState.Playing? = null,
    val routes: RouteDisplay? = null,
    val friends: List<MeetupFriend> = emptyList(),
    val resultsExpanded: Boolean? = null,
    /** Bumped by a recenter button so the map reapplies this screen's default camera. */
    val recenter: Int = 0,
) {
    val resultsPanelContent get() = resultsExpanded?.let { ResultsPanelContent(it, venues) }
}

internal typealias MapContent = @Composable (MapScene, (PointE6) -> Unit, (Long) -> Unit) -> Unit

private const val NAME_LIMIT = 30
private val roadModes = listOf(TravelMode.CAR, TravelMode.MOTORBIKE)

/** The panel's rounded top edge overlaps the map by this much. */
private val PanelOverlap = 24.dp

@Composable
internal fun MeetupScreen(
    model: MeetupViewModel,
    requestLocation: () -> Unit,
    openDirections: (PointE6) -> Unit,
    modifier: Modifier = Modifier,
    mapContent: MapContent? = null,
) {
    val screen = model.state.collectAsStateWithLifecycle().value
    val showingResults = screen is MeetupState.Results
    val editingStart = screen is MeetupState.Draft && !screen.modeOnly
    val density = LocalDensity.current
    val largeText = density.fontScale >= 1.3f
    val keyboardHeight = WindowInsets.ime.getBottom(density)
    val placeSearch = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var draftMapNotice by remember(editingStart) { mutableStateOf<MapNotice?>(null) }
    var venuesExpanded by rememberSaveable(showingResults) { mutableStateOf(false) }
    var recenter by remember { mutableIntStateOf(0) }
    // The top search field collapses the sheet so its results and the keyboard both fit.
    var searchFocused by remember(screen is MeetupState.Draft) { mutableStateOf(false) }
    // A field keeps focus after Back hides the keyboard, so the form returns as soon as the keyboard closes.
    val searching = searchFocused && keyboardHeight > 0
    val scene = when (screen) {
        MeetupState.Home -> MapScene(city = null)
        is MeetupState.Friends -> MapScene(screen.city, friends = screen.friends)
        is MeetupState.Draft -> MapScene(screen.city, start = screen.start?.point)
        is MeetupState.Results -> {
            MapScene(
                screen.city, venues = screen.venues.map { it.venue }, selectedId = screen.selectedId,
                ranking = screen.busy, playback = screen.replay as? ReplayState.Playing,
                routes = screen.routes,
                friends = screen.friends, resultsExpanded = venuesExpanded,
            )
        }
    }.copy(recenter = recenter)
    BackHandler(enabled = screen != MeetupState.Home) { model.back() }
    if (screen is MeetupState.Draft && screen.confirmDiscard) {
        AlertDialog(
            onDismissRequest = model::keepDraft,
            title = { Text(stringResource(R.string.discard_draft_title)) },
            text = { Text(stringResource(R.string.discard_draft_message)) },
            confirmButton = {
                TextButton(onClick = model::discardDraft) { Text(stringResource(R.string.discard_draft)) }
            },
            dismissButton = {
                TextButton(onClick = model::keepDraft) { Text(stringResource(R.string.keep_editing)) }
            },
        )
    }
    MapWithPanel(
        resultsPanel = scene.resultsPanelContent,
        reserveCompactMap = editingStart || screen is MeetupState.Friends,
        mapControlsHeight = when {
            editingStart -> if (largeText) 148.dp else 128.dp
            screen is MeetupState.Friends -> if (largeText) 176.dp else 148.dp
            screen !is MeetupState.Results -> 132.dp
            screen.replay != ReplayState.Off -> if (largeText) 176.dp else 132.dp
            !venuesExpanded -> 132.dp
            // Leave room for the 48 dp replay chip and its padding in short windows.
            else -> 108.dp
        },
        maxPanelFraction = when (screen) {
            MeetupState.Home, is MeetupState.Friends -> 0.6f
            is MeetupState.Draft -> 0.72f
            is MeetupState.Results -> 0.75f
        },
        map = { locationInPanel ->
            if (mapContent != null) {
                mapContent(scene, model::tapMap, model::selectVenue)
            } else {
                MeetupMap(
                    scene, model::tapMap, model::selectVenue,
                    onReplayFailed = model::replayFailed, onReplayFinished = model::replayFinished,
                    onMapNotice = if (editingStart) ({ draftMapNotice = it }) else null,
                )
            }
            when (screen) {
                MeetupState.Home -> Row(
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrandChip()
                    MapIconButton(R.drawable.ic_my_location, R.string.recenter_region, { recenter++ }, Modifier.testTag("recenter"))
                }
                is MeetupState.Friends -> {
                    AreaCard(cityName(screen.city), model::back, Modifier.align(Alignment.TopCenter))
                    // Sits above the bundled-data credit at the map's lower edge.
                    MapIconButton(
                        R.drawable.ic_my_location, R.string.recenter_area, { recenter++ },
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = LocalMapPanelInset.current.height + 40.dp)
                            .testTag("recenter"),
                    )
                }
                is MeetupState.Draft -> if (screen.modeOnly) {
                    MapBackButton(model::back, Modifier.align(Alignment.TopStart))
                } else {
                    DraftSearchBar(screen, model, placeSearch, { searchFocused = it }, Modifier.align(Alignment.TopCenter))
                    if (!searching && !locationInPanel) {
                        MapPill(
                            R.drawable.ic_my_location, R.string.current_location, requestLocation,
                            enabled = screen.operation != DraftOperation.SNAP,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = LocalMapPanelInset.current.height + 40.dp)
                                .testTag("current-location"),
                        )
                    }
                }
                is MeetupState.Results -> {
                    MapBackButton(model::back, Modifier.align(Alignment.TopStart))
                    if (screen.venues.isNotEmpty()) {
                        ReplayMapControls(screen, model::visualize, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        },
        panel = { compactKeyboard, locationInPanel ->
            when (screen) {
                MeetupState.Home -> HomePanel(model::selectArea, compactKeyboard)
                is MeetupState.Friends -> FriendsPanel(screen, model, compactKeyboard)
                is MeetupState.Draft -> if (screen.modeOnly) {
                    ModePanel(screen, model, compactKeyboard)
                } else {
                    DraftPanel(
                        screen, model, compactKeyboard,
                        collapsed = searching, mapNotice = draftMapNotice,
                        onCurrentLocation = requestLocation.takeIf { locationInPanel },
                    ) {
                        placeSearch.requestFocus()
                        keyboard?.show()
                    }
                }
                is MeetupState.Results -> ResultsPanel(
                    screen, model, openDirections, compactKeyboard, venuesExpanded, { venuesExpanded = it },
                )
            }
        },
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
private fun HomePanel(selectArea: (City) -> Unit, compactKeyboard: Boolean) {
    // Leaving Home drops this, so returning through Change area starts with no area selected.
    var selected by rememberSaveable { mutableStateOf<City?>(null) }
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.choose_area), style = MaterialTheme.typography.headlineLarge)
                SecondaryText(stringResource(R.string.choose_area_description))
            }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                City.entries.forEach { city ->
                    ChoiceCard(
                        R.drawable.ic_place,
                        cityName(city),
                        stringResource(areaDetail(city)),
                        selected = selected == city,
                        onSelect = { selected = city },
                        modifier = Modifier.testTag("city-${city.id}"),
                    )
                }
            }
        },
        action = {
            val area = selected
            PrimaryButton(
                if (area == null) stringResource(R.string.select_area) else stringResource(R.string.continue_in_area, cityName(area)),
                { area?.let(selectArea) },
                "continue-area",
                enabled = area != null,
            )
        },
    )
}

@Composable
private fun FriendsPanel(screen: MeetupState.Friends, model: MeetupViewModel, compactKeyboard: Boolean) {
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    stringResource(R.string.friends_title),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    pluralStringResource(R.plurals.friends_added, screen.friends.size, screen.friends.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("friends-count"),
                )
            }
            RowList(screen.friends) { index, friend ->
                FriendRow(
                    index,
                    friend.name,
                    modeName(friend.origin.mode),
                    Modifier.clickable(role = Role.Button) { model.editFriend(index) },
                ) {
                    IconButton(onClick = { model.editMode(index) }, modifier = Modifier.testTag("mode-friend-$index")) {
                        Icon(
                            painterResource(modeIcon(friend.origin.mode)),
                            contentDescription = stringResource(R.string.change_travel_mode, friend.name),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { model.removeFriend(index) }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.remove_friend, friend.name),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            when (screen.friends.size) {
                0 -> EmptyFriendsCard()
                1 -> SecondaryText(stringResource(R.string.friends_empty))
            }
            if (!screen.canAddFriend) SecondaryText(stringResource(R.string.friends_limit, MAX_FRIENDS))
        },
        action = {
            FriendsActions(screen, model)
        },
    )
}

@Composable
private fun FriendsActions(screen: MeetupState.Friends, model: MeetupViewModel) {
    val add: @Composable () -> Unit = {
        if (screen.friends.isEmpty()) {
            PrimaryButton(R.string.add_friend, model::openAddFriend, "open-add-friend")
        } else {
            SecondaryButton(R.string.add_friend, model::openAddFriend, "open-add-friend", enabled = screen.canAddFriend)
        }
    }
    val compare: @Composable () -> Unit = {
        PrimaryButton(R.string.compare_venues, model::showResults, "compare-venues", enabled = screen.friends.size >= 2)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { add() }
                Box(Modifier.weight(1f)) { compare() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                add()
                compare()
            }
        }
    }
}

@Composable
private fun EmptyFriendsCard() {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("empty-friends"),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = colors.surfaceContainerLowest,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_group_add), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
            Text(stringResource(R.string.no_friends_added), style = MaterialTheme.typography.titleMedium)
            SecondaryText(stringResource(R.string.empty_friends_guidance))
        }
    }
}

@Composable
private fun DraftPanel(
    draft: MeetupState.Draft,
    model: MeetupViewModel,
    compactKeyboard: Boolean,
    collapsed: Boolean,
    mapNotice: MapNotice?,
    onCurrentLocation: (() -> Unit)?,
    onSearchPlaces: () -> Unit,
) {
    // Only saving locks the form; a search or location request is replaced by the next input.
    val editable = draft.operation != DraftOperation.SNAP
    val mapUnavailable = mapNotice?.message == R.string.map_unavailable
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.add_friend),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                if (!mapUnavailable) {
                    Text(
                        stringResource(R.string.tap_map_to_adjust),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (collapsed) return@MeetupPanel
            DraftMapControls(mapNotice, onCurrentLocation, editable)
            if (draft.notice == MeetupNotice.LOCATION_DENIED) {
                StatusBanner(
                    stringResource(
                        if (mapUnavailable) R.string.location_denied_map_unavailable
                        else R.string.location_denied,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StatusAction(R.string.search_places, "search-after-location-denied", onSearchPlaces)
                }
            }
            val nameLabel = stringResource(R.string.friend_name)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel(R.string.friend_name)
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { model.setName(it.take(NAME_LIMIT)) },
                    placeholder = { Text(stringResource(R.string.friend_name_hint)) },
                    singleLine = true,
                    enabled = editable,
                    shape = MaterialTheme.shapes.medium,
                    colors = fieldColors(),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().keepWholeInView()
                        .semantics { contentDescription = nameLabel }.testTag("friend-name"),
                )
            }
            StartSummary(
                draft.start,
                if (mapUnavailable) R.string.start_not_set_map_unavailable else R.string.start_not_set,
            )
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                roadModes.forEach { mode ->
                    ModeCard(
                        mode,
                        selected = draft.mode == mode,
                        onSelect = { model.setMode(mode) },
                        enabled = editable,
                        modifier = Modifier.weight(1f).testTag("mode-${mode.name}"),
                    )
                }
            }
        },
        action = {
            DraftStatus(draft)
            if (!collapsed) {
                PrimaryButton(R.string.save_friend, model::addFriend, "save-friend", enabled = editable)
            }
        },
    )
}

@Composable
private fun DraftMapControls(notice: MapNotice?, onCurrentLocation: (() -> Unit)?, enabled: Boolean) {
    if (onCurrentLocation == null) {
        notice?.let { MapNoticeContent(it, Modifier.fillMaxWidth()) }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (notice != null && maxWidth >= 600.dp) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MapNoticeContent(notice, Modifier.weight(1f))
                MapPill(
                    R.drawable.ic_my_location, R.string.current_location, onCurrentLocation,
                    enabled = enabled, modifier = Modifier.testTag("current-location"),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                notice?.let { MapNoticeContent(it, Modifier.fillMaxWidth()) }
                SecondaryButton(R.string.current_location, onCurrentLocation, "current-location", enabled = enabled)
            }
        }
    }
}

/** Screen 03: change one saved friend's mode; saving re-snaps their unchanged start for that mode. */
@Composable
private fun ModePanel(draft: MeetupState.Draft, model: MeetupViewModel, compactKeyboard: Boolean) {
    val editable = draft.operation != DraftOperation.SNAP
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.travel_mode), style = MaterialTheme.typography.headlineLarge)
                draft.start?.let { start ->
                    SecondaryText(stringResource(R.string.travel_mode_description, draft.name, startLabel(start)))
                }
            }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                roadModes.forEach { mode ->
                    ChoiceCard(
                        modeIcon(mode),
                        modeName(mode),
                        stringResource(modeDetail(mode)),
                        selected = draft.mode == mode,
                        onSelect = { model.setMode(mode) },
                        enabled = editable,
                        modifier = Modifier.testTag("mode-option-${mode.name}"),
                    )
                }
            }
        },
        action = {
            DraftStatus(draft)
            PrimaryButton(R.string.update_travel_mode, model::addFriend, "update-mode", enabled = editable)
        },
    )
}

@Composable
private fun DraftStatus(draft: MeetupState.Draft) {
    draft.operation?.let { operation ->
        Busy(
            when (operation) {
                DraftOperation.SEARCH -> R.string.lookup_in_progress
                DraftOperation.LOCATION -> R.string.locating
                DraftOperation.SNAP -> R.string.saving_friend
            },
        )
    }
    draft.notice?.takeUnless { it == MeetupNotice.LOCATION_DENIED }?.let { NoticeText(it, draft.city) }
}

/** The Concept C search bar over the map, with local results dropping down beneath it. */
@Composable
private fun DraftSearchBar(
    draft: MeetupState.Draft,
    model: MeetupViewModel,
    focusRequester: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val editable = draft.operation != DraftOperation.SNAP
    val focusManager = LocalFocusManager.current
    val searchLabel = stringResource(R.string.search_places)
    Column(
        modifier.statusBarsPadding().padding(16.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MapIconButton(R.drawable.ic_arrow_back, R.string.back, model::back)
            OutlinedTextField(
                value = draft.query,
                onValueChange = model::setQuery,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primaryContainer,
                    )
                },
                singleLine = true,
                enabled = editable,
                shape = MaterialTheme.shapes.medium,
                colors = fieldColors(),
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { model.searchPlaces() }),
                modifier = Modifier.weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChange(it.isFocused) }
                    .semantics { contentDescription = searchLabel }
                    .testTag("place-query"),
            )
        }
        if (draft.options.isNotEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    RowList(draft.options) { index, option ->
                        PinRow(
                            startLabel(option),
                            Modifier.clickable(enabled = editable, role = Role.Button) {
                                model.chooseStart(option)
                                focusManager.clearFocus()
                            }.testTag("place-option-$index"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StartSummary(start: StartPoint?, @StringRes hint: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(colors.surfaceContainerLow, MaterialTheme.shapes.small)
            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("selected-start"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_place),
            contentDescription = null,
            tint = colors.primaryContainer,
            modifier = Modifier.size(18.dp),
        )
        Column {
            Text(
                stringResource(R.string.pick_start),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                start?.let { startLabel(it) } ?: stringResource(hint),
                style = MaterialTheme.typography.bodyMedium,
                color = if (start == null) colors.onSurfaceVariant else colors.onSurface,
            )
        }
    }
}

@Composable
private fun ModeCard(mode: TravelMode, selected: Boolean, onSelect: () -> Unit, enabled: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onSelect,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.surfaceContainerLowest else colors.surfaceContainerLow,
        border = if (selected) BorderStroke(2.dp, colors.primaryContainer) else BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.semantics { role = Role.RadioButton },
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(modeIcon(mode)),
                contentDescription = null,
                tint = if (selected) colors.primaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(modeName(mode), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun MapPill(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.primary,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.semantics { role = Role.Button },
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.outline,
    focusedPlaceholderColor = MaterialTheme.colorScheme.outline,
)

@Composable
private fun ResultsPanel(
    results: MeetupState.Results,
    model: MeetupViewModel,
    openDirections: (PointE6) -> Unit,
    compactKeyboard: Boolean,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
) {
    val selected = results.venues.firstOrNull { it.venue.id == results.selectedId }
    val winnerId = results.venues.firstOrNull()?.venue?.id
    if (!expanded && results.busy) {
        MeetupPanel(
            compactKeyboard = compactKeyboard,
            content = {
                Column(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.finding_fairest_venue), style = MaterialTheme.typography.headlineLarge)
                    SecondaryText(
                        pluralStringResource(
                            R.plurals.balancing_travel_times, results.friends.size, results.friends.size, cityName(results.city),
                        ),
                    )
                }
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().height(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            },
            action = { SecondaryButton(R.string.cancel_search, model::back, "cancel-search") },
        )
        return
    }
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        header = {
            ResultsPanelHeader(
                expanded,
                selected = if (expanded) null else selected,
                street = selected?.let { results.venueStreets[it.venue.id] },
                isWinner = selected?.venue?.id == winnerId,
                setExpanded = setExpanded,
            )
        },
        content = {
            if (expanded) {
                CategoryPicker(results.category, enabled = !results.busy, onSelect = model::setCategory)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    results.venues.forEach { ranked ->
                        VenueCard(
                            ranked,
                            results.friends,
                            results.venueStreets[ranked.venue.id],
                            isWinner = ranked.venue.id == winnerId,
                            selected = ranked.venue.id == results.selectedId,
                            onSelect = { model.selectVenue(ranked.venue.id) },
                        )
                    }
                }
            }
            results.notice?.let { notice ->
                StatusBanner(
                    noticeMessage(notice, results.city),
                    modifier = Modifier.fillMaxWidth(),
                    error = notice == MeetupNotice.LOAD_FAILED,
                ) {
                    when (notice) {
                        MeetupNotice.NO_CATEGORY_RESULTS -> StatusAction(R.string.show_all_categories, "show-all-categories") {
                            model.setCategory(null)
                        }
                        MeetupNotice.NO_REACHABLE_VENUE -> StatusAction(R.string.edit_friends, "edit-friends", model::back)
                        MeetupNotice.LOAD_FAILED -> StatusAction(R.string.try_again, "try-again", model::retryResults)
                        else -> Unit
                    }
                }
            }
        },
        action = if (expanded || selected != null) ({
            if (results.busy) Busy(R.string.ranking_venues)
            if (selected != null) {
                if (expanded) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            selected.venue.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            tripRangeLabel(selected),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                PrimaryButton(R.string.directions, { openDirections(selected.venue.point) }, "directions")
            }
        }) else null,
    )
}

@Composable
private fun ResultsPanelHeader(
    expanded: Boolean,
    selected: RankedVenue?,
    street: String?,
    isWinner: Boolean,
    setExpanded: (Boolean) -> Unit,
) {
    val action = stringResource(if (expanded) R.string.hide_venues else R.string.show_venues)
    Row(
        Modifier.fillMaxWidth()
            .testTag("results-panel-toggle")
            .clickable(onClickLabel = action, role = Role.Button) { setExpanded(!expanded) }
            .pointerInput(expanded) {
                val threshold = 12.dp.toPx()
                var distance = 0f
                detectVerticalDragGestures(
                    onDragStart = { distance = 0f },
                    onDragEnd = {
                        if (distance <= -threshold && !expanded) setExpanded(true)
                        if (distance >= threshold && expanded) setExpanded(false)
                    },
                ) { _, amount -> distance += amount }
            }
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (selected != null) {
                Text(
                    stringResource(
                        if (isWinner) R.string.fairest_midpoint_summary else R.string.alternative_venue_summary,
                        tripRangeLabel(selected),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                selected?.venue?.name ?: stringResource(R.string.compare_venues),
                style = if (selected == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (selected != null && street != null) {
                Text(
                    street,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * A map with one panel over its lower part. The panel takes the height its content needs, up to
 * [maxPanelFraction] of the screen above the keyboard, with extra room in short windows.
 * The map is sized to end [PanelOverlap] below the panel's top edge, so its camera centers on what
 * the user can see.
 */
@Composable
private fun MapWithPanel(
    maxPanelFraction: Float,
    mapControlsHeight: Dp,
    reserveCompactMap: Boolean,
    map: @Composable BoxScope.(locationInPanel: Boolean) -> Unit,
    panel: @Composable (compactKeyboard: Boolean, locationInPanel: Boolean) -> Unit,
    modifier: Modifier,
    resultsPanel: ResultsPanelContent?,
) = BoxWithConstraints(modifier) {
    val fullMap = resultsPanel != null
    val ime = WindowInsets.ime
    val statusBars = WindowInsets.statusBars
    val density = LocalDensity.current
    val windowHeight = constraints.maxHeight
    // Below this height the draft's search bar and map-edge location button can overlap.
    val locationInPanel = with(density) {
        windowHeight - ime.getBottom(this) < 680.dp.roundToPx() || fontScale >= 1.3f
    }
    var panelInset by remember(fullMap) { mutableStateOf(MapPanelInset(if (fullMap) 0.dp else PanelOverlap)) }
    val compactKeyboard by remember(ime, density, windowHeight) {
        derivedStateOf {
            with(density) {
                val keyboardHeight = ime.getBottom(this)
                keyboardHeight > 0 && windowHeight - keyboardHeight < 240.dp.roundToPx()
            }
        }
    }
    Layout(
        contents = listOf(
            {
                CompositionLocalProvider(LocalMapPanelInset provides panelInset) {
                    Box(Modifier.fillMaxSize()) { map(locationInPanel) }
                }
            },
            {
                if (fullMap) {
                    Box(propagateMinConstraints = true) {
                        panel(compactKeyboard, locationInPanel)
                    }
                } else {
                    panel(compactKeyboard, locationInPanel)
                }
            },
        ),
    ) { (mapParts, panelParts), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val imeBottom = ime.getBottom(this).coerceAtMost(height)
        val visibleHeight = height - imeBottom
        val fractionLimit = (visibleHeight * maxPanelFraction).roundToInt()
        val mapControlsSpace = statusBars.getTop(this) + mapControlsHeight.roundToPx()
        val mapControlsLimit = (visibleHeight - mapControlsSpace).coerceAtLeast(visibleHeight / 2)
        val visibleLimit = if (compactKeyboard) {
            maxOf(fractionLimit, visibleHeight - statusBars.getTop(this))
        } else if (fullMap || (reserveCompactMap && locationInPanel && imeBottom == 0)) {
            minOf(fractionLimit, mapControlsLimit)
        } else {
            fractionLimit
        }
        val panelLimit = visibleLimit + imeBottom
        val panelPlaceable = panelParts.first().measure(Constraints(minWidth = width, maxWidth = width, maxHeight = panelLimit))
        val mapHeight = if (fullMap) height else
            (height - panelPlaceable.height + PanelOverlap.roundToPx()).coerceAtMost(height)
        val mapPlaceable = mapParts.first().measure(Constraints.fixed(width, mapHeight))
        layout(width, height) {
            if (fullMap) panelInset = MapPanelInset(panelPlaceable.height.toDp(), resultsPanel)
            mapPlaceable.place(0, 0)
            panelPlaceable.place(0, height - panelPlaceable.height)
        }
    }
}

/**
 * Keeps a focused field whole inside the scrolling panel. A text field only scrolls its cursor into
 * view, so a landscape keyboard can leave its label or outline cut off. This repeats the request
 * whenever the keyboard height changes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.keepWholeInView(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        snapshotFlow { ime.getBottom(density) }.collect {
            // A user scroll cancels the request; keep listening for the next keyboard change.
            try {
                requester.bringIntoView()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }
    }
    return bringIntoViewRequester(requester).onFocusChanged { focused = it.hasFocus }
}

@Composable
private fun MeetupPanel(
    compactKeyboard: Boolean,
    content: @Composable ColumnScope.() -> Unit,
    action: (@Composable ColumnScope.() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
) {
    Surface(
        shape = MaterialTheme.shapes.large.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        // The panel is the one surface that lifts above the map.
        shadowElevation = 8.dp,
        modifier = Modifier.hideSideAndBottomEdges(),
    ) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(
                top = if (compactKeyboard) 0.dp else 12.dp,
                bottom = if (compactKeyboard) 2.dp else if (header != null) 8.dp else 16.dp,
            ),
        ) {
            if (!compactKeyboard) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally)
                        .padding(bottom = if (header != null) 4.dp else 12.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant, CircleShape),
                )
            }
            header?.invoke()
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            if (action != null) {
                Column(
                    Modifier.padding(start = 24.dp, end = 24.dp, top = if (compactKeyboard) 2.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = action,
                )
            }
        }
    }
}

/**
 * Draws the panel one border width past the window's sides and bottom, so only its top edge shows,
 * like the Stitch sheet's top-only border.
 */
private fun Modifier.hideSideAndBottomEdges() = layout { measurable, constraints ->
    val edge = 1.dp.roundToPx()
    if (!constraints.hasBoundedWidth) return@layout measurable.measure(constraints).run { layout(width, height) { place(0, 0) } }
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = constraints.minWidth + edge * 2,
            maxWidth = constraints.maxWidth + edge * 2,
            minHeight = if (constraints.minHeight > 0) constraints.minHeight + edge else 0,
            maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + edge else Constraints.Infinity,
        ),
    )
    layout(placeable.width - edge * 2, placeable.height - edge) { placeable.place(-edge, 0) }
}

@Composable
private fun MapBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    MapIconButton(R.drawable.ic_arrow_back, R.string.back, onClick, modifier.statusBarsPadding().padding(16.dp))
}

@Composable
private fun MapIconButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // A raised circle with a small shadow stays readable over any map tile; the outline separates it from a dark map.
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        IconButton(onClick = onClick) {
            Icon(painterResource(icon), contentDescription = stringResource(label))
        }
    }
}

@Composable
private fun BrandChip() {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_explore),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MaterialTheme.typography.titleLarge.fontFamily),
            )
        }
    }
}

@Composable
private fun ReplayMapControls(results: MeetupState.Results, onVisualize: () -> Unit, modifier: Modifier) {
    val enabled = results.replay == ReplayState.Off || results.replay == ReplayState.Failed
    val colors = MaterialTheme.colorScheme
    val maxWidth = if (LocalDensity.current.fontScale >= 1.3f) 328.dp else 264.dp
    Column(
        modifier.statusBarsPadding()
            .padding(start = 80.dp, top = 16.dp, end = 16.dp, bottom = LocalMapPanelInset.current.height)
            .widthIn(max = maxWidth),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The button keeps one size and label in every state; status appears in a separate note below it.
        Surface(
            onClick = onVisualize,
            enabled = enabled,
            shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerLowest,
            shadowElevation = 4.dp,
            border = BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier.testTag("visualize-button").semantics { role = Role.Button },
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_hub),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
                )
                Text(
                    stringResource(R.string.visualize_search),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                )
            }
        }
        if (results.replay != ReplayState.Off) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    if (results.replay == ReplayState.Loading) {
                        Busy(R.string.preparing_replay)
                    } else {
                        Text(
                            stringResource(if (results.replay == ReplayState.Failed) R.string.replay_failed else R.string.replay_playing),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag(
                                if (results.replay == ReplayState.Failed) "replay-failed" else "replay-playing",
                            ).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AreaCard(area: String, onChange: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.statusBarsPadding().padding(16.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_place), contentDescription = null, tint = MaterialTheme.colorScheme.primaryContainer)
            Text(area, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 12.dp))
            TextButton(onClick = onChange) { Text(stringResource(R.string.change_area)) }
        }
    }
}

@Composable
private fun ChoiceCard(
    @DrawableRes icon: Int,
    name: String,
    detail: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onSelect,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.surfaceContainerLowest else colors.surfaceContainerLow,
        border = if (selected) BorderStroke(2.dp, colors.primaryContainer) else null,
        modifier = modifier.fillMaxWidth().semantics { role = Role.RadioButton },
    ) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(40.dp)
                    .background(if (selected) colors.surfaceContainer else colors.surfaceContainerLowest, CircleShape)
                    .border(1.dp, if (selected) colors.surfaceContainer else colors.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = if (selected) colors.primaryContainer else colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(
                painterResource(if (selected) R.drawable.ic_check_circle else R.drawable.ic_radio_unchecked),
                contentDescription = null,
                tint = if (selected) colors.primaryContainer else colors.outline,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun FriendRow(
    index: Int,
    name: String,
    mode: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The dot matches this friend's map pin and route.
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(8.dp).background(replayColors[index % replayColors.size], CircleShape))
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            SecondaryText(mode)
        }
        trailing()
    }
}

@Composable
private fun <T> RowList(items: List<T>, row: @Composable (Int, T) -> Unit) {
    Column {
        items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
            row(index, item)
        }
    }
}

@Composable
private fun PinRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_place),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { SecondaryText(it) }
        }
        trailing?.invoke()
    }
}

@Composable
private fun PrimaryButton(
    @StringRes text: Int,
    onClick: () -> Unit,
    tag: String,
    enabled: Boolean = true,
    minHeight: Dp = 48.dp,
) = PrimaryButton(stringResource(text), onClick, tag, enabled, minHeight)

@Composable
private fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    tag: String,
    enabled: Boolean = true,
    minHeight: Dp = 48.dp,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        // onPrimaryContainer keeps AA contrast on the bright blue in both themes; disabled stays above 4.5:1.
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            disabledContainerColor = colors.surfaceContainerHigh,
            disabledContentColor = colors.onSurfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight).testTag(tag),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun SecondaryButton(@StringRes text: Int, onClick: () -> Unit, tag: String, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
    ) { Text(stringResource(text), style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun SectionLabel(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(text),
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SecondaryText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CategoryPicker(category: VenueCategory?, enabled: Boolean, onSelect: (VenueCategory?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(R.string.venue_category)
    val value = categoryName(category)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel(R.string.venue_category, Modifier.clearAndSetSemantics {})
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("category-picker").semantics {
                    contentDescription = label
                    stateDescription = value
                },
            ) {
                Text(value, modifier = Modifier.weight(1f).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
                Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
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
}

@Composable
private fun VenueCard(
    ranked: RankedVenue,
    friends: List<MeetupFriend>,
    street: String?,
    isWinner: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // The selected card is white, outlined and lifted; the others sit flat on the card fill.
    Surface(
        selected = selected,
        onClick = onSelect,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.surface else colors.surfaceContainer,
        border = if (selected) BorderStroke(2.dp, colors.primary) else null,
        shadowElevation = if (selected) 2.dp else 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("venue-${ranked.venue.id}").semantics { role = Role.RadioButton },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(ranked.venue.name, style = MaterialTheme.typography.titleLarge)
                    street?.let { SecondaryText(it) }
                }
                if (isWinner) {
                    Text(
                        stringResource(R.string.best_match),
                        modifier = Modifier.background(colors.surfaceContainer, MaterialTheme.shapes.extraSmall)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                    )
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                friends.zip(ranked.perFriendCosts).withIndex().chunked(2).forEach { trips ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        trips.forEach { (index, trip) ->
                            val (friend, seconds) = trip
                            Row(
                                Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).background(replayColors[index % replayColors.size], CircleShape))
                                Text(
                                    stringResource(R.string.friend_estimated_trip, friend.name, minutes(seconds)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        if (trips.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (ranked.hasLongTrip) {
                Text(
                    stringResource(R.string.long_trip_warning),
                    color = colors.error,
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
    Text(
        noticeMessage(notice, city),
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("notice").semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun noticeMessage(notice: MeetupNotice, city: City): String = when (notice) {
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

@Composable
internal fun StatusBanner(
    message: String,
    modifier: Modifier = Modifier,
    error: Boolean = true,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (error) colors.errorContainer else colors.surfaceContainerLow,
        contentColor = if (error) colors.onErrorContainer else colors.onSurfaceVariant,
        border = BorderStroke(1.dp, if (error) colors.error else colors.outlineVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (error) Icon(painterResource(R.drawable.ic_error), null, Modifier.size(20.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f, fill = false).testTag("notice")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (action != null) Box(Modifier.weight(1f, fill = false)) { action() }
        }
    }
}

@Composable
internal fun StatusAction(@StringRes label: Int, tag: String, onClick: () -> Unit) {
    TextButton(
        onClick,
        modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) {
        Text(stringResource(label))
    }
}

@Composable
private fun startLabel(start: StartPoint): String =
    start.label ?: stringResource(R.string.coordinates, start.point.latitude / 1e6, start.point.longitude / 1e6)

@StringRes
private fun areaDetail(city: City): Int = when (city) {
    City.BANDUNG -> R.string.area_bandung_detail
    City.JABODETABEK -> R.string.area_jabodetabek_detail
}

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

@DrawableRes
private fun modeIcon(mode: TravelMode): Int = when (mode) {
    TravelMode.CAR -> R.drawable.ic_directions_car
    TravelMode.MOTORBIKE -> R.drawable.ic_two_wheeler
    TravelMode.TRANSIT -> error("Transit is not offered in the road-mode demo")
}

@StringRes
private fun modeDetail(mode: TravelMode): Int = when (mode) {
    TravelMode.CAR -> R.string.mode_car_detail
    TravelMode.MOTORBIKE -> R.string.mode_motorbike_detail
    TravelMode.TRANSIT -> error("Transit is not offered in the road-mode demo")
}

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

@Composable
private fun tripRangeLabel(ranked: RankedVenue): String {
    val range = tripMinutes(ranked)
    return stringResource(R.string.trip_minutes_range, range.first, range.last)
}

/** Estimated trip minutes, rounded up so a displayed ETA never understates the estimate. */
private fun minutes(seconds: Long): Int = ((seconds + 59) / 60).toInt()

internal fun tripMinutes(ranked: RankedVenue): IntRange =
    minutes(ranked.perFriendCosts.min())..minutes(ranked.longestTrip)
