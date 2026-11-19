package com.example.meetpoint.engine.search

import com.example.meetpoint.engine.data.Place

class PlaceSearch(private val places: List<Place>) {
    fun find(query: String): List<Place> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return places.filter { it.name.contains(term, ignoreCase = true) }.sortedWith(
            compareBy<Place>(
                { !it.name.equals(term, ignoreCase = true) },
                { !it.name.startsWith(term, ignoreCase = true) },
                { it.name.lowercase() },
                { it.point.latitude },
                { it.point.longitude },
                { it.node },
            ),
        )
    }
}
