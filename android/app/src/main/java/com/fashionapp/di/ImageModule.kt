package com.fashionapp.di

import com.fashionapp.data.image.BackgroundRemovalPrefs
import com.fashionapp.data.image.BackgroundRemovalSettings
import com.fashionapp.data.image.JpegUploadImageCompressor
import com.fashionapp.data.image.MlKitSubjectSegmenter
import com.fashionapp.data.image.SegmentationModelInstaller
import com.fashionapp.data.image.SubjectSegmenter
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.repository.ClothesPhotoRepository
import com.fashionapp.data.repository.ClothesPhotos
import com.fashionapp.data.repository.ProductImageSource
import com.fashionapp.data.repository.ProductPageRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Image picking and compression seams, bound to interfaces so ViewModels can be tested with fakes. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ImageModule {

    @Binds
    abstract fun bindUploadImageCompressor(impl: JpegUploadImageCompressor): UploadImageCompressor

    @Binds
    abstract fun bindSubjectSegmenter(impl: MlKitSubjectSegmenter): SubjectSegmenter

    @Binds
    abstract fun bindSegmentationModelInstaller(impl: MlKitSubjectSegmenter): SegmentationModelInstaller

    @Binds
    abstract fun bindBackgroundRemovalSettings(impl: BackgroundRemovalPrefs): BackgroundRemovalSettings

    @Binds
    abstract fun bindProductImageSource(impl: ProductPageRepository): ProductImageSource

    @Binds
    abstract fun bindClothesPhotos(impl: ClothesPhotoRepository): ClothesPhotos
}
