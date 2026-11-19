package com.example.meetpoint

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.meetpoint.engine.data.PointE6
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val locationPermissions =
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private lateinit var model: MeetupViewModel

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        grants -> if (grants.values.any { it }) model.useCurrentLocation() else model.locationDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val factory = viewModelFactory { initializer { MeetupViewModel(AppContainer(applicationContext)) } }
        model = ViewModelProvider(this, factory)[MeetupViewModel::class.java]
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MeetupScreen(
                        model,
                        requestLocation = ::requestLocation,
                        openDirections = ::openDirections,
                        modifier = Modifier.safeDrawingPadding(),
                    )
                }
            }
        }
    }

    private fun requestLocation() {
        if (locationPermissions.any(::hasPermission)) {
            model.useCurrentLocation()
        } else {
            permissionRequest.launch(locationPermissions)
        }
    }

    private fun openDirections(point: PointE6) {
        val destination = String.format(Locale.ROOT, "%.6f,%.6f", point.latitude / 1e6, point.longitude / 1e6)
        val uri = Uri.Builder()
            .scheme("https")
            .authority("www.google.com")
            .path("/maps/dir/")
            .appendQueryParameter("api", "1")
            .appendQueryParameter("destination", destination)
            .build()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.directions_unavailable, Toast.LENGTH_SHORT).show()
        }
    }
}
