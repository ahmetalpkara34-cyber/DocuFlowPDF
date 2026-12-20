package com.docuflow.pdf

import android.app.Application
import com.docuflow.pdf.data.Prefs
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        PDFBoxResourceLoader.init(applicationContext)
        Prefs.init(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
