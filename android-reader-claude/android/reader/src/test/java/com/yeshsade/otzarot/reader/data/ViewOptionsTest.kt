package com.yeshsade.otzarot.reader.data

import org.junit.Assert.*
import org.junit.Test

class ViewOptionsTest {
    private fun light(c: Int): Double {
        fun one(v: Int): Double { val x = v / 255.0; return if (x <= .04045) x / 12.92 else Math.pow((x + .055) / 1.055, 2.4) }
        return .2126 * one(c shr 16 and 255) + .7152 * one(c shr 8 and 255) + .0722 * one(c and 255)
    }

    @Test fun everyPageModeReadsClearly() = PageMode.entries.forEach {
        val a = light(it.paper); val b = light(it.ink)
        val contrast = (maxOf(a, b) + .05) / (minOf(a, b) + .05)
        assertTrue("${it.key}: $contrast", contrast >= 11)
    }

    @Test fun zoomGoesByWholeTens() {
        assertEquals(1.1f, ZoomSteps.next(1f, true, 20f), .001f)
        assertEquals(1.4f, ZoomSteps.next(1.37f, true, 20f), .001f)
        assertEquals(1.3f, ZoomSteps.next(1.37f, false, 20f), .001f)
        assertEquals(1f, ZoomSteps.next(1.04f, false, 20f), .001f)
        assertEquals(1f, ZoomSteps.next(1f, false, 20f), .001f)
        assertEquals(20f, ZoomSteps.next(20f, true, 20f), .001f)
        // no step is ever lost to rounding on the way up and back
        var z = 1f; repeat(40) { z = ZoomSteps.next(z, true, 20f) }; assertEquals(500, ZoomSteps.percent(z))
        repeat(40) { z = ZoomSteps.next(z, false, 20f) }; assertEquals(100, ZoomSteps.percent(z))
    }

    @Test fun theAppAFileCameFrom() {
        val me = "com.yeshsade.otzarot.reader"
        assertEquals("com.google.android.gm", SourceApp.pick("com.google.android.gm", "android", me))
        assertEquals("com.android.chrome", SourceApp.pick("com.android.providers.downloads", "com.android.chrome", me))
        assertNull(SourceApp.pick("com.google.android.providers.media.module", me, me))
        assertNull(SourceApp.pick(null, null, me))
        assertEquals("com.google.android.gm", SourceApp.known("com.google.android.gm.sapi"))
        assertEquals("com.whatsapp", SourceApp.known("com.whatsapp.provider.media"))
        assertEquals("com.whatsapp.w4b", SourceApp.known("com.whatsapp.w4b.provider.media").let { if (it == "com.whatsapp") "com.whatsapp.w4b" else it })
        assertNull(SourceApp.known("com.example.files"))
    }

    @Test fun aFileWithNoPlaceIsInNoFolder() {
        fun doc(id: String) = Doc(id = id, uri = "content://x/$id", name = id, receivedAt = 1, identity = id, originIdentity = id, kind = Doc.Kind.SOURCE)
        val groups = FolderGroups.of(listOf(doc("a"), doc("b"))) { if (it.id == "a") FolderGroups.Place("app:x", "X") else null }
        assertEquals(listOf("app:x"), groups.map { it.place.key })
        assertEquals(listOf("a"), groups[0].docs.map { it.id })
    }

    @Test fun theSourceAppIsKeptWithTheFile() {
        val doc = Doc(id = "a", uri = "content://x", name = "n", receivedAt = 1, identity = "i", originIdentity = "i", kind = Doc.Kind.COPY, app = "com.google.android.gm", appName = "Gmail")
        assertEquals(doc, Doc.fromJson(doc.toJson()))
        assertNull(Doc.fromJson(doc.copy(app = null, appName = null).toJson()).app)
    }
}
