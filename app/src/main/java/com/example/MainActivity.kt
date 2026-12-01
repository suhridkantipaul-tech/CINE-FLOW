package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.CineFlowViewModel
import com.example.ui.MainScreen
import com.example.ui.theme.CineFlowTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CineFlowTheme {
                val cineFlowViewModel: CineFlowViewModel = viewModel()
                MainScreen(viewModel = cineFlowViewModel)
            }
        }
    }
}
