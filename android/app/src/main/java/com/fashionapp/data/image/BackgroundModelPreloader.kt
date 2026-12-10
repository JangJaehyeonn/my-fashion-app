package com.fashionapp.data.image

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** FR-39: asks the device to install the on-device background removal model. */
fun interface SegmentationModelInstaller {
    /** May throw while the model is still downloading; callers ignore the failure. */
    suspend fun requestInstall()
}

/**
 * FR-39: while "옷 사진 배경 지우기" is on, requests the segmentation model at app start and again whenever the
 * setting is switched on, so the first registration is less likely to hit [BackgroundRemover.TIMEOUT_MS].
 */
@Singleton
class BackgroundModelPreloader @Inject constructor(
    private val settings: BackgroundRemovalSettings,
    private val installer: SegmentationModelInstaller
) {
    /** Starts watching the setting in [scope] (the application scope). */
    fun start(scope: CoroutineScope): Job = scope.launch {
        settings.enabled.filter { it }.collect { request() }
    }

    private suspend fun request() {
        try {
            installer.requestInstall()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not installed yet or no Play services: registration falls back to the original photo and says so
        }
    }
}
