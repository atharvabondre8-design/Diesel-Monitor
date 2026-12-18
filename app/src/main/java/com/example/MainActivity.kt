package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.data.AppDatabase
import com.example.data.AppRepository
import com.example.ui.DieselApp
import com.example.ui.DieselViewModel
import com.example.ui.DieselViewModelFactory
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    // Initialize Room Database, repositories, and ViewModel
    val database = AppDatabase.getDatabase(applicationContext)
    val repository = AppRepository(
        busDao = database.busDao(),
        userDao = database.userDao(),
        dieselEntryDao = database.dieselEntryDao(),
        auditLogDao = database.auditLogDao()
    )
    val factory = DieselViewModelFactory(repository)
    val viewModel: DieselViewModel by viewModels { factory }

    setContent {
      MyApplicationTheme {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background
        ) {
          DieselApp(viewModel = viewModel)
        }
      }
    }
  }
}
