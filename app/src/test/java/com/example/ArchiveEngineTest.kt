package com.example

import com.example.core.archive.*
import com.example.core.recognition.FileCategory
import com.example.core.recognition.FileRecognizer
import com.example.core.security.ArchiveBudgetGuard
import com.example.core.security.ArchiveSafetyLimits
import com.example.core.security.PathSecurityGuard
import com.example.core.security.ZipBombException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `1_standard_zip_create_inspect_and_selective_extract`() = runTest {
        val srcDir = tempFolder.newFolder("src_zip")
        val f1 = File(srcDir, "readme.txt").apply { writeText("Hello MAMO Files!") }
        val f2 = File(srcDir, "data.json").apply { writeText("""{"app":"MAMO"}""") }

        val zipFile = File(tempFolder.root, "standard.zip")
        UniversalArchiveEngine.createArchive(
            CompressionRequest(listOf(f1, f2), zipFile, ArchiveFormat.ZIP, CompressionLevelOption.NORMAL)
        )
        assertTrue(zipFile.exists())

        val info = UniversalArchiveEngine.inspectArchive(zipFile)
        assertEquals(ArchiveFormat.ZIP, info.format)
        assertEquals(2, info.fileCount)

        val outDir = tempFolder.newFolder("out_zip_selective")
        val outcome = UniversalArchiveEngine.extractArchive(
            ExtractionRequest(zipFile, outDir, selectedEntryPaths = setOf("data.json"))
        )
        assertEquals(1, outcome.extractedFilesCount)
        assertTrue(File(outDir, "data.json").exists())
        assertFalse(File(outDir, "readme.txt").exists())
    }

    @Test
    fun `2_password_zip_encrypt_wrong_password_and_decrypt`() = runTest {
        val srcFile = File(tempFolder.root, "secret.txt").apply { writeText("Top Secret MAMO Payload") }
        val zipFile = File(tempFolder.root, "encrypted.zip")

        UniversalArchiveEngine.createArchive(
            CompressionRequest(
                sourceFiles = listOf(srcFile),
                outputFile = zipFile,
                format = ArchiveFormat.ZIP,
                level = CompressionLevelOption.NORMAL,
                password = "MamoPass2026!"
            )
        )

        val info = UniversalArchiveEngine.inspectArchive(zipFile)
        assertTrue(info.isEncrypted)

        val outFail = tempFolder.newFolder("out_pw_fail")
        var threwPasswordRequired = false
        try {
            UniversalArchiveEngine.extractArchive(ExtractionRequest(zipFile, outFail, password = null))
        } catch (_: PasswordRequiredException) {
            threwPasswordRequired = true
        }
        assertTrue("Expected PasswordRequiredException", threwPasswordRequired)

        var threwWrongPassword = false
        try {
            UniversalArchiveEngine.extractArchive(ExtractionRequest(zipFile, outFail, password = "wrong"))
        } catch (_: WrongPasswordException) {
            threwWrongPassword = true
        }
        assertTrue("Expected WrongPasswordException", threwWrongPassword)

        val outOk = tempFolder.newFolder("out_pw_ok")
        val outcome = UniversalArchiveEngine.extractArchive(
            ExtractionRequest(zipFile, outOk, password = "MamoPass2026!")
        )
        assertEquals(1, outcome.extractedFilesCount)
        assertEquals("Top Secret MAMO Payload", File(outOk, "secret.txt").readText())
    }

    @Test
    fun `3_rar_and_rar5_recognition_and_engine_verification`() = runTest {
        // Verify RAR4 and RAR5 Magic-Byte identification
        val rar4Header = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00, 0x01, 0x02)
        val rar4Rec = FileRecognizer.classify("legacy.rar", "rar", rar4Header)
        assertEquals(FileCategory.ARCHIVE, rar4Rec.category)
        assertTrue(rar4Rec.formatLabel.contains("RAR"))

        // Build a spec-compliant stored RAR5 archive and verify recognition + SevenZip engine extraction
        val rar5File = File(tempFolder.root, "sample_rar5.rar")
        val payload = "MAMO RAR5 Verified Content".toByteArray(StandardCharsets.UTF_8)
        rar5File.writeBytes(buildValidRar5StoredArchive("hello_rar5.txt", payload))

        val rar5Rec = FileRecognizer.inspectFile(rar5File)
        assertEquals("RAR5 Archive", rar5Rec.formatLabel)
        assertEquals(ArchiveFormat.RAR5, UniversalArchiveEngine.detectArchiveFormat(rar5File))

        if (UniversalArchiveEngine.ensureSevenZipInitialized()) {
            val inspection = UniversalArchiveEngine.inspectArchive(rar5File)
            assertEquals(ArchiveFormat.RAR5, inspection.format)
            assertEquals(1, inspection.fileCount)
            assertEquals("hello_rar5.txt", inspection.entries.first().name)

            val outDir = tempFolder.newFolder("out_rar5")
            val outcome = UniversalArchiveEngine.extractArchive(ExtractionRequest(rar5File, outDir))
            assertEquals(1, outcome.extractedFilesCount)
            assertEquals("MAMO RAR5 Verified Content", File(outDir, "hello_rar5.txt").readText())
        }
    }

    @Test
    fun `4_seven_z_create_inspect_and_extract`() = runTest {
        val src = File(tempFolder.root, "doc7z.txt").apply { writeText("7-Zip LZMA2 Engine Test") }
        val archive7z = File(tempFolder.root, "bundle.7z")

        UniversalArchiveEngine.createArchive(
            CompressionRequest(listOf(src), archive7z, ArchiveFormat.SEVEN_Z, CompressionLevelOption.NORMAL)
        )
        assertTrue(archive7z.exists())

        val info = UniversalArchiveEngine.inspectArchive(archive7z)
        assertEquals(ArchiveFormat.SEVEN_Z, info.format)
        assertEquals(1, info.fileCount)

        val outDir = tempFolder.newFolder("out_7z")
        val outcome = UniversalArchiveEngine.extractArchive(ExtractionRequest(archive7z, outDir))
        assertEquals(1, outcome.extractedFilesCount)
        assertEquals("7-Zip LZMA2 Engine Test", File(outDir, "doc7z.txt").readText())
    }

    @Test
    fun `5_tar_gz_create_inspect_and_extract`() = runTest {
        val srcDir = tempFolder.newFolder("src_targz")
        val f1 = File(srcDir, "alpha.txt").apply { writeText("Alpha TGZ") }
        val f2 = File(srcDir, "beta.log").apply { writeText("Beta TGZ") }
        val tarGz = File(tempFolder.root, "package.tar.gz")

        UniversalArchiveEngine.createArchive(
            CompressionRequest(listOf(f1, f2), tarGz, ArchiveFormat.TAR_GZ)
        )
        val info = UniversalArchiveEngine.inspectArchive(tarGz)
        assertEquals(ArchiveFormat.TAR_GZ, info.format)
        assertEquals(2, info.fileCount)

        val outDir = tempFolder.newFolder("out_targz")
        val outcome = UniversalArchiveEngine.extractArchive(ExtractionRequest(tarGz, outDir))
        assertEquals(2, outcome.extractedFilesCount)
        assertEquals("Alpha TGZ", File(outDir, "alpha.txt").readText())
        assertEquals("Beta TGZ", File(outDir, "beta.log").readText())
    }

    @Test
    fun `6_multipart_archive_detection_missing_part_and_extract`() = runTest {
        val payloadFile = File(tempFolder.root, "multi_src.txt").apply {
            writeText("Split Archive Content ".repeat(200))
        }
        val full7z = File(tempFolder.root, "temp_full.7z")
        UniversalArchiveEngine.createArchive(
            CompressionRequest(listOf(payloadFile), full7z, ArchiveFormat.SEVEN_Z)
        )
        val allBytes = full7z.readBytes()
        val half = allBytes.size / 2

        val multiDir = tempFolder.newFolder("multipart_dir")
        val part1 = File(multiDir, "backup.7z.001").apply { writeBytes(allBytes.copyOfRange(0, half)) }
        val part2 = File(multiDir, "backup.7z.002").apply { writeBytes(allBytes.copyOfRange(half, allBytes.size)) }

        val analysisComplete = MultiPartResolver.analyze(part1)
        assertTrue(analysisComplete.isMultiPart)
        assertEquals(2, analysisComplete.parts.size)
        assertTrue(analysisComplete.missingParts.isEmpty())

        val outDir = tempFolder.newFolder("out_multi")
        val outcome = UniversalArchiveEngine.extractArchive(ExtractionRequest(part1, outDir))
        assertEquals(1, outcome.extractedFilesCount)
        assertTrue(File(outDir, "multi_src.txt").exists())

        // Verify missing part triggers MissingVolumeException
        part2.delete()
        val part3 = File(multiDir, "backup.7z.003").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val missingAnalysis = MultiPartResolver.analyze(part3)
        assertTrue(missingAnalysis.missingParts.contains("backup.7z.002"))

        var threwMissing = false
        try {
            UniversalArchiveEngine.extractArchive(ExtractionRequest(part3, outDir))
        } catch (_: MissingVolumeException) {
            threwMissing = true
        }
        assertTrue(threwMissing)
    }

    @Test
    fun `7_arabic_filenames_preserved_across_zip_7z_and_tar_gz`() = runTest {
        val arabicRoot = tempFolder.newFolder("arabic_src")
        val sub = File(arabicRoot, "مجلد_عربي").apply { mkdirs() }
        val arFile = File(sub, "تقرير_مامو_٢٠٢٦.txt").apply {
            writeText("محتوى عربي كامل داخل الأرشيف", StandardCharsets.UTF_8)
        }

        val formats = listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR_GZ)
        for (fmt in formats) {
            val archive = File(tempFolder.root, "arabic_${fmt.name}.${fmt.extension}")
            UniversalArchiveEngine.createArchive(
                CompressionRequest(listOf(sub), archive, fmt)
            )
            val info = UniversalArchiveEngine.inspectArchive(archive)
            assertTrue(
                "Arabic filename missing in ${fmt.name}",
                info.entries.any { it.name == "تقرير_مامو_٢٠٢٦.txt" }
            )

            val outDir = tempFolder.newFolder("out_ar_${fmt.name}")
            UniversalArchiveEngine.extractArchive(ExtractionRequest(archive, outDir))
            val extracted = File(outDir, "مجلد_عربي/تقرير_مامو_٢٠٢٦.txt")
            assertTrue("Extracted Arabic file missing for ${fmt.name}", extracted.exists())
            assertEquals("محتوى عربي كامل داخل الأرشيف", extracted.readText(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun `8_nested_folders_structure_preserved`() = runTest {
        val base = tempFolder.newFolder("nested_struct_src")
        val deepDir = File(base, "a/b/c/d").apply { mkdirs() }
        File(deepDir, "leaf.txt").writeText("Deep Leaf")

        val zip = File(tempFolder.root, "deep_tree.zip")
        UniversalArchiveEngine.createArchive(CompressionRequest(listOf(File(base, "a")), zip, ArchiveFormat.ZIP))

        val outDir = tempFolder.newFolder("out_deep")
        UniversalArchiveEngine.extractArchive(ExtractionRequest(zip, outDir))
        val leaf = File(outDir, "a/b/c/d/leaf.txt")
        assertTrue(leaf.exists())
        assertEquals("Deep Leaf", leaf.readText())
    }

    @Test
    fun `9_corrupted_archive_throws_clear_error`() = runTest {
        val corruptZip = File(tempFolder.root, "broken.zip").apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x01, 0x7F, 0x7F))
        }
        val outDir = tempFolder.newFolder("out_corrupt")
        var threwCorrupted = false
        try {
            UniversalArchiveEngine.extractArchive(ExtractionRequest(corruptZip, outDir))
        } catch (_: CorruptedArchiveException) {
            threwCorrupted = true
        }
        assertTrue("Expected CorruptedArchiveException", threwCorrupted)
    }

    @Test
    fun `10_mismatched_extension_detected_and_extracted`() = runTest {
        val src = File(tempFolder.root, "real_data.txt").apply { writeText("Hidden inside fake JPG") }
        val disguisedArchive = File(tempFolder.root, "vacation_photo.jpg")
        UniversalArchiveEngine.createArchive(
            CompressionRequest(listOf(src), disguisedArchive, ArchiveFormat.ZIP)
        )

        val rec = FileRecognizer.inspectFile(disguisedArchive)
        assertEquals("zip", rec.detectedExtension)
        assertEquals("jpg", rec.declaredExtension)
        assertTrue(rec.isExtensionMismatch)
        assertTrue(rec.isArchive)

        val outDir = tempFolder.newFolder("out_mismatch")
        val outcome = UniversalArchiveEngine.extractArchive(ExtractionRequest(disguisedArchive, outDir))
        assertEquals(1, outcome.extractedFilesCount)
        assertEquals("Hidden inside fake JPG", File(outDir, "real_data.txt").readText())
    }

    @Test
    fun `11_large_file_handling_and_zip_slip_zip_bomb_security`() = runTest {
        // Large 4 MB compressible payload
        val largeFile = File(tempFolder.root, "large_payload.bin").apply {
            writeBytes(ByteArray(4 * 1024 * 1024) { (it % 251).toByte() })
        }
        val largeZip = File(tempFolder.root, "large_test.zip")
        UniversalArchiveEngine.createArchive(CompressionRequest(listOf(largeFile), largeZip, ArchiveFormat.ZIP))

        val outLarge = tempFolder.newFolder("out_large")
        val outcome = UniversalArchiveEngine.extractArchive(ExtractionRequest(largeZip, outLarge))
        assertEquals(4L * 1024L * 1024L, outcome.totalExtractedBytes)

        // Zip Bomb safety limit test (cap at 512 KB)
        val outBlocked = tempFolder.newFolder("out_bomb_blocked")
        var blockedByBudget = false
        try {
            UniversalArchiveEngine.extractArchive(
                ExtractionRequest(
                    archiveFile = largeZip,
                    destinationDir = outBlocked,
                    safetyLimits = ArchiveSafetyLimits(maxTotalUncompressedBytes = 512L * 1024L)
                )
            )
        } catch (_: ZipBombException) {
            blockedByBudget = true
        }
        assertTrue("Expected ZipBombException", blockedByBudget)

        // Zip Slip / Path Traversal test
        val evilZip = File(tempFolder.root, "evil_slip.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../etc/passwd"))
            zos.write("pwned".toByteArray())
            zos.closeEntry()
        }
        var blockedSlip = false
        try {
            UniversalArchiveEngine.extractArchive(ExtractionRequest(evilZip, tempFolder.newFolder("out_slip")))
        } catch (_: PathSecurityGuard.PathTraversalException) {
            blockedSlip = true
        }
        assertTrue("Expected PathTraversalException", blockedSlip)
    }

    @Test
    fun `12_nested_archive_inside_archive_smart_extractor`() = runTest {
        val innerTxt = File(tempFolder.root, "inner_message.txt").apply { writeText("Inside Nested Archive!") }
        val innerZip = File(tempFolder.root, "inner_bundle.zip")
        UniversalArchiveEngine.createArchive(CompressionRequest(listOf(innerTxt), innerZip, ArchiveFormat.ZIP))

        val outerTxt = File(tempFolder.root, "outer_note.txt").apply { writeText("Outer Note") }
        val outerZip = File(tempFolder.root, "outer_bundle.zip")
        UniversalArchiveEngine.createArchive(CompressionRequest(listOf(outerTxt, innerZip), outerZip, ArchiveFormat.ZIP))

        val report = SmartExtractorEngine.analyzeFile(outerZip)
        assertEquals(1, report.nestedArchiveEntries.size)

        val smartOut = tempFolder.newFolder("out_smart_nested")
        val res = SmartExtractorEngine.extractAllNestedArchives(outerZip, smartOut)
        assertTrue(res.nestedArchivesExtracted >= 1)
        assertTrue(File(smartOut, "outer_note.txt").exists())
        assertTrue(File(smartOut, "inner_bundle_extracted/inner_message.txt").exists())
    }

    // --- Helper: Spec-compliant stored RAR5 builder for deterministic unit testing ---
    private fun buildValidRar5StoredArchive(fileName: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        // RAR5 Signature (8 bytes)
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00))

        // Block 1: Main Archive Header (Type = 1, Flags = 0)
        val mainBody = ByteArrayOutputStream().apply {
            writeVInt(1L) // Header type 1 (Main)
            writeVInt(0L) // Header flags
            writeVInt(0L) // Archive flags
        }.toByteArray()
        out.write(wrapRar5Block(mainBody))

        // Block 2: File Header (Type = 2)
        val nameBytes = fileName.toByteArray(StandardCharsets.UTF_8)
        val dataCrc = CRC32().apply { update(payload) }.value
        val fileBody = ByteArrayOutputStream().apply {
            writeVInt(2L) // Header type 2 (File)
            writeVInt(0x0001L) // Header flags: HAS_EXTRA? No, bit 0x02 = HAS_DATA_AREA
            // Wait: in RAR5, Header flags bit 0x0002 = extra area, 0x0002? Let's use exact flags:
            // Bit 0 (0x01): extra area present, Bit 1 (0x02): data area present
        }
        // Rebuild cleanly with exact bit 0x02 = data area present
        val exactFileBody = ByteArrayOutputStream().apply {
            writeVInt(2L) // Header type 2 (File)
            writeVInt(0x02L) // Header flags: 0x02 = data area present
            writeVInt(payload.size.toLong()) // Data size
            writeVInt(0x04L) // File flags: CRC32 present (0x04)
            writeVInt(payload.size.toLong()) // Unpacked size
            writeVInt(0x20L) // File attributes
            writeUint32LE(dataCrc) // Data CRC32
            writeVInt(0L) // Compression info: version=0, solid=0, method=0 (Store)
            writeVInt(3L) // Host OS: Unix
            writeVInt(nameBytes.size.toLong())
            write(nameBytes)
        }.toByteArray()
        out.write(wrapRar5Block(exactFileBody))
        out.write(payload)

        // Block 3: End of Archive Header (Type = 5, Flags = 0)
        val endBody = ByteArrayOutputStream().apply {
            writeVInt(5L)
            writeVInt(0L)
            writeVInt(0L)
        }.toByteArray()
        out.write(wrapRar5Block(endBody))

        return out.toByteArray()
    }

    private fun wrapRar5Block(headerBody: ByteArray): ByteArray {
        val sizeBytes = encodeVInt(headerBody.size.toLong())
        val crcInput = sizeBytes + headerBody
        val crc = CRC32().apply { update(crcInput) }.value
        val block = ByteArrayOutputStream()
        block.writeUint32LE(crc)
        block.write(crcInput)
        return block.toByteArray()
    }

    private fun encodeVInt(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (true) {
            var b = (v and 0x7FL).toInt()
            v = v ushr 7
            if (v != 0L) b = b or 0x80
            out.write(b)
            if (v == 0L) break
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeVInt(value: Long) {
        write(encodeVInt(value))
    }

    private fun ByteArrayOutputStream.writeUint32LE(value: Long) {
        write((value and 0xFF).toInt())
        write(((value ushr 8) and 0xFF).toInt())
        write(((value ushr 16) and 0xFF).toInt())
        write(((value ushr 24) and 0xFF).toInt())
    }
}
