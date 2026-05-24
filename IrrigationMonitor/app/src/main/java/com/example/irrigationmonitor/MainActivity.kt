package com.example.irrigationmonitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.irrigationmonitor.ui.theme.IrrigationTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MqttViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IrrigationTheme {
                IrrigationDashboard(viewModel)
            }
        }
    }
}
