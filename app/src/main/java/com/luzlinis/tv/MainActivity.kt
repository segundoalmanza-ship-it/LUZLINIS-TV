package com.luzlinis.tv

import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val apps = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LUNCHER),
            0
        ).sortedBy { it.loadLabel(packageManager).toString().lowercase() }

        setContent {
            LUZLINISTheme {
                AppGrid(apps)
            }
        }
    }

    private fun launchApp(info: ResolveInfo) {
        val intent = packageManager.getLaunchIntentForPackage(info.activityInfo.packageName)
        intent?.let { startActivity(it) }
    }

    @Composable
    private fun AppGrid(apps: List<ResolveInfo>) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF090B10)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(48.dp)) {
                Text("LUZLINIS", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(24.dp))

                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    items(apps) { app ->
                        Card(
                            onClick = { launchApp(app) },
                            modifier = Modifier.aspectRatio(1.4f)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(app.loadLabel(packageManager).toString())
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LUZLINISTheme(content: @Composable () -> Unit) {
        MaterialTheme {
            content()
        }
    }
}
