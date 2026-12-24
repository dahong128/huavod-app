package com.huavod.tv.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.darkColorScheme
import com.huavod.tv.data.HistoryStore
import com.huavod.tv.player.PlayerActivity

class MainActivity : ComponentActivity() {
    private lateinit var historyStore: HistoryStore
    private var mainViewModelRef: MainViewModel? = null

    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        historyStore = HistoryStore(applicationContext)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
                    val mainViewModel: MainViewModel = viewModel()
                    mainViewModelRef = mainViewModel
                    val store = remember { historyStore }

                    LaunchedEffect(Unit) {
                        mainViewModel.refreshHistory(store)
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "main"
                    ) {
                        composable("main") {
                            LaunchedEffect(Unit) {
                                mainViewModel.refreshHistory(store)
                            }
                            MainScreen(
                                viewModel = mainViewModel,
                                onOpenDetail = { id ->
                                    navController.navigate("detail/$id")
                                }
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
                                onPlay = { id, title, poster, sid, nid, epName, source ->
                                    store.save(
                                        id = id,
                                        title = title,
                                        poster = poster,
                                        sid = sid,
                                        nid = nid,
                                        epName = epName
                                    )
                                    val epNames = ArrayList(source.episodes.map { it.name })
                                    val epNids = source.episodes.map { it.nid }.toIntArray()
                                    val intent = Intent(this@MainActivity, PlayerActivity::class.java).apply {
                                        putExtra("vodId", id)
                                        putExtra("title", title)
                                        putExtra("poster", poster)
                                        putExtra("sid", sid)
                                        putExtra("nid", nid)
                                        putStringArrayListExtra("epNames", epNames)
                                        putExtra("epNids", epNids)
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
