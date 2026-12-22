package com.netav.safelauncher.data

import android.graphics.drawable.Drawable

data class AppInfo(
    val packageName: String,
    val label: String,
    val activityName: String,
    val icon: Drawable? = null
)
