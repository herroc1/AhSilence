package com.bted.ahsilence

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.bted.ahsilence.presentation.ControlViewModel
import com.bted.ahsilence.ui.screen.DashboardScreen
import com.bted.ahsilence.ui.theme.AhSilenceTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ControlViewModel by viewModels()
    private fun granted() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.resume(granted())
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            AhSilenceTheme {
                val s by viewModel.state.collectAsState()
                DashboardScreen(s, viewModel, { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) })
            }
        }
        if (!granted()) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    override fun onStart() { super.onStart(); viewModel.resume(granted()) }
    override fun onStop() { viewModel.pause(); super.onStop() }
}
