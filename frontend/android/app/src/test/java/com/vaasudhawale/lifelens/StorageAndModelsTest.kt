package com.vaasudhawale.lifelens

import com.vaasudhawale.lifelens.media.ImageDecoderCompat
import com.vaasudhawale.lifelens.storage.AccessStatus
import com.vaasudhawale.lifelens.storage.DiscoveredFileRecord
import com.vaasudhawale.lifelens.storage.FileSupportClassifier
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.SourceCategory
import com.vaasudhawale.lifelens.storage.SourceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageAndModelsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun classifyFileSupport_distinguishesPreviewAndExtraction() {
        val pdf = FileSupportClassifier.classify("Report.PDF", "application/pdf")
        assertEquals("pdf", pdf.extension)
        assertTrue(pdf.previewAvailable)
        assertTrue(pdf.extractionSupported)

        val pptx = FileSupportClassifier.classify("Slides.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation")
        assertEquals("pptx", pptx.extension)
        assertFalse(pptx.previewAvailable)
        assertFalse(pptx.extractionSupported)

        val png = FileSupportClassifier.classify("Screenshot.png", "image/png")
        assertTrue(png.previewAvailable)
        assertFalse(png.extractionSupported)
    }

    @Test
    fun sourceRegistry_deduplicatesSourcesAndHidesRawUrisInPublicJson() {
        val registryFile = tempFolder.newFile("sources_registry.json")
        val registry = SourceRegistry(registryFile)

        val (src1, created1) = registry.addOrUpdateSource(
            displayName = "Documents",
            category = SourceCategory.FOLDER,
            uriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
            grantedFlags = 1,
            permissionStatus = PermissionStatus.GRANTED,
        )
        assertTrue(created1)

        val (src2, created2) = registry.addOrUpdateSource(
            displayName = "Documents",
            category = SourceCategory.FOLDER,
            uriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
            grantedFlags = 1,
            permissionStatus = PermissionStatus.GRANTED,
        )
        assertFalse(created2)
        assertEquals(src1.sourceId, src2.sourceId)

        val publicJson = src1.toPublicJson().toString()
        assertFalse(publicJson.contains("content://"))
        assertFalse(publicJson.contains("uriString"))

        val fileRec = DiscoveredFileRecord(
            fileId = FileSupportClassifier.opaqueId("fil", "${src1.sourceId}:doc1"),
            sourceId = src1.sourceId,
            sourceCategory = SourceCategory.FOLDER,
            displayName = "notes.md",
            extension = "md",
            mimeType = "text/markdown",
            sizeBytes = 512,
            modifiedAt = 1_700_000_000_000L,
            accessStatus = AccessStatus.ACCESSIBLE,
            previewAvailable = true,
            extractionSupported = true,
            isCloudOnly = false,
            uriString = "content://com.android.externalstorage.documents/document/notes.md",
        )
        registry.replaceSourceFiles(src1.sourceId, listOf(fileRec))

        val reloaded = SourceRegistry(registryFile)
        val (page, total) = reloaded.listSourceFiles(src1.sourceId, offset = 0, limit = 10)
        assertEquals(1, total)
        assertEquals("notes.md", page.first().displayName)
        assertNotNull(reloaded.getFileRecord(fileRec.fileId))
        assertFalse(fileRec.toPublicJson().toString().contains("content://"))
    }

    @Test
    fun imageDecoderCompat_rejectsDecompressionBombsAndComputesSubsampling() {
        assertTrue(ImageDecoderCompat.isSafeDimensions(4000, 3000))
        assertFalse(ImageDecoderCompat.isSafeDimensions(8000, 8000))
        assertFalse(ImageDecoderCompat.isSafeDimensions(0, 100))
        assertEquals(4, ImageDecoderCompat.calculateInSampleSize(4000, 3000, 512, 512))
    }

    @Test
    fun sourceRegistry_removeSourceCleansFilesAndTracksUriReferences() {
        val registryFile = tempFolder.newFile("sources_remove.json")
        val registry = SourceRegistry(registryFile)
        val uri = "content://com.android.externalstorage.documents/document/doc1"

        val (docSrc, _) = registry.addOrUpdateSource("Doc", SourceCategory.DOCUMENT, uri, 1, PermissionStatus.GRANTED)
        val (selSrc, _) = registry.addOrUpdateSource("Sel", SourceCategory.PHOTO_SELECTION, uri, 1, PermissionStatus.TEMPORARY)

        assertTrue(registry.hasOtherSourceForUri(uri, docSrc.sourceId))
        val fileRec = DiscoveredFileRecord(
            fileId = FileSupportClassifier.opaqueId("fil", "${docSrc.sourceId}:$uri"),
            sourceId = docSrc.sourceId,
            sourceCategory = SourceCategory.DOCUMENT,
            displayName = "script.html",
            extension = "html",
            mimeType = "text/html",
            sizeBytes = 100,
            modifiedAt = 1L,
            accessStatus = AccessStatus.CLOUD_ONLY,
            previewAvailable = false,
            extractionSupported = false,
            isCloudOnly = true,
            uriString = uri,
        )
        registry.replaceSourceFiles(docSrc.sourceId, listOf(fileRec))

        assertNotNull(registry.removeSource(docSrc.sourceId))
        assertEquals(null, registry.getFileRecord(fileRec.fileId))
        assertFalse(registry.hasOtherSourceForUri(uri, selSrc.sourceId))
    }
}
