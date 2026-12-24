package com.iptvconnect.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.iptvconnect.tv.data.DatabaseGuideStore
import com.iptvconnect.tv.data.DiskChannelCache
import com.iptvconnect.tv.data.PrivateLibrary
import com.iptvconnect.tv.data.PrivateLoginStore
import com.iptvconnect.tv.data.PrivateProgressStore
import com.iptvconnect.tv.ui.App
import com.iptvconnect.tv.xtream.XtreamSource
import java.io.File

class MainActivity : ComponentActivity() {

    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer {
                AppViewModel(
                    store = PrivateLoginStore(applicationContext),
                    progress = PrivateProgressStore(applicationContext),
                    library = PrivateLibrary(applicationContext),
                    openCache = { DiskChannelCache(File(noBackupFilesDir, "lists")) },
                    openGuide = {
                        DatabaseGuideStore(applicationContext, File(noBackupFilesDir, "guide/guide.db"))
                    },
                    createSource = ::XtreamSource,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Where version 0.2 kept its lists.
        File(noBackupFilesDir, "channels").deleteRecursively()
        enableEdgeToEdge()
        setContent { App(model) }
    }
}
