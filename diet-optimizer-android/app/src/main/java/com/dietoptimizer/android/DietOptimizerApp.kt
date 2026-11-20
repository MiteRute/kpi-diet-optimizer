package com.dietoptimizer.android

import android.app.Application
import com.dietoptimizer.android.di.AppContainer

class DietOptimizerApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
