package com.maxos.app.code

data class SandboxResult(val ok: Boolean, val output: String)

interface CodeSandbox {
    val kind: String

    /** False when this kind of project can't be run or checked on the phone. */
    val runnable: Boolean get() = true
    suspend fun verify(project: CodeProject): SandboxResult
    suspend fun run(project: CodeProject, file: String?, args: String): SandboxResult
    suspend fun test(project: CodeProject): SandboxResult
}

/** Anything but a web project: the files are written and kept, but Android has nothing to run them with. */
class NoSandbox(override val kind: String) : CodeSandbox {
    override val runnable = false
    private fun explain() = SandboxResult(false, "Max can't run $kind code on this phone. The files are saved; export them to run them elsewhere.")
    override suspend fun verify(project: CodeProject) = explain()
    override suspend fun run(project: CodeProject, file: String?, args: String) = explain()
    override suspend fun test(project: CodeProject) = explain()
}

/** Offline web projects: static checks here, preview in Max Studio's code screen. */
class WebSandbox : CodeSandbox {
    override val kind = "web"

    override suspend fun verify(project: CodeProject): SandboxResult {
        val index = project.files.firstOrNull { it.path == "index.html" }
            ?: return SandboxResult(false, "index.html is missing.")
        if (index.content.isBlank()) return SandboxResult(false, "index.html is empty.")
        val refs = Regex("""(?:src|href)\s*=\s*["']([^"']+)["']""").findAll(index.content).map { it.groupValues[1] }
        val missing = refs.mapNotNull { ref ->
            val clean = normaliseRef(ref)
            when {
                clean == null -> null
                project.files.none { it.path == clean } -> clean
                else -> null
            }
        }.firstOrNull()
        if (missing != null) return SandboxResult(false, "Missing local file referenced by index.html: $missing")
        return SandboxResult(true, "Web project is ready to preview.")
    }

    private fun normaliseRef(ref: String): String? {
        val clean = ref.trim().substringBefore('?').substringBefore('#').removePrefix("./")
        return when {
            clean.isBlank() -> null
            clean.startsWith("http://") || clean.startsWith("https://") -> null
            clean.startsWith("data:") || clean.startsWith("mailto:") || clean.startsWith("javascript:") -> null
            clean.startsWith("#") || clean.startsWith("/") -> null
            !CodeProjectStore.validPath(clean) -> clean
            else -> clean
        }
    }

    override suspend fun run(project: CodeProject, file: String?, args: String): SandboxResult = verify(project)

    override suspend fun test(project: CodeProject): SandboxResult = verify(project)
}

fun sandboxFor(kind: String): CodeSandbox = if (kind == "web") WebSandbox() else NoSandbox(kind)

/** Writes a project as a zip with validated relative paths. */
object CodeZip {
    fun zip(project: CodeProject): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            project.files.sortedBy { it.path }.forEach { f ->
                if (!CodeProjectStore.validPath(f.path)) return@forEach
                z.putNextEntry(java.util.zip.ZipEntry(f.path))
                z.write(f.content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
