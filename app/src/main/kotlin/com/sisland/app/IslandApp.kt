package com.sisland.app

import android.app.Application
import android.content.Context
import com.sisland.app.runtime.IslandController

class IslandApp : Application() {
    val controller by lazy { IslandController(this) }
}
val Context.island get() = (applicationContext as IslandApp).controller
