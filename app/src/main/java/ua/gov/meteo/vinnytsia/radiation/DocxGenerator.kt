package ua.gov.meteo.vinnytsia.radiation

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class GeneratedReport(
    val fileName: String,
    val workFile: File,
    val sha256: String,
    val sizeBytes: Long,
    val radiation: Int,
    val operator: String,
    val utcSlotKey: String
)

object DocxGenerator {
    private const val CUSTOM_TEMPLATE_NAME = "custom_template.docx"

    fun hasCustomTemplate(context: Context): Boolean {
        return File(context.filesDir, CUSTOM_TEMPLATE_NAME).exists()
    }

    fun saveCustomTemplate(context: Context, inputStream: InputStream) {
        val dest = File(context.filesDir, CUSTOM_TEMPLATE_NAME)
        FileOutputStream(dest).use { out ->
            inputStream.copyTo(out)
        }
    }

    private fun openTemplateStream(context: Context): InputStream {
        val custom = File(context.filesDir, CUSTOM_TEMPLATE_NAME)
        return if (custom.exists()) {
            FileInputStream(custom)
        } else {
            context.assets.open("template.docx")
        }
    }

    fun generate(
        context: Context,
        slotInfo: ControlSlot,
        radiation: Int,
        operator: String
    ): GeneratedReport {
        val slot = slotInfo.slotLocal
        val measure = slotInfo.measureTime

        val replacements = mapOf(
            "[[H]]" to slot.format(DateTimeFormatter.ofPattern("HH")),
            "[[D]]" to slot.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
            "[[MD]]" to measure.format(DateTimeFormatter.ofPattern("dd.MM.yy")),
            "[[MT]]" to measure.format(DateTimeFormatter.ofPattern("HH:mm")),
            "[[R]]" to radiation.toString(),
            "[[O]]" to operator
        )

        val fileName = "${AppConfig.FILE_PREFIX}${slot.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}р. ${slot.format(DateTimeFormatter.ofPattern("HH"))}.00.docx"

        val reportsDir = File(context.filesDir, "reports")
        if (!reportsDir.exists()) reportsDir.mkdirs()

        // Видаляємо попередній робочий файл, залишаючи лише актуальний для відправки
        reportsDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.startsWith(AppConfig.FILE_PREFIX) && old.name != fileName) {
                old.delete()
            }
        }

        val workFile = File(reportsDir, fileName)
        val tempFile = File(context.cacheDir, "temp_report_${System.currentTimeMillis()}.docx")

        try {
            openTemplateStream(context).use { tplIn ->
                ZipInputStream(tplIn).use { zis ->
                    ZipOutputStream(FileOutputStream(tempFile)).use { zos ->
                        var entry: ZipEntry? = zis.nextEntry
                        var foundDocumentXml = false

                        while (entry != null) {
                            val newEntry = ZipEntry(entry.name)
                            zos.putNextEntry(newEntry)

                            if (entry.name == "word/document.xml") {
                                foundDocumentXml = true
                                var xml = zis.readBytes().toString(Charsets.UTF_8)
                                for ((token, value) in replacements) {
                                    if (!xml.contains(token)) {
                                        throw IllegalStateException("У шаблоні не знайдено службовий маркер $token.")
                                    }
                                    xml = xml.replace(token, value)
                                }
                                zos.write(xml.toByteArray(Charsets.UTF_8))
                            } else {
                                zis.copyTo(zos)
                            }

                            zos.closeEntry()
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }

                        if (!foundDocumentXml) {
                            throw IllegalStateException("У шаблоні не знайдено word/document.xml.")
                        }
                    }
                }
            }

            tempFile.copyTo(workFile, overwrite = true)

            val sha256 = computeSha256(workFile)
            return GeneratedReport(
                fileName = fileName,
                workFile = workFile,
                sha256 = sha256,
                sizeBytes = workFile.length(),
                radiation = radiation,
                operator = operator,
                utcSlotKey = slotInfo.utcSlotKey
            )
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(8192)
            var read: Int
            while (fis.read(buf).also { read = it } != -1) {
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
