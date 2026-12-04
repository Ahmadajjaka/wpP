package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import com.example.ui.navigation.MamoAppRoot
import com.example.ui.viewmodel.MamoViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MamoViewModel by viewModels()

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val incomingUri = if (intent?.action == Intent.ACTION_VIEW) intent.data else null

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            MamoAppRoot(
                viewModel = viewModel,
                widthSizeClass = windowSizeClass.widthSizeClass,
                incomingUri = incomingUri
            )
        }
    }
}
