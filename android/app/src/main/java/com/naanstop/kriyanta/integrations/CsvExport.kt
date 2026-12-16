package com.naanstop.kriyanta.integrations

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.naanstop.kriyanta.core.Sheet
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A local sheet as a CSV file in filesDir/exports, shared through the FileProvider (opens in Excel / Sheets). */
object CsvExport {

    /** Writes the CSV and returns its content:// Uri (FileProvider authority "<applicationId>.files"). */
    fun export(context: Context, sheet: Sheet): Uri {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val safe = sheet.name.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifEmpty { "sheet" }
        val file = File(dir, "$safe-$stamp.csv")
        // UTF-8 BOM so Excel shows ₹ and Devanagari correctly.
        file.writeText("﻿" + toCsv(sheet), Charsets.UTF_8)
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /** A chooser that shares the exported CSV (Sheets, Excel, Drive, WhatsApp, Gmail...). Start it from an Activity. */
    fun shareIntent(context: Context, uri: Uri, title: String = "Share sheet"): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also {
            if (context !is android.app.Activity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** RFC 4180 CSV: header row from sheet.columns, then one line per row (missing cells are empty). Pure. */
    fun toCsv(sheet: Sheet): String {
        val sb = StringBuilder()
        sb.append(sheet.columns.joinToString(",") { escape(it) }).append("\r\n")
        for (row in sheet.rows) {
            sb.append(sheet.columns.joinToString(",") { col ->
                val v = row[col]
                escape(if (v == null || v is JsonNull) "" else v.contentOrNull ?: "")
            }).append("\r\n")
        }
        return sb.toString()
    }

    private fun escape(s: String): String {
        // Leading = + - @ would run as a formula in Excel / Sheets (CSV injection from a customer's message).
        val safe = if (s.isNotEmpty() && s[0] in "=+-@" && s.toDoubleOrNull() == null) "'$s" else s
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
