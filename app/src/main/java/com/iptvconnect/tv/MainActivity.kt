package com.iptvconnect.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.iptvconnect.tv.data.PrivateLoginStore
import com.iptvconnect.tv.ui.App
import com.iptvconnect.tv.xtream.XtreamSource

class MainActivity : ComponentActivity() {

    private val model by viewModels<AppViewModel> {
        viewModelFactory {
            initializer {
                AppViewModel(PrivateLoginStore(applicationContext), ::XtreamSource)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(model) }
    }
}
