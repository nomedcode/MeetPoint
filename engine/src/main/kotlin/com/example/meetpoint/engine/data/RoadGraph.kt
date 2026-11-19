package com.example.meetpoint.engine.data

/**
 * Compressed sparse row graph. Geometry arrays contain the interior points of each directed edge.
 * The endpoints are the source and target node coordinates.
 */
class RoadGraph(
    val latitudes: IntArray,
    val longitudes: IntArray,
    val offsets: IntArray,
    val targets: IntArray,
    val metres: IntArray,
    val carSeconds: IntArray,
    val motorbikeSeconds: IntArray,
    val walkSeconds: IntArray,
    val geometryOffsets: IntArray,
    val geometryLatitudes: IntArray,
    val geometryLongitudes: IntArray,
) {
    val nodeCount: Int get() = latitudes.size
    val edgeCount: Int get() = targets.size

    fun point(node: Int): PointE6 = PointE6(latitudes[node], longitudes[node])

    fun edgesFrom(node: Int): IntRange = offsets[node] until offsets[node + 1]

    internal fun validate(city: City) {
        require(longitudes.size == nodeCount && offsets.size == nodeCount + 1) { "Invalid road node arrays" }
        require(
            metres.size == edgeCount && carSeconds.size == edgeCount && motorbikeSeconds.size == edgeCount &&
                walkSeconds.size == edgeCount && geometryOffsets.size == edgeCount + 1,
        ) { "Invalid road edge arrays" }
        require(geometryLatitudes.size == geometryLongitudes.size) { "Invalid road geometry arrays" }
        validateOffsets(offsets, edgeCount)
        validateOffsets(geometryOffsets, geometryLatitudes.size)
        for (node in latitudes.indices) {
            require(city.contains(latitudes[node], longitudes[node])) { "Road node outside ${city.id}" }
        }
        for (edge in targets.indices) {
            require(targets[edge] in latitudes.indices && metres[edge] > 0) { "Invalid road edge" }
            val car = carSeconds[edge]
            val motorbike = motorbikeSeconds[edge]
            val walk = walkSeconds[edge]
            require(validCost(car) && validCost(motorbike) && validCost(walk)) { "Invalid road travel time" }
            require(car > 0 || motorbike > 0 || walk > 0) { "Road edge is blocked in every mode" }
        }
        for (point in geometryLatitudes.indices) {
            require(city.contains(geometryLatitudes[point], geometryLongitudes[point])) {
                "Road geometry outside ${city.id}"
            }
        }
    }

    private fun validateOffsets(values: IntArray, end: Int) {
        require(values.first() == 0 && values.last() == end) { "Invalid road offsets" }
        for (index in 1 until values.size) {
            require(values[index] >= values[index - 1]) { "Invalid road offset order" }
        }
    }

    private fun validCost(seconds: Int): Boolean = seconds == BLOCKED || seconds > 0

    companion object {
        const val BLOCKED = -1
    }
}
