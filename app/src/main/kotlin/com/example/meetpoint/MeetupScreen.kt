package com.example.meetpoint

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
    val replay: ReplayDisplay? = null,
    val winningRoutes: String? = null,
    val friends: List<MeetupFriend> = emptyList(),
    val resultsExpanded: Boolean? = null,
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
    mapContent: MapContent = { scene, tapMap, selectVenue ->
        MeetupMap(
            scene, tapMap, selectVenue,
            onReplayFailed = model::replayFailed, onReplayFinished = model::replayFinished,
        )
    },
) {
    val screen = model.state.collectAsStateWithLifecycle().value
    val showingResults = screen is MeetupState.Results
    var venuesExpanded by rememberSaveable(showingResults) { mutableStateOf(false) }
    val scene = when (screen) {
        MeetupState.Home -> MapScene(city = null)
        is MeetupState.Friends -> MapScene(screen.city, friends = screen.friends)
        is MeetupState.Draft -> MapScene(screen.city, start = screen.start?.point)
        is MeetupState.Results -> {
            MapScene(
                screen.city, venues = screen.venues.map { it.venue }, selectedId = screen.selectedId,
                ranking = screen.busy, replay = (screen.replay as? ReplayState.Ready)?.display,
                winningRoutes = (screen.replay as? ReplayState.Finished)?.routes,
                friends = screen.friends, resultsExpanded = venuesExpanded,
            )
        }
    }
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
        maxPanelFraction = when (screen) {
            MeetupState.Home, is MeetupState.Friends -> 0.6f
            is MeetupState.Draft -> 0.72f
            is MeetupState.Results -> 0.75f
        },
        map = {
            mapContent(scene, model::tapMap, model::selectVenue)
            when (screen) {
                MeetupState.Home -> Unit
                is MeetupState.Friends -> AreaCard(cityName(screen.city), model::back, Modifier.align(Alignment.TopCenter))
                is MeetupState.Draft -> MapBackButton(model::back, Modifier.align(Alignment.TopStart))
                is MeetupState.Results -> {
                    MapBackButton(model::back, Modifier.align(Alignment.TopStart))
                    if (screen.venues.isNotEmpty()) {
                        ReplayMapControls(screen, model::setVisualize, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        },
        panel = { compactKeyboard ->
            when (screen) {
                MeetupState.Home -> HomePanel(model::selectArea, compactKeyboard)
                is MeetupState.Friends -> FriendsPanel(screen, model, compactKeyboard)
                is MeetupState.Draft -> DraftPanel(screen, model, requestLocation, compactKeyboard)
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
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.choose_area),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RowList(City.entries) { _, city ->
                PinRow(
                    cityName(city),
                    Modifier.clickable(role = Role.Button) { selectArea(city) }.testTag("city-${city.id}"),
                )
            }
        },
    )
}

@Composable
private fun FriendsPanel(screen: MeetupState.Friends, model: MeetupViewModel, compactKeyboard: Boolean) {
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Text(stringResource(R.string.friends_title), style = MaterialTheme.typography.titleLarge)
            RowList(screen.friends) { index, friend ->
                PinRow(
                    friend.name,
                    Modifier.clickable(role = Role.Button) { model.editFriend(index) },
                    subtitle = modeName(friend.origin.mode),
                ) {
                    IconButton(onClick = { model.removeFriend(index) }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.remove_friend, friend.name),
                        )
                    }
                }
            }
            if (screen.friends.size < 2) SecondaryText(stringResource(R.string.friends_empty))
            if (!screen.canAddFriend) SecondaryText(stringResource(R.string.friends_limit, MAX_FRIENDS))
        },
        action = {
            SecondaryButton(R.string.add_friend, model::openAddFriend, "open-add-friend", enabled = screen.canAddFriend)
            PrimaryButton(R.string.compare_venues, model::showResults, "compare-venues", enabled = screen.friends.size >= 2)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftPanel(
    draft: MeetupState.Draft,
    model: MeetupViewModel,
    requestLocation: () -> Unit,
    compactKeyboard: Boolean,
) {
    // Only saving locks the form; a search or location request is replaced by the next input.
    val editable = draft.operation != DraftOperation.SNAP
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        content = {
            Text(stringResource(R.string.add_friend), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = draft.name,
                onValueChange = { model.setName(it.take(NAME_LIMIT)) },
                label = { Text(stringResource(R.string.friend_name)) },
                singleLine = true,
                enabled = editable,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().keepWholeInView().testTag("friend-name"),
            )
            OutlinedTextField(
                value = draft.query,
                onValueChange = model::setQuery,
                label = { Text(stringResource(R.string.search_places)) },
                singleLine = true,
                enabled = editable,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { model.searchPlaces() }),
                trailingIcon = {
                    IconButton(onClick = model::searchPlaces, enabled = editable && draft.query.isNotBlank()) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.search))
                    }
                },
                modifier = Modifier.fillMaxWidth().keepWholeInView().testTag("place-query"),
            )
            RowList(draft.options) { index, option ->
                PinRow(
                    startLabel(option),
                    Modifier.clickable(enabled = editable, role = Role.Button) { model.chooseStart(option) }
                        .testTag("place-option-$index"),
                )
            }
            TextButton(
                onClick = requestLocation,
                enabled = editable,
                modifier = Modifier.heightIn(min = 48.dp).testTag("current-location"),
            ) {
                Icon(painterResource(R.drawable.ic_my_location), contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.current_location))
            }
            SecondaryText(stringResource(R.string.map_pick_hint))
            Column(Modifier.testTag("selected-start")) {
                SectionLabel(R.string.pick_start)
                draft.start?.let { Text(startLabel(it), style = MaterialTheme.typography.bodyLarge) }
            }
            SectionLabel(R.string.travel_mode)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                roadModes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = draft.mode == mode,
                        onClick = { model.setMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, roadModes.size, baseShape = MaterialTheme.shapes.medium),
                        enabled = editable,
                        modifier = Modifier.testTag("mode-${mode.name}"),
                    ) { Text(modeName(mode)) }
                }
            }
        },
        action = {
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
            // A landscape keyboard leaves room for one field; the shorter button keeps it whole.
            PrimaryButton(
                R.string.save_friend,
                model::addFriend,
                "save-friend",
                enabled = editable,
                minHeight = if (compactKeyboard) 48.dp else 56.dp,
            )
        },
    )
}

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
    val header: @Composable () -> Unit = { ResultsPanelHeader(results, expanded, setExpanded) }
    if (!expanded) {
        MeetupPanel(compactKeyboard, header = header, content = {})
        return
    }
    MeetupPanel(
        compactKeyboard = compactKeyboard,
        header = header,
        content = {
            CategoryPicker(results.category, enabled = !results.busy, onSelect = model::setCategory)
            if (results.venues.isNotEmpty()) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    results.venues.forEach { ranked ->
                        VenueCard(
                            ranked,
                            results.friends,
                            results.venueStreets[ranked.venue.id],
                            selected = ranked.venue.id == results.selectedId,
                            onSelect = { model.selectVenue(ranked.venue.id) },
                        )
                    }
                }
            }
        },
        action = {
            if (results.busy) Busy(R.string.ranking_venues)
            results.notice?.let { notice ->
                NoticeText(notice, results.city)
                when (notice) {
                    MeetupNotice.NO_REACHABLE_VENUE -> SecondaryButton(R.string.edit_friends, model::back, "edit-friends")
                    MeetupNotice.LOAD_FAILED -> SecondaryButton(R.string.try_again, model::retryResults, "try-again")
                    else -> Unit
                }
            }
            if (selected != null) {
                Text(
                    selected.venue.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                PrimaryButton(R.string.directions, { openDirections(selected.venue.point) }, "directions")
            }
        },
    )
}

@Composable
private fun ResultsPanelHeader(
    results: MeetupState.Results,
    expanded: Boolean,
    setExpanded: (Boolean) -> Unit,
) {
    val action = stringResource(if (expanded) R.string.hide_venues else R.string.show_venues)
    val winner = if (expanded) null else results.venues.firstOrNull()?.venue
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
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                winner?.name ?: stringResource(if (results.busy && !expanded) R.string.ranking_venues else R.string.compare_venues),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            winner?.let { results.venueStreets[it.id] }?.let { street ->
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
    map: @Composable BoxScope.() -> Unit,
    panel: @Composable (compactKeyboard: Boolean) -> Unit,
    modifier: Modifier,
    resultsPanel: ResultsPanelContent?,
) = BoxWithConstraints(modifier) {
    val fullMap = resultsPanel != null
    val ime = WindowInsets.ime
    val statusBars = WindowInsets.statusBars
    val density = LocalDensity.current
    val windowHeight = constraints.maxHeight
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
                    Box(Modifier.fillMaxSize(), content = map)
                }
            },
            {
                if (fullMap) {
                    Box(propagateMinConstraints = true) {
                        panel(compactKeyboard)
                    }
                } else {
                    panel(compactKeyboard)
                }
            },
        ),
    ) { (mapParts, panelParts), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val imeBottom = ime.getBottom(this).coerceAtMost(height)
        val visibleHeight = height - imeBottom
        val fractionLimit = (visibleHeight * maxPanelFraction).roundToInt()
        val mapControlsSpace = statusBars.getTop(this) + 132.dp.roundToPx()
        val resultsLimit = (visibleHeight - mapControlsSpace).coerceAtLeast(visibleHeight / 2)
        val visibleLimit = if (compactKeyboard) {
            maxOf(fractionLimit, visibleHeight - statusBars.getTop(this))
        } else {
            if (fullMap) minOf(fractionLimit, resultsLimit) else fractionLimit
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
        // The panel is the one surface that lifts above the map.
        shadowElevation = 8.dp,
    ) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(
                top = if (header != null || compactKeyboard) 0.dp else 24.dp,
                bottom = if (compactKeyboard) 2.dp else if (header != null) 8.dp else 16.dp,
            ),
        ) {
            header?.invoke()
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            if (action != null) {
                Column(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = if (compactKeyboard) 2.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = action,
                )
            }
        }
    }
}

@Composable
private fun MapBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    // A raised circle with a small shadow stays readable over any map tile; the outline separates it from a dark map.
    Surface(
        shape = CircleShape,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.statusBarsPadding().padding(16.dp),
    ) {
        IconButton(onClick = onClick) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReplayMapControls(results: MeetupState.Results, onToggle: (Boolean) -> Unit, modifier: Modifier) {
    val enabled = results.replay != ReplayState.Off
    Surface(
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.statusBarsPadding()
            .padding(start = 80.dp, top = 16.dp, end = 16.dp, bottom = LocalMapPanelInset.current.height + 40.dp)
            .widthIn(max = 264.dp),
    ) {
        Column {
            Row(
                Modifier.testTag("visualize-toggle")
                    .toggleable(value = enabled, role = Role.Switch, onValueChange = onToggle)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.visualize_search),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Switch(checked = enabled, onCheckedChange = null)
            }
            if (enabled) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                ) {
                    when (results.replay) {
                        ReplayState.Off -> Unit
                        ReplayState.Loading -> Busy(R.string.preparing_replay)
                        ReplayState.Failed -> Text(
                            stringResource(R.string.replay_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        is ReplayState.Ready, is ReplayState.Finished -> FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            results.friends.forEachIndexed { index, friend ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(10.dp).background(replayColors[index % replayColors.size], CircleShape))
                                    Text(friend.name, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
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
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.statusBarsPadding().padding(16.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_place), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(area, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 12.dp))
            TextButton(onClick = onChange) { Text(stringResource(R.string.change_area)) }
        }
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
    minHeight: Dp = 56.dp,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight).testTag(tag),
    ) { Text(stringResource(text)) }
}

@Composable
private fun SecondaryButton(@StringRes text: Int, onClick: () -> Unit, tag: String, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag),
    ) { Text(stringResource(text)) }
}

@Composable
private fun SectionLabel(@StringRes text: Int) {
    Text(
        stringResource(text),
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
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("category-picker"),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.venue_category), style = MaterialTheme.typography.labelMedium)
                Text(categoryName(category), style = MaterialTheme.typography.bodyLarge)
            }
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

@Composable
private fun VenueCard(ranked: RankedVenue, friends: List<MeetupFriend>, street: String?, selected: Boolean, onSelect: () -> Unit) {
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
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                ranked.venue.name,
                style = MaterialTheme.typography.titleLarge,
            )
            street?.let { SecondaryText(it) }
            friends.zip(ranked.perFriendCosts).forEach { (friend, seconds) ->
                SecondaryText(stringResource(R.string.friend_estimated_trip, friend.name, minutes(seconds)))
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
