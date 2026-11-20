package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.Place

/** OSM maps one station or mall as several named features, so same-name places this close are one result. */
private const val SAME_PLACE_METRES = 300.0

/** Any two points within [SAME_PLACE_METRES] differ by less than this much latitude (about 2,698 units). */
private const val SAME_PLACE_LATITUDE_E6 = 2_700

class PlaceSearch(private val places: List<Place>) {
    fun find(query: String): List<Place> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        val matches = places.filter { it.name.contains(term, ignoreCase = true) }.sortedWith(
            compareBy<Place>(
                { !it.name.equals(term, ignoreCase = true) },
                { !it.name.startsWith(term, ignoreCase = true) },
                { it.name.lowercase() },
                { it.point.latitude },
                { it.point.longitude },
                { it.node },
            ),
        )
        // Same names are adjacent and sorted by latitude, so only the current name's recent kept places can be close.
        val kept = ArrayList<Place>(matches.size)
        var nameStart = 0
        for (place in matches) {
            if (nameStart < kept.size && kept[nameStart].name.lowercase() != place.name.lowercase()) nameStart = kept.size
            val nearSameName = (kept.lastIndex downTo nameStart).asSequence()
                .map(kept::get)
                .takeWhile { place.point.latitude - it.point.latitude < SAME_PLACE_LATITUDE_E6 }
                .any { it.point.metresTo(place.point) < SAME_PLACE_METRES }
            if (!nearSameName) kept += place
        }
        return kept
    }
}
