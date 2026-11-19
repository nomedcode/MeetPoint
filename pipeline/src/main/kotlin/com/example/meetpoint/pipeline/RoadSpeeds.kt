package com.example.meetpoint.pipeline

import com.example.meetpoint.engine.data.RoadGraph
import kotlin.math.roundToInt

internal object RoadSpeeds {
    const val CONGESTION_MULTIPLIER = 1.44
    private val motorRoads = setOf(
        "motorway", "trunk", "primary", "secondary", "tertiary",
        "unclassified", "residential", "living_street", "service", "road", "track",
    )
    private val otherRoads = setOf("pedestrian", "footway", "steps", "path", "cycleway", "bridleway", "corridor")
    private val carAccess = listOf("motorcar", "motor_vehicle", "vehicle", "access")
    private val motorbikeAccess = listOf("motorcycle", "motor_vehicle", "vehicle", "access")
    private val footAccess = listOf("foot", "access")
    private val allowed = setOf("yes", "permissive", "designated", "official")
    private val denied = setOf(
        "no", "private", "destination", "customers", "delivery", "agricultural", "forestry", "emergency",
        "use_sidepath",
    )
    private val motorBarriers = setOf("bollard", "block", "cycle_barrier", "stile", "turnstile", "kissing_gate")

    fun nodeAccess(tags: Map<String, String>): Int {
        if (tags.isEmpty()) return 7
        val motorAllowed = tags["barrier"] !in motorBarriers
        return (if (hasAccess(tags, carAccess, null, motorAllowed)) 1 else 0) +
            (if (hasAccess(tags, motorbikeAccess, null, motorAllowed)) 2 else 0) +
            (if (hasAccess(tags, footAccess, null, true)) 4 else 0)
    }

    fun profile(tags: Map<String, String>): RoadProfile? {
        val road = tags["highway"]?.removeSuffix("_link") ?: return null
        if (road !in motorRoads && road !in otherRoads || tags["area"] == "yes") return null
        val (car, motorbike) = when (road) {
            "motorway" -> 80 to 0
            "trunk" -> 60 to 45
            "primary" -> 45 to 40
            "secondary" -> 35 to 35
            "tertiary" -> 30 to 30
            else -> 20 to 20
        }
        val impliedDirection = if (tags["junction"] == "roundabout" || tags["highway"] == "motorway") 1 else 0
        val roadDirection = direction(tags["oneway"]) ?: impliedDirection
        val carDirection = modeDirection(tags, carAccess, roadDirection)
        val motorbikeDirection = modeDirection(tags, motorbikeAccess, roadDirection)
        val walkDirection = direction(tags["oneway:foot"]) ?: if (road == "steps") roadDirection else 0
        fun rates(forward: Boolean): Rates {
            val suffix = if (forward) "forward" else "backward"
            val limit = speedLimit(tags["maxspeed:$suffix"]) ?: speedLimit(tags["maxspeed"])
            val motorbikeLimit = speedLimit(tags["maxspeed:motorcycle:$suffix"])
                ?: speedLimit(tags["maxspeed:motorcycle"]) ?: limit
            val canDrive = permits(carDirection, forward) && hasAccess(tags, carAccess, suffix, road in motorRoads)
            val canRide = motorbike > 0 && tags["motorcycle"] != "no" && permits(motorbikeDirection, forward) &&
                hasAccess(tags, motorbikeAccess, suffix, road in motorRoads)
            val canWalk = road != "motorway" && road != "trunk" && permits(walkDirection, forward) &&
                hasAccess(tags, footAccess, suffix, road != "cycleway" && road != "bridleway")
            return Rates(
                if (canDrive) minOf(car.toDouble(), limit ?: Double.MAX_VALUE) else 0.0,
                if (canRide) minOf(motorbike.toDouble(), motorbikeLimit ?: Double.MAX_VALUE) else 0.0,
                if (canWalk) 4.5 else 0.0,
            )
        }
        val profile = RoadProfile(rates(true), rates(false))
        return profile.takeIf { it.forward.usable || it.backward.usable }
    }

    private fun hasAccess(
        tags: Map<String, String>,
        keys: List<String>,
        suffix: String?,
        defaultAllowed: Boolean,
    ): Boolean {
        for (key in keys) {
            val access = suffix?.let { tags["$key:$it"] } ?: tags[key]
            if (access in allowed) return true
            if (access in denied) return false
        }
        return defaultAllowed
    }

    private fun direction(tag: String?): Int? = when (tag) {
        "yes", "1", "true" -> 1
        "-1" -> -1
        "no", "0", "false" -> 0
        "alternating", "reversible" -> 2
        else -> null
    }

    private fun modeDirection(tags: Map<String, String>, keys: List<String>, default: Int): Int {
        for (key in keys) direction(tags["oneway:$key"])?.let { return it }
        return default
    }

    private fun permits(direction: Int, forward: Boolean): Boolean =
        direction == 0 || direction == if (forward) 1 else -1

    private fun speedLimit(tag: String?): Double? {
        if (tag == null) return null
        val value = tag.trim()
        val speed = if (value.endsWith(" mph")) {
            value.removeSuffix(" mph").toDoubleOrNull()?.times(1.609_344)
        } else {
            value.removeSuffix(" km/h").toDoubleOrNull()
        }
        return speed?.takeIf { it in 1.0..300.0 }
    }
}

internal data class RoadProfile(val forward: Rates, val backward: Rates)

internal data class Rates(val car: Double, val motorbike: Double, val walk: Double) {
    val usable: Boolean get() = car > 0 || motorbike > 0 || walk > 0

    fun travelTime(metres: Double, congestion: Double): TravelTimes = TravelTimes(
        seconds(metres, car, congestion), seconds(metres, motorbike, congestion), seconds(metres, walk, 1.0),
    )

    private fun seconds(metres: Double, speed: Double, multiplier: Double): Int =
        if (speed == 0.0) RoadGraph.BLOCKED else (metres * 3.6 * multiplier / speed).roundToInt().coerceAtLeast(1)
}

internal data class TravelTimes(val car: Int, val motorbike: Int, val walk: Int) {
    val accessMask: Int get() = (if (car > 0) 1 else 0) +
        (if (motorbike > 0) 2 else 0) + (if (walk > 0) 4 else 0)

    operator fun plus(other: TravelTimes): TravelTimes =
        TravelTimes(add(car, other.car), add(motorbike, other.motorbike), add(walk, other.walk))

    fun withAccess(mask: Int): TravelTimes = if (mask == 7) this else TravelTimes(
        if (mask and 1 != 0) car else RoadGraph.BLOCKED,
        if (mask and 2 != 0) motorbike else RoadGraph.BLOCKED,
        if (mask and 4 != 0) walk else RoadGraph.BLOCKED,
    )

    private fun add(left: Int, right: Int): Int =
        if (left == RoadGraph.BLOCKED || right == RoadGraph.BLOCKED) RoadGraph.BLOCKED
        else Math.addExact(left, right)
}
