package com.example.core.archive

import java.io.File

data class MultiPartAnalysis(
    val isMultiPart: Boolean,
    val parts: List<File>,
    val missingParts: List<String>,
    val kind: MultiPartKind
)

enum class MultiPartKind {
    NONE,
    RAR_PART,       // name.part1.rar, name.part2.rar
    RAR_LEGACY,     // name.rar, name.r00, name.r01
    ZIP_SPLIT,      // name.z01, name.z02, ..., name.zip
    NUMERIC_SPLIT   // name.7z.001, name.7z.002 or file.001, file.002
}

object MultiPartResolver {

    private val rarPartRegex = Regex("""^(.+?)\.part(\d+)\.rar$""", RegexOption.IGNORE_CASE)
    private val rarLegacyRegex = Regex("""^(.+?)\.r(\d{2,3})$""", RegexOption.IGNORE_CASE)
    private val zipSplitRegex = Regex("""^(.+?)\.z(\d{2,3})$""", RegexOption.IGNORE_CASE)
    private val numericSplitRegex = Regex("""^(.+?)\.(\d{3})$""")

    fun analyze(archiveFile: File): MultiPartAnalysis {
        val parent = archiveFile.parentFile ?: return MultiPartAnalysis(false, listOf(archiveFile), emptyList(), MultiPartKind.NONE)
        val name = archiveFile.name
        val siblings = parent.listFiles()?.toList().orEmpty()

        // Case 1: *.part1.rar
        rarPartRegex.matchEntire(name)?.let { match ->
            val base = match.groupValues[1]
            val found = siblings.mapNotNull { f ->
                rarPartRegex.matchEntire(f.name)?.let { m ->
                    if (m.groupValues[1].equals(base, ignoreCase = true)) {
                        m.groupValues[2].toInt() to f
                    } else null
                }
            }.sortedBy { it.first }
            val maxNum = found.maxOfOrNull { it.first } ?: 1
            val padWidth = match.groupValues[2].length
            val existingNums = found.map { it.first }.toSet()
            val missing = (1..maxNum).filter { it !in existingNums }.map { num ->
                "$base.part${num.toString().padStart(padWidth, '0')}.rar"
            }
            return MultiPartAnalysis(
                isMultiPart = found.size > 1 || missing.isNotEmpty(),
                parts = found.map { it.second },
                missingParts = missing,
                kind = MultiPartKind.RAR_PART
            )
        }

        // Case 2: *.7z.001 or *.001
        numericSplitRegex.matchEntire(name)?.let { match ->
            val base = match.groupValues[1]
            val found = siblings.mapNotNull { f ->
                numericSplitRegex.matchEntire(f.name)?.let { m ->
                    if (m.groupValues[1].equals(base, ignoreCase = true)) {
                        m.groupValues[2].toInt() to f
                    } else null
                }
            }.sortedBy { it.first }
            val maxNum = found.maxOfOrNull { it.first } ?: 1
            val existingNums = found.map { it.first }.toSet()
            val missing = (1..maxNum).filter { it !in existingNums }.map { num ->
                "$base.${num.toString().padStart(3, '0')}"
            }
            return MultiPartAnalysis(
                isMultiPart = found.size > 1 || missing.isNotEmpty(),
                parts = found.map { it.second },
                missingParts = missing,
                kind = MultiPartKind.NUMERIC_SPLIT
            )
        }

        // Case 3: Split ZIP (name.zip + name.z01, name.z02...)
        val baseWithoutZip = if (name.endsWith(".zip", ignoreCase = true)) name.dropLast(4) else null
        val zMatch = zipSplitRegex.matchEntire(name)
        val zipBase = baseWithoutZip ?: zMatch?.groupValues?.get(1)
        if (zipBase != null) {
            val zParts = siblings.mapNotNull { f ->
                zipSplitRegex.matchEntire(f.name)?.let { m ->
                    if (m.groupValues[1].equals(zipBase, ignoreCase = true)) m.groupValues[2].toInt() to f else null
                }
            }.sortedBy { it.first }
            val mainZip = siblings.firstOrNull { it.name.equals("$zipBase.zip", ignoreCase = true) }
            if (zParts.isNotEmpty()) {
                val maxNum = zParts.maxOf { it.first }
                val existingNums = zParts.map { it.first }.toSet()
                val missing = mutableListOf<String>()
                for (i in 1..maxNum) {
                    if (i !in existingNums) missing.add("$zipBase.z${i.toString().padStart(2, '0')}")
                }
                if (mainZip == null) missing.add("$zipBase.zip")
                val allParts = zParts.map { it.second } + listOfNotNull(mainZip)
                return MultiPartAnalysis(true, allParts, missing, MultiPartKind.ZIP_SPLIT)
            }
        }

        // Case 4: Legacy RAR (name.rar + name.r00, name.r01...)
        val baseWithoutRar = if (name.endsWith(".rar", ignoreCase = true)) name.dropLast(4) else null
        val rMatch = rarLegacyRegex.matchEntire(name)
        val rarBase = baseWithoutRar ?: rMatch?.groupValues?.get(1)
        if (rarBase != null) {
            val rParts = siblings.mapNotNull { f ->
                rarLegacyRegex.matchEntire(f.name)?.let { m ->
                    if (m.groupValues[1].equals(rarBase, ignoreCase = true)) m.groupValues[2].toInt() to f else null
                }
            }.sortedBy { it.first }
            val mainRar = siblings.firstOrNull { it.name.equals("$rarBase.rar", ignoreCase = true) }
            if (rParts.isNotEmpty()) {
                val maxNum = rParts.maxOf { it.first }
                val existing = rParts.map { it.first }.toSet()
                val missing = mutableListOf<String>()
                if (mainRar == null) missing.add("$rarBase.rar")
                for (i in 0..maxNum) {
                    if (i !in existing) missing.add("$rarBase.r${i.toString().padStart(2, '0')}")
                }
                val allParts = listOfNotNull(mainRar) + rParts.map { it.second }
                return MultiPartAnalysis(true, allParts, missing, MultiPartKind.RAR_LEGACY)
            }
        }

        return MultiPartAnalysis(false, listOf(archiveFile), emptyList(), MultiPartKind.NONE)
    }
}
