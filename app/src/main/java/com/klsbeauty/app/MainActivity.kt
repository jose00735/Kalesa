package com.klsbeauty.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import com.klsbeauty.app.ui.AppRoot
import com.klsbeauty.app.ui.theme.KlsTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as KlsApp).container
        setContent {
            KlsTheme {
                AppRoot(container)
            }
        }
    }
}
