package com.hemanager.mobile.feature.tools

import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class CollectionTest {
    @Test fun columnCountUsesPaneWidth() {
        assertEquals(1, 280.dp.columns(142))
        assertEquals(2, 360.dp.columns(142))
        assertEquals(3, 800.dp.columns(240))
        assertEquals(6, 1500.dp.columns(142))
    }

    @Test fun bd2AllowsDeployedBootstrapWithoutGivingStaticAssetsApiAccess() {
        val resources = SpineResources("http://example.invalid:8011", "test", Catalog.Spine) { "" }
        val theme = "http://example.invalid:8011/theme-init.js".toHttpUrl()
        assertTrue(resources.publicAsset(theme))
        assertFalse(resources.acceptsApi(theme, "GET"))
        assertFalse(resources.publicAsset("http://other.invalid:8011/theme-init.js".toHttpUrl()))
        assertFalse(requiredStageAsset("/theme-init.js"))
        assertTrue(requiredStageAsset("/assets/index-123.js"))
        assertTrue(resources.acceptsApi("http://example.invalid:8011/bd2/spine/viewer".toHttpUrl(), "GET"))
    }

    @Test fun rendererUsesWebPortAndOnlyAcceptsOwnResources() {
        val resources = LiveResources(NativeApi("http://example.invalid:8010", "test"))
        assertEquals("http://example.invalid:8011/l2d/", resources.renderer.toString())
        assertTrue(resources.allows("http://example.invalid:8011/l2d/models/a".toHttpUrl()))
        assertFalse(resources.allows("https://example.invalid:8011/l2d/models/a".toHttpUrl()))
        assertFalse(resources.allows("http://example.invalid:8010/l2d/models/a".toHttpUrl()))
        assertFalse(resources.allows("http://other.invalid:8011/l2d/models/a".toHttpUrl()))
        assertFalse(resources.allows("http://example.invalid:8011/l2d/../auth/me".toHttpUrl()))
    }

    @Test fun bd2UsesEmbeddedWebPageAndRestrictsApiToItsOwnServer() {
        val resources = SpineResources("http://example.invalid:8010", "test", Catalog.Spine) { "" }
        assertEquals("http://example.invalid:8011/#/live2d?game=bd2&embed=true", resources.renderer.toString())
        fun accepts(url: String, method: String = "GET") = resources.acceptsApi(url.toHttpUrl(), method)
        assertTrue(accepts("http://example.invalid:8011/auth/me"))
        assertTrue(accepts("http://example.invalid:8010/bd2/spine/char/id/file.skel"))
        assertTrue(accepts("http://example.invalid:8011/bd2/spine/download", "POST"))
        assertFalse(accepts("http://example.invalid:8011/bd2/spine", "DELETE"))
        assertFalse(accepts("http://example.invalid:8011/auth/logout", "POST"))
        assertFalse(accepts("http://other.invalid:8010/bd2/spine"))
        assertFalse(accepts("http://example.invalid:9999/bd2/spine"))
        assertFalse(accepts("http://example.invalid:8011/bd2/spine/../../media"))
    }

    @Test fun crossCoreOnlyExposesItsCatalogMediaAndBodylessImports() {
        val root = "http://example.invalid:8011"
        val stage = SpineResources("http://example.invalid:8010", "test", Catalog.CrossCore) { "" }
        assertEquals("$root/#/live2d?game=crosscore&embed=true", stage.renderer.toString())
        fun allows(path: String, method: String = "GET") = stage.acceptsApi((root + path).toHttpUrl(), method)
        assertTrue(allows("/auth/me"))
        assertTrue(allows("/l2d/models/session", "POST"))
        assertTrue(allows("/l2d/models/crosscore/catalog"))
        assertTrue(allows("/l2d/models/crosscore/demo/files/voice/a.wav"))
        assertTrue(allows("/l2d/models/crosscore/demo/import?voice=true", "POST"))
        assertFalse(allows("/l2d/models/crosscore/demo/files/a", "POST"))
        assertFalse(allows("/l2d/models/crosscore/a/b/import", "POST"))
        assertFalse(allows("/bd2/spine"))
        assertFalse(allows("/auth/logout", "POST"))
        assertFalse(stage.acceptsApi("https://other.invalid/l2d/models/crosscore/catalog".toHttpUrl(), "GET"))
    }
}
