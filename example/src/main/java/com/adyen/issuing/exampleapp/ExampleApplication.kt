package com.adyen.issuing.exampleapp

import android.app.Application

class ExampleApplication : Application() {
    val appContainer: AppContainer by lazy { AppContainer(this) }
}
