package com.fashionapp.data.image

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** FR-39: the segmentation model is requested at app start and when the setting is switched on. */
@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundModelPreloaderTest {

    private val settings = object : BackgroundRemovalSettings {
        val state = MutableStateFlow(true)
        override val enabled: StateFlow<Boolean> = state
        override fun setEnabled(enabled: Boolean) { state.value = enabled }
    }
    private var requests = 0
    private var fail = false
    private val installer = SegmentationModelInstaller {
        requests++
        if (fail) error("module is downloading")
    }

    @Test
    fun `setting on at app start requests the model once`() = runTest {
        BackgroundModelPreloader(settings, installer).start(backgroundScope)
        runCurrent()

        assertEquals(1, requests)
    }

    @Test
    fun `setting off at app start requests nothing until it is switched on`() = runTest {
        settings.setEnabled(false)
        BackgroundModelPreloader(settings, installer).start(backgroundScope)
        runCurrent()
        assertEquals(0, requests)

        settings.setEnabled(true)
        runCurrent()
        assertEquals(1, requests)

        settings.setEnabled(false)
        runCurrent()
        settings.setEnabled(true)
        runCurrent()
        assertEquals(2, requests)
    }

    @Test
    fun `a failed request does not stop watching the setting`() = runTest {
        fail = true
        BackgroundModelPreloader(settings, installer).start(backgroundScope)
        runCurrent()

        settings.setEnabled(false)
        runCurrent()
        settings.setEnabled(true)
        runCurrent()

        assertEquals(2, requests)
    }
}
