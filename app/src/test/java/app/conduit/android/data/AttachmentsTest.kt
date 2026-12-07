package app.conduit.android.data

import app.conduit.android.proto.Parse
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The composer's attachment policy, ported from iOS (see Attachments.kt). */
class AttachmentsTest {

    // --- size limits (iOS ComposerAttachments.swift:16-68, review focus 1) ---

    @Test
    fun rejectsOversizeAttachment() {
        val fortyMegabytes = 40L * 1024 * 1024
        assertFalse(AttachmentSizeLimit.allows(fortyMegabytes))
        assertEquals(
            "clip.mp4 is larger than the 16 MB attachment limit. You can raise the limit in Settings › Chat.",
            AttachmentSizeLimit.tooLargeMessage(listOf("clip.mp4")),
        )
        assertEquals(
            "These files are larger than the 16 MB attachment limit: a.mov, b.pdf. " +
                "You can raise the limit in Settings › Chat.",
            AttachmentSizeLimit.tooLargeMessage(listOf("a.mov", "b.pdf")),
        )
    }

    @Test
    fun aFileAtTheLimitIsAllowedAndOneByteMoreIsNot() {
        val limit = AttachmentSizeLimit.byteLimit(16)
        assertEquals(16L * 1024 * 1024, limit)
        assertTrue(AttachmentSizeLimit.allows(limit))
        assertFalse(AttachmentSizeLimit.allows(limit + 1))
    }

    @Test
    fun theLimitClampsToTheHostMaximum() {
        assertEquals(16, AttachmentSizeLimit.clampedMegabytes(0))
        assertEquals(16, AttachmentSizeLimit.clampedMegabytes(-4))
        assertEquals(256, AttachmentSizeLimit.clampedMegabytes(1_000))
        assertTrue(AttachmentSizeLimit.isRisky(32))
        assertFalse(AttachmentSizeLimit.isRisky(16))
    }

    @Test
    fun sizesReadBinaryLikeIos() {
        assertEquals("16 MB", AttachmentSizeLimit.formattedSize(16L * 1024 * 1024))
        assertEquals("1.5 MB", AttachmentSizeLimit.formattedSize(3L * 1024 * 1024 / 2))
        assertEquals("512 KB", AttachmentSizeLimit.formattedSize(512L * 1024))
        assertEquals("16 bytes", AttachmentSizeLimit.formattedSize(16))
        assertEquals("1 byte", AttachmentSizeLimit.formattedSize(1))
    }

    // --- streaming staging: 40 MB never lands in memory (review focus 1) ---

    @Test
    fun aFortyMegabyteStreamIsRefusedWithoutBufferingIt() {
        val limit = AttachmentSizeLimit.byteLimit(16)
        val generated = GeneratedStream(40L * 1024 * 1024)
        val output = ByteArrayOutputStream()
        val outcome = AttachmentCopy.copyBounded(generated, output, limit)
        assertEquals(CopyOutcome.TooLarge, outcome)
        // At most one 64 KB chunk past the cap was read.
        assertTrue("read ${generated.readCount}", generated.readCount <= limit + 64 * 1024)
        assertTrue(output.size() <= limit)
    }

    @Test
    fun aStreamUnderTheLimitIsCopiedWhole() {
        val source = "hello".toByteArray()
        val output = ByteArrayOutputStream()
        assertEquals(CopyOutcome.Copied, AttachmentCopy.copyBounded(source.inputStream(), output, 1024))
        assertEquals("hello", output.toString("UTF-8"))
    }

    // --- types (iOS AttachmentTypePolicy:70-190) ---

    @Test
    fun aHeicPictureNeedsAJpegTranscode() {
        assertTrue(AttachmentTypePolicy.needsJpegTranscode("image/heic"))
        assertTrue(AttachmentTypePolicy.needsJpegTranscode("image/tiff"))
        assertFalse(AttachmentTypePolicy.needsJpegTranscode("image/jpeg"))
        assertFalse(AttachmentTypePolicy.needsJpegTranscode("image/png"))
        assertFalse(AttachmentTypePolicy.needsJpegTranscode("application/pdf"))
    }

    @Test
    fun kindFollowsTheMimeType() {
        assertEquals(AttachmentKind.Image, AttachmentTypePolicy.kindFor("image/png"))
        assertEquals(AttachmentKind.Video, AttachmentTypePolicy.kindFor("video/mp4"))
        assertEquals(AttachmentKind.Document, AttachmentTypePolicy.kindFor("application/pdf"))
        assertEquals(AttachmentKind.Document, AttachmentTypePolicy.kindFor(null))
    }

    @Test
    fun aWildcardOrMissingTypeGoesAsOctets() {
        assertEquals("application/octet-stream", AttachmentTypePolicy.mimeType(null))
        assertEquals("application/octet-stream", AttachmentTypePolicy.mimeType("image/*"))
        assertEquals("image/jpeg", AttachmentTypePolicy.mimeType("image/jpeg; charset=binary"))
    }

    @Test
    fun namesKeepTheFileTypeTheSystemGave() {
        assertEquals("IMG_1234.jpg", AttachmentTypePolicy.filename("IMG_1234", "image/jpeg"))
        assertEquals("Event 8.30.jpg", AttachmentTypePolicy.filename("Event 8.30", "image/jpeg"))
        assertEquals("photo.png", AttachmentTypePolicy.filename("photo.png", "image/jpeg"))
        assertEquals("report.txt", AttachmentTypePolicy.filename("report.txt", "application/pdf"))
        assertEquals("photo.jpg", AttachmentTypePolicy.filename(null, "image/jpeg"))
        assertEquals("photo-2.jpg", AttachmentTypePolicy.filename(null, "image/jpeg", ordinal = 2))
    }

    @Test
    fun aPicturesNameSaysWhatItsBytesAre() {
        assertEquals("flyer.jpg", AttachmentTypePolicy.pictureFilename("flyer.jpg", "image/png"))
        assertEquals("Event 8.30.png", AttachmentTypePolicy.pictureFilename("Event 8.30", "image/png"))
        assertEquals("photo.png", AttachmentTypePolicy.pictureFilename("photo", "image/png"))
        assertEquals("a.jpg", AttachmentTypePolicy.jpegFilename("a.png"))
    }

    @Test
    fun aChipsSecondLineIsItsTypeAndSize() {
        val attachment = Attachment(
            id = "1",
            name = "clip.mp4",
            uri = "file:///tmp/clip.mp4",
            mimeType = "video/mp4",
            kind = AttachmentKind.Video,
            byteCount = 21L * 1024 * 1024,
        )
        assertEquals("MP4 · 21 MB", AttachmentTypePolicy.detailLabel(attachment))
        assertEquals("clip.mp4", AttachmentTypePolicy.displayName(attachment))
    }

    // --- long pastes (iOS PastedTextAttachment.swift:14-150) ---

    @Test
    fun aLongPasteBecomesATextAttachmentAndAShortOneStaysInTheField() {
        assertFalse(PastedText.becomesAttachment("a".repeat(PastedText.CHARACTER_THRESHOLD)))
        assertTrue(PastedText.becomesAttachment("a".repeat(PastedText.CHARACTER_THRESHOLD + 1)))
    }

    @Test
    fun onlyAnInsertedRunCountsAsAPaste() {
        assertEquals("world", PastedText.inserted("hello ", "hello world"))
        assertEquals("x", PastedText.inserted("ab", "axb"))
        assertEquals("d", PastedText.inserted("abc", "abcd"))
        assertNull(PastedText.inserted("abc", "ab"))
        assertNull(PastedText.inserted("abc", "abc"))
        // Replacing a selection is an insertion too.
        assertEquals("XY", PastedText.inserted("a-b", "aXY-b"))
    }

    @Test
    fun aPasteIsNamedLikeDesktopsAndReadsAsPastedText() {
        val name = PastedText.filename(now = 1_700_000_000_000)
        assertTrue(name.startsWith("pasted_content_2023-11-14_22-13-20-000_"))
        assertTrue(name.endsWith(".txt"))
        assertTrue(PastedText.isPastedText(name))
        assertTrue(PastedText.isPastedText("prefix-" + name))
        assertFalse(PastedText.isPastedText("notes.txt"))
        assertEquals(
            "Pasted text",
            AttachmentTypePolicy.displayName(
                Attachment("1", name, "file:///tmp/x", "text/plain", AttachmentKind.Document),
            ),
        )
    }

    @Test
    fun aPastesFirstLineIsItsChipAndItsPreview() {
        assertEquals("Hello there", PastedText.preview("\n  \nHello there\nsecond line"))
        assertEquals("abc…", PastedText.preview("abcdef", limit = 3))
    }

    // --- bounded data URLs (iOS DataURLLimits.swift) ---

    @Test
    fun aDataUrlIsBoundedBeforeItIsDecoded() {
        assertTrue(DataURLLimits.isBase64CharacterCountWithinLimit(DataURLLimits.MAX_BASE64_CHARACTERS))
        assertFalse(DataURLLimits.isBase64CharacterCountWithinLimit(DataURLLimits.MAX_BASE64_CHARACTERS + 1))
        assertFalse(DataURLLimits.isBoundedBase64DataUrl("data:text/plain,hello"))
        assertTrue(DataURLLimits.isBoundedBase64DataUrl("data:text/plain;base64,aGVsbG8="))
        assertFalse(DataURLLimits.isBoundedBase64DataUrl("data:text/plain;base64,aGVsbG8=", prefix = "data:image/"))
        assertEquals("hello", String(DataURLLimits.decodeBase64DataUrl("data:text/plain;base64,aGVsbG8=")!!))
        assertNull(DataURLLimits.decodeBase64DataUrl("data:text/plain;base64,!!!"))
    }

    // --- picture upload (iOS PictureUpload.swift:12-30) ---

    @Test
    fun aPictureOver2048PixelsIsResized() {
        assertTrue(PictureUpload.shouldResize(4000, 3000))
        assertFalse(PictureUpload.shouldResize(2048, 1500))
        assertEquals("image/png", PictureUpload.outputMimeType(seeThrough = true))
        assertEquals("image/jpeg", PictureUpload.outputMimeType(seeThrough = false))
    }

    @Test
    fun anUploadGetsTwoMinutesOrASecondPerSixtyFourKilobytes() {
        assertEquals(120_000L, PictureUpload.uploadTimeoutMs(0))
        assertEquals(120_000L, PictureUpload.uploadTimeoutMs(1_000_000))
        assertEquals(240_000L, PictureUpload.uploadTimeoutMs(15_360_000))
    }

    // --- the prompt (iOS AppState+ChatTakeover.swift:475-480) ---

    @Test
    fun fileReferencesGoAheadOfTheWords() {
        assertEquals("hi", AttachmentText.promptText("hi", emptyList()))
        assertEquals("@file:/a.pdf", AttachmentText.promptText("  ", listOf("@file:/a.pdf")))
        assertEquals(
            "@file:/a.pdf\n@file:/b.txt\n\nhi",
            AttachmentText.promptText("hi", listOf("@file:/a.pdf", "@file:/b.txt")),
        )
    }

    @Test
    fun aStoredPromptHidesItsReferencesAndHermesFooter() {
        assertEquals(
            "look at this",
            AttachmentText.visibleUserText("@file:/tmp/a.pdf\n\nlook at this"),
        )
        assertEquals(
            "look at this",
            AttachmentText.visibleUserText(
                "@file:/tmp/a.pdf\n\nlook at this\n\n--- Attached Context ---\n[file] a.pdf",
            ),
        )
        // A heading typed in a message without a reference stays.
        assertEquals(
            "notes\n--- Attached Context ---",
            AttachmentText.visibleUserText("notes\n--- Attached Context ---"),
        )
    }

    // --- file.attach references (iOS HermesClient.swift:5578-5608) ---

    @Test
    fun aFileAttachReplyBecomesAnAtFileReference() {
        val json = Json.parseToJsonElement(
            """{"attached":true,"path":"/ws/my file.pdf","ref_text":"@file:/ws/my file.pdf"}""",
        )
        assertEquals("@file:/ws/my file.pdf", Parse.fileAttachmentReference(json))
        val quoted = Json.parseToJsonElement("""{"path":"/ws/my file.pdf"}""")
        assertEquals("@file:`/ws/my file.pdf`", Parse.fileAttachmentReference(quoted))
        assertNull(Parse.fileAttachmentReference(Json.parseToJsonElement("""{"attached":true}""")))
    }

    // --- pictures in replies ---

    @Test
    fun aRepliesMarkdownPicturesAreFound() {
        val markdown = """
            Before ![a cat](https://example.com/cat.png) after
            ![rel](/api/fs/download?path=x.png "title")
            `![inline](https://example.com/code.png)`
            ```
            ![fenced](https://example.com/fenced.png)
            ```
        """.trimIndent()
        val pictures = ReplyPictures.pictures(markdown)
        assertEquals(
            listOf(
                "https://example.com/cat.png" to "a cat",
                "/api/fs/download?path=x.png" to "rel",
            ),
            pictures,
        )
    }

    @Test
    fun aPictureResolvesAgainstTheDashboard() {
        assertEquals(
            "https://box:9443/api/fs/download?path=x.png",
            ReplyPictures.resolve("/api/fs/download?path=x.png", "https://box:9443"),
        )
        assertEquals(
            "https://example.com/a.png",
            ReplyPictures.resolve("https://example.com/a.png", "https://box:9443"),
        )
        assertEquals(
            "data:image/png;base64,aGVsbG8=",
            ReplyPictures.resolve("data:image/png;base64,aGVsbG8=", null),
        )
        assertNull(ReplyPictures.resolve("images/a.png", "https://box"))
        assertNull(ReplyPictures.resolve("javascript:alert(1)", "https://box"))
    }

    /** A stream of [size] bytes that never holds more than one chunk. */
    private class GeneratedStream(private val size: Long) : InputStream() {
        var readCount = 0L

        override fun read(): Int = if (readCount < size) {
            readCount++
            'a'.code
        } else {
            -1
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (readCount >= size) return -1
            val count = minOf(length.toLong(), size - readCount).toInt()
            java.util.Arrays.fill(buffer, offset, offset + count, 'a'.code.toByte())
            readCount += count
            return count
        }
    }
}
