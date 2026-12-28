package com.example.laptrinhungdungdidong.ui.common

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.laptrinhungdungdidong.utils.UiPreferences

open class BaseThemedActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(UiPreferences.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        UiPreferences.applyFontOverlay(this)
        super.onCreate(savedInstanceState)
    }
}
