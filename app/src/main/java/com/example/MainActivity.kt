package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.navigation.TagSyncApp
import com.example.ui.theme.ProvideAppLanguage
import com.example.ui.theme.TagSyncTheme
import com.example.ui.viewmodel.LibraryViewModel

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val viewModel: LibraryViewModel = viewModel()
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()
      ProvideAppLanguage(language = uiState.preferences.appLanguage) { isPersian ->
        TagSyncTheme(isPersian = isPersian) {
          TagSyncApp(viewModel = viewModel)
        }
      }
    }
  }
}
