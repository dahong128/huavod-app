package com.huavod.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.huavod.app.data.HistoryStore
import com.huavod.app.player.PlayerActivity
import com.huavod.app.ui.components.AccentRed
import com.huavod.app.ui.components.BgDark
import com.huavod.app.ui.components.BgSurface

class MainActivity : ComponentActivity() {
    private lateinit var historyStore: HistoryStore
    private var mainViewModelRef: MainViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        historyStore = HistoryStore(applicationContext)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentRed,
                    background = BgDark,
                    surface = BgSurface
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    val navController = rememberNavController()
                    val mainViewModel: MainViewModel = viewModel()
                    mainViewModelRef = mainViewModel
                    val store = remember { historyStore }

                    LaunchedEffect(Unit) {
                        mainViewModel.refreshHistory(store)
                    }

                    NavHost(navController = navController, startDestination = "main") {
                        composable("main") {
                            LaunchedEffect(Unit) { mainViewModel.refreshHistory(store) }
                            MainScreen(
                                viewModel = mainViewModel,
                                onOpenDetail = { id -> navController.navigate("detail/$id") }
                            )
                        }
                        composable(
                            route = "detail/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val vodId = backStackEntry.arguments?.getString("id") ?: return@composable
                            DetailScreen(
                                vodId = vodId,
                                historyStore = store,
                                onBack = { navController.popBackStack() },
                                onPlay = { id, title, poster, sid, nid, epName, source ->
                                    store.save(id, title, poster, sid, nid, epName)
                                    val intent = Intent(this@MainActivity, PlayerActivity::class.java).apply {
                                        putExtra("vodId", id)
                                        putExtra("title", title)
                                        putExtra("poster", poster)
                                        putExtra("sid", sid)
                                        putExtra("nid", nid)
                                        putStringArrayListExtra("epNames", ArrayList(source.episodes.map { it.name }))
                                        putExtra("epNids", source.episodes.map { it.nid }.toIntArray())
                                    }
                                    startActivity(intent)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::historyStore.isInitialized) {
            mainViewModelRef?.refreshHistory(historyStore)
        }
    }
}
