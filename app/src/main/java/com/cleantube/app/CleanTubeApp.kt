package com.cleantube.app

import android.app.Application
import com.cleantube.app.core.network.OkHttpDownloader
import dagger.hilt.android.HiltAndroidApp
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import javax.inject.Inject

@HiltAndroidApp
class CleanTubeApp : Application() {

    @Inject
    lateinit var okHttpDownloader: OkHttpDownloader

    override fun onCreate() {
        super.onCreate()
        NewPipe.init(
            okHttpDownloader,
            Localization("pt", "BR"),
            ContentCountry("BR")
        )
    }
}
