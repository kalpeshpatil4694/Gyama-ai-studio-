package com.gyama.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gyama.app.ui.navigation.GyamaAppShell
import com.gyama.app.ui.theme.GyamaTheme
import com.gyama.app.ui.viewmodel.AiProviderViewModel
import com.gyama.app.ui.viewmodel.GyamaViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as GyamaApplication
        val factory = GyamaViewModel.Factory(
            repository = app.repository,
            settingsRepository = app.settingsRepository,
            expansionRegistry = app.expansionRegistry,
            productFactoryRepository = app.productFactoryRepository,
            factoryWorkScheduler = app.factoryWorkScheduler,
            apiKeyManager = app.apiKeyManager,
            environmentProbe = app.environmentProbe
        )
        val aiFactory = AiProviderViewModel.Factory(
            repository = app.aiProviderRepository
        )

        setContent {
            val viewModel: GyamaViewModel = viewModel(factory = factory)
            val aiViewModel: AiProviderViewModel = viewModel(factory = aiFactory)
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            GyamaTheme(darkTheme = uiState.settings.darkTheme) {
                GyamaAppShell(viewModel = viewModel, aiViewModel = aiViewModel)
            }
        }
    }
}
