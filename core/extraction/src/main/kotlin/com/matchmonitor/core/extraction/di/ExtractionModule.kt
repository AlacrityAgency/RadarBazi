package com.matchmonitor.core.extraction.di

import com.matchmonitor.core.extraction.ocr.MlKitOcrRecognizer
import com.matchmonitor.core.extraction.ocr.OcrRecognizer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ExtractionModule {

    @Binds
    @Singleton
    abstract fun bindOcrRecognizer(
        impl: MlKitOcrRecognizer
    ): OcrRecognizer
}
