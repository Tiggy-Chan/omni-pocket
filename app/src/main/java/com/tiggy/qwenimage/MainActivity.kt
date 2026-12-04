package com.tiggy.qwenimage

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tiggy.qwenimage.data.AppLanguageManager
import com.tiggy.qwenimage.engine.LocalInferenceCoordinator
import com.tiggy.qwenimage.ui.LocalOmniPalette
import com.tiggy.qwenimage.ui.OmniColors
import com.tiggy.qwenimage.ui.OmniTheme
import com.tiggy.qwenimage.ui.ProvideOmniLocalization
import com.tiggy.qwenimage.ui.QwenApp

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val selected = AppLanguageManager.current(newBase)
        super.attachBaseContext(AppLanguageManager.localizedContext(newBase, selected))
    }

    private val inferenceCoordinator: LocalInferenceCoordinator
        get() = LocalInferenceCoordinator.shared
    private val viewModel: QwenViewModel by viewModels {
        appFactory { QwenViewModel(application, inferenceCoordinator) }
    }
    private val llmViewModel: LlmViewModel by viewModels {
        appFactory { LlmViewModel(application, inferenceCoordinator) }
    }
    private val decisionViewModel: DecisionViewModel by viewModels {
        appFactory { DecisionViewModel(application, inferenceCoordinator) }
    }
    private val hubViewModel: ModelHubViewModel by viewModels {
        appFactory { ModelHubViewModel(application) }
    }
    private val kbViewModel: KnowledgeBaseViewModel by viewModels {
        appFactory { KnowledgeBaseViewModel(application, inferenceCoordinator) }
    }
    private val speechViewModel: SpeechViewModel by viewModels {
        appFactory { SpeechViewModel(application, inferenceCoordinator) }
    }
    private val transcribeViewModel: TranscribeViewModel by viewModels {
        appFactory { TranscribeViewModel(application) }
    }
    private val ocrViewModel: OcrViewModel by viewModels {
        appFactory { OcrViewModel(application) }
    }
    private val imageEnhanceViewModel: ImageEnhanceViewModel by viewModels {
        appFactory { ImageEnhanceViewModel(application) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLanguageManager.current(this)
        enableEdgeToEdge()
        setContent {
            val appState by viewModel.state.collectAsStateWithLifecycle()
            val appLanguage by AppLanguageManager.language.collectAsStateWithLifecycle()
            ProvideOmniLocalization(appLanguage) {
                OmniTheme(appState.themeMode) {
                    val dark = LocalOmniPalette.current.dark
                    SideEffect {
                        WindowInsetsControllerCompat(window, window.decorView).apply {
                            isAppearanceLightStatusBars = !dark
                            isAppearanceLightNavigationBars = !dark
                        }
                    }
                    Surface(modifier = Modifier.fillMaxSize(), color = OmniColors.Background) {
                        QwenApp(
                            viewModel = viewModel,
                            llmViewModel = llmViewModel,
                            decisionViewModel = decisionViewModel,
                            hubViewModel = hubViewModel,
                            kbViewModel = kbViewModel,
                            speechViewModel = speechViewModel,
                            transcribeViewModel = transcribeViewModel,
                            ocrViewModel = ocrViewModel,
                            imageEnhanceViewModel = imageEnhanceViewModel
                        )
                    }
                }
            }
        }
    }
}

private inline fun <reified T : ViewModel> appFactory(crossinline create: () -> T) =
    object : ViewModelProvider.Factory {
        override fun <U : ViewModel> create(modelClass: Class<U>): U {
            require(modelClass.isAssignableFrom(T::class.java)) { "未知 ViewModel：${modelClass.name}" }
            @Suppress("UNCHECKED_CAST")
            return create() as U
        }
    }
