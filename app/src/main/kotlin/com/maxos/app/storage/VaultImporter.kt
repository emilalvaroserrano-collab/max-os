package com.maxos.app.storage

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Parses exported password CSVs. Contents are read by app code only: never logged, never sent to a model. */
object VaultImporter {
    private val HEADERS = mapOf(
        "name" to "label", "title" to "label", "url" to "appOrSite", "site" to "appOrSite",
        "username" to "username", "user" to "username", "email" to "username",
        "password" to "secret", "note" to "note",
        // Bitwarden
        "login_uri" to "appOrSite", "login_username" to "username", "login_password" to "secret"
    )
    private val REQUIRED = setOf("appOrSite", "username", "secret")

    const val MAX_BYTES = 2 * 1024 * 1024

    data class Result(val entries: List<VaultEntry>, val duplicates: Int, val skipped: Int)

    fun parse(csv: String): Result {
        val rows = parseCsv(csv)
        if (rows.isEmpty()) return Result(emptyList(), 0, 0)
        val header = rows.first().map { it.removePrefix("\uFEFF").trim().lowercase() }
        // One entry per column, unrecognised ones included, so values are matched by their real position.
        val columns = header.map { HEADERS[it] }
        if (!REQUIRED.all { it in columns }) return Result(emptyList(), 0, rows.size - 1)
        val seen = HashSet<String>()
        val out = ArrayList<VaultEntry>()
        var duplicates = 0
        var skipped = 0
        rows.drop(1).forEach { row ->
            val fields = HashMap<String, String>()
            columns.forEachIndexed { i, key -> if (key != null && i < row.size) fields[key] = row[i] }
            val label = fields["label"]?.takeIf { it.isNotBlank() } ?: fields["appOrSite"].orEmpty()
            val site = fields["appOrSite"].orEmpty()
            val user = fields["username"].orEmpty()
            val secret = fields["secret"].orEmpty()
            if (site.isBlank() || user.isBlank() || secret.isBlank()) {
                skipped++
                return@forEach
            }
            if (!seen.add("$site|$user")) {
                duplicates++
                return@forEach
            }
            out += VaultEntry(label, user, site, secret)
        }
        return Result(out, duplicates, skipped)
    }

    /** The file's text, or null when it is bigger than any password export. */
    fun read(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toString(Charsets.UTF_8.name())
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
    }

    /** RFC-4180 style: quoted fields, embedded commas and escaped quotes. */
    private fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"' && i + 1 < text.length && text[i + 1] == '"') {
                    field.append('"')
                    i++
                } else if (c == '"') {
                    quoted = false
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true

                    ',' -> {
                        row += field.toString()
                        field.setLength(0)
                    }

                    '\n' -> {
                        row += field.toString().trimEnd('\r')
                        rows += row.toList()
                        row.clear()
                        field.setLength(0)
                    }

                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row.toList()
        }
        return rows
    }
}

/** What to tell the user. [added] is null when nothing was imported. */
data class Imported(val message: String, val added: Int? = null)

/** Parses an export and adds it to the vault. A file that isn't usable is refused before any unlock prompt. */
suspend fun Vault.importCsv(input: InputStream): Imported {
    val text = VaultImporter.read(input) ?: return Imported("That file is too large to be a password export.")
    val parsed = VaultImporter.parse(text)
    if (parsed.entries.isEmpty()) return Imported("No passwords found. Export a CSV with site, username and password columns.")
    val added = import(parsed.entries) ?: return Imported("Not unlocked, so nothing was imported. A screen lock is required.")
    val kept = parsed.entries.size - added
    val notes = listOfNotNull(
        "$kept already saved or over the limit".takeIf { kept > 0 },
        "${parsed.duplicates} duplicate rows".takeIf { parsed.duplicates > 0 },
        "${parsed.skipped} incomplete rows".takeIf { parsed.skipped > 0 }
    )
    val summary = "Imported $added." + if (notes.isEmpty()) "" else notes.joinToString(", ", prefix = " Skipped: ", postfix = ".")
    return Imported(summary, added)
}
