package com.appmuse.app.data

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerControlsBrandingTest {
    @Test
    fun miniPlayerPutsPreviousBeforePlayAndNext() {
        val mini = source("ui/screens/PlaybackScreen.kt").substringAfter("fun PlaybackMiniPlayer(")
        val previous = mini.indexOf("vm.control(\"previous\")")
        val play = mini.indexOf("vm.control(\"play_pause\")")
        val next = mini.indexOf("vm.control(\"next\")")
        assertTrue(previous >= 0 && previous < play && play < next)
        assertTrue(mini.contains("contentDescription = \"Restart or previous song\""))
        assertTrue(mini.contains("Arrangement.spacedBy(AppSpacing.xs)"))
        assertTrue(mini.contains("FilledIconButton(onClick = { vm.control(\"play_pause\") }"))
        assertTrue(Regex("Modifier.size\\(AppSpacing.xxl\\)").findAll(mini).count() >= 4)
    }

    @Test
    fun previousUsesMedia3RestartThresholdAndQueueOrder() {
        // Media3 restarts after the threshold and otherwise follows the previous
        // media item, respecting shuffle and repeat without constructing a new queue.
        assertTrue(source("data/PlaybackService.kt").contains(".setMaxSeekToPreviousPositionMs(3_000L)"))
        assertTrue(source("data/PlaybackRepository.kt").contains("\"previous\" -> player.seekToPrevious()"))
    }

    @Test
    fun loadingUsesAccessibleBrandMarkRatherThanSpinner() {
        val loading = source("ui/components/StateViews.kt")
            .substringAfter("fun LoadingView(").substringBefore("fun ErrorView(")
        assertTrue(loading.contains("BrandedLoadingMark()"))
        val brand = source("ui/components/BrandedLoadingMark.kt")
        assertTrue(brand.contains("R.drawable.ic_asali_foreground"))
        assertTrue(brand.contains("ProgressBarRangeInfo.Indeterminate"))
        assertTrue(brand.contains("rememberReducedMotion()"))
        assertTrue(brand.contains("RepeatMode.Reverse"))
        assertFalse(loading.contains("CircularProgressIndicator"))
        assertFalse(brand.contains("CircularProgressIndicator"))
    }

    @Test
    fun launcherAndSplashShareTheBrandArtwork() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(manifest.contains("android:roundIcon=\"@mipmap/ic_launcher\""))
        val theme = File("src/main/res/values/themes.xml").readText()
        assertTrue(theme.contains("name=\"windowSplashScreenAnimatedIcon\">@drawable/ic_asali_foreground"))
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        listOf(
            "drawable/ic_asali_foreground.xml", "drawable/ic_asali_background.xml",
            "mipmap-anydpi/ic_launcher.xml", "mipmap-anydpi-v26/ic_launcher.xml",
        ).forEach { path ->
            val xml = File("src/main/res/$path")
            assertTrue(xml.isFile)
            parser.parse(xml)
        }
    }

    private fun source(path: String) = File("src/main/kotlin/com/appmuse/app/$path").readText()
}
