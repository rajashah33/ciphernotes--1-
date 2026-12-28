package com.example

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.NotesViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.editor.EditorScreen
import com.example.ui.home.HomeScreen
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : FragmentActivity() {
    private lateinit var notesViewModel: NotesViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val notesViewModel: NotesViewModel = viewModel()
            this.notesViewModel = notesViewModel
            val isDarkMode by notesViewModel.isDarkMode.collectAsState()
            val isDriveConnected by notesViewModel.isGoogleDriveConnected.collectAsState()
            val hasPinSet by notesViewModel.hasPinSet.collectAsState()

            MyApplicationTheme(darkTheme = isDarkMode) {
                val navController = rememberNavController()
                
                // Show floating operations notifications using toast systems
                LaunchedEffect(Unit) {
                    notesViewModel.statusMessage.collect { msg ->
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = if (isDriveConnected) "auth" else "onboarding",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        composable("onboarding") {
                            OnboardingScreen(
                                viewModel = notesViewModel,
                                onNavigateToAuth = {
                                    navController.navigate("auth") {
                                        popUpTo("onboarding") { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable("auth") {
                            AuthScreen(
                                viewModel = notesViewModel,
                                onNavigateToHome = {
                                    navController.navigate("home") {
                                        popUpTo("auth") { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable("home") {
                            HomeScreen(
                                viewModel = notesViewModel,
                                onNavigateToEditor = {
                                    navController.navigate("editor")
                                }
                            )
                        }

                        composable("editor") {
                            EditorScreen(
                                viewModel = notesViewModel,
                                onNavigateBack = {
                                    navController.popBackStack()
                                    // Lock session text properties on return
                                }
                            )
                        }
                    }
                }
            }
        }

    }
}
