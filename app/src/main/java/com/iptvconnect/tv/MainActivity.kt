package com.iptvconnect.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.iptvconnect.tv.data.DiskChannelCache
import com.iptvconnect.tv.data.PrivateLoginStore
import com.iptvconnect.tv.ui.App
import com.iptvconnect.tv.xtream.XtreamSource
import java.io.File

class MainActivity : ComponentActivity() {

    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer {
                AppViewModel(
                    store = PrivateLoginStore(applicationContext),
                    openCache = { DiskChannelCache(File(noBackupFilesDir, "channels")) },
                    createSource = ::XtreamSource,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(model) }
    }
}
