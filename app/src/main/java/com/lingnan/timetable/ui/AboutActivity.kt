package com.lingnan.timetable.ui

import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.lingnan.timetable.BuildConfig
import com.lingnan.timetable.R

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        applyEdgeToEdge(this, window, findViewById(R.id.about_content))
        UiMotion.stagger(findViewById(R.id.about_scroll), initialDelay = 50L, step = 65L)
        findViewById<TextView>(R.id.tv_about_version).text = "版本号 ${BuildConfig.VERSION_NAME}"
        findViewById<ImageButton>(R.id.btn_about_back).setOnClickListener { finish() }
    }
}
