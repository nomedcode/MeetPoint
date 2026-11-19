package com.example.meetpoint.pipeline

import com.example.meetpoint.engine.data.City
import com.example.meetpoint.engine.data.CityData
import com.example.meetpoint.engine.data.CityFiles
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.system.exitProcess

private const val USAGE = "roads --city <bandung|jabodetabek> --pbf <path> --out <directory>"

fun main(args: Array<String>) {
    exitProcess(runCommand(args, System.out, System.err))
}

internal fun runCommand(args: Array<String>, out: PrintStream, errors: PrintStream): Int {
    return try {
        val data = generateRoads(args)
        out.println(
            "${data.city.id}: ${data.roads.nodeCount} nodes, ${data.roads.edgeCount} directed edges, " +
                "${data.venues.size} venues, ${data.places.size} places",
        )
        0
    } catch (error: IllegalArgumentException) {
        errors.println(error.message)
        1
    } catch (error: IOException) {
        errors.println("Could not generate city assets: ${error.message}")
        1
    }
}

internal fun generateRoads(args: Array<String>): CityData {
    require(args.size == 7 && args[0] == "roads") { USAGE }
    val options = args.drop(1).chunked(2).associate { it[0] to it[1] }
    require(options.keys == setOf("--city", "--pbf", "--out") && options.values.none { it.isBlank() }) { USAGE }
    val city = requireNotNull(City.fromId(options.getValue("--city"))) { "Unknown city" }
    val input = Path.of(options.getValue("--pbf"))
    val output = Path.of(options.getValue("--out"))
    require(Files.isRegularFile(input)) { "PBF input must be a regular file" }
    val data = OsmImporter.import(city, input)
    Files.createDirectories(output)
    val staging = Files.createDirectory(output.resolve(".meetpoint-staging"))
    val generated = mutableListOf<String>()
    var failure: Throwable? = null
    try {
        CityFiles.write(data) { name ->
            generated.add(name)
            Files.newOutputStream(staging.resolve(name))
        }
        replaceAssets(input, output, staging, generated)
    } catch (error: Throwable) {
        failure = error
        throw error
    } finally {
        if (failure !is AssetRecoveryException) {
            try {
                for (name in generated) {
                    Files.deleteIfExists(staging.resolve(name))
                    Files.deleteIfExists(staging.resolve("$name.previous"))
                }
                Files.deleteIfExists(staging)
            } catch (cleanup: IOException) {
                if (failure == null) throw cleanup else failure.addSuppressed(cleanup)
            }
        }
    }
    return data
}

private fun replaceAssets(input: Path, output: Path, staging: Path, filenames: List<String>) {
    val backups = mutableSetOf<String>()
    for (name in filenames) {
        val destination = output.resolve(name)
        if (Files.exists(destination, NOFOLLOW_LINKS)) {
            require(Files.isRegularFile(destination, NOFOLLOW_LINKS) && !Files.isSameFile(input, destination)) {
                "Cannot replace $destination"
            }
            Files.copy(destination, staging.resolve("$name.previous"))
            backups.add(name)
        }
    }
    val installed = mutableListOf<String>()
    try {
        for (name in filenames) {
            replaceFile(staging.resolve(name), output.resolve(name))
            installed.add(name)
        }
    } catch (error: Exception) {
        var restoreFailed = false
        for (name in installed.asReversed()) {
            try {
                if (name in backups) replaceFile(staging.resolve("$name.previous"), output.resolve(name))
                else Files.deleteIfExists(output.resolve(name))
            } catch (rollback: Exception) {
                error.addSuppressed(rollback)
                restoreFailed = true
            }
        }
        if (restoreFailed) throw AssetRecoveryException(staging, error)
        throw error
    }
}

private class AssetRecoveryException(staging: Path, cause: Exception) :
    IOException("Could not restore all original assets. Recovery files are at $staging", cause)

private fun replaceFile(source: Path, target: Path) {
    Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING)
}
