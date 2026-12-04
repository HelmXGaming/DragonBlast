package com.dfdx047.dragonblast.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * What a mod does once it is installed.
 *
 * REPLACEMENT mods carry a `data/...` tree: the engine lays those files over the game's own in memory
 * (SDK patch 0049, `--mods_overlay_list`), so the extracted game on disk is never touched.
 *
 * CHARACTER mods (`.rb2mod` packages from the PC port's Mod Manager) add a new fighter by ID. They are
 * stored and listed, but the engine has no character loader yet, so they cannot be switched on.
 *
 * An `afs/<archive name>/<entry index>.bin` file replaces entry <index> of that archive (SDK patch 0050): the
 * game finds its assets by archive entry, so this is how skin, costume and moveset mods reach it.
 */
enum class ModKind { REPLACEMENT, CHARACTER }

data class Mod(
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val description: String,
    val kind: ModKind,
    val enabled: Boolean,
    val sizeBytes: Long,
    val fileCount: Int,
    val characterIds: List<Int>,
    val preview: File?,
    val installedAt: Long,
    /** Folder of the mod's content that the engine overlays (REPLACEMENT only). */
    val overlayRoot: File?,
)

class ModException(val reason: Reason, val detail: String = "") : Exception(detail) {
    enum class Reason { OPEN, UNSUPPORTED_FORMAT, NOT_A_MOD, NO_SPACE, TOO_BIG, IO }
}

/**
 * Mods live in `<files>/mods/<id>/`: `dragonblast_mod.json` (our own metadata and the on/off switch) and
 * `content/` (the unpacked archive). `<files>/mods/active.txt` lists the enabled overlay folders, one per
 * line, newest install first; the game shell passes it to the engine as `--mods_overlay_list`.
 */
object ModStore {
    private const val META = "dragonblast_mod.json"
    private const val CONTENT = "content"
    private const val MAX_FILES = 60_000
    private const val MAX_BYTES = 6L shl 30

    /** Tests point this at a temp folder; the app leaves it null and uses the app files folder. */
    internal var rootOverride: File? = null

    val dir get() = File(rootOverride ?: AppPaths.root, "mods")
    val activeList get() = File(dir, "active.txt")

    fun list(): List<Mod> {
        val folders = dir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return emptyList()
        return folders.mapNotNull { read(it) }.sortedByDescending { it.installedAt }
    }

    private fun read(folder: File): Mod? {
        val meta = File(folder, META)
        val o = runCatching { JSONObject(meta.readText()) }.getOrNull() ?: return null
        val content = File(folder, CONTENT)
        val kind = if (o.optString("kind") == "character") ModKind.CHARACTER else ModKind.REPLACEMENT
        val ids = o.optJSONArray("characterIds")?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: emptyList()
        val previewRel = o.optString("preview")
        val root = o.optString("overlayRoot")
        return Mod(
            id = folder.name,
            name = o.optString("name", folder.name),
            author = o.optString("author"),
            version = o.optString("version"),
            description = o.optString("description"),
            kind = kind,
            // A character mod cannot run yet, so it never counts as on.
            enabled = o.optBoolean("enabled", false) && kind == ModKind.REPLACEMENT,
            sizeBytes = o.optLong("size"),
            fileCount = o.optInt("files"),
            characterIds = ids,
            preview = if (previewRel.isNotEmpty()) File(content, previewRel).takeIf { it.isFile } else null,
            installedAt = o.optLong("installedAt"),
            overlayRoot = if (kind == ModKind.REPLACEMENT) (if (root.isEmpty()) content else File(content, root)) else null,
        )
    }

    /** Unpacks a .zip / .rb2mod picked by the player into its own folder and returns the new mod. */
    fun import(context: Context, uri: Uri, displayName: String): Mod {
        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: Exception) {
            null
        } ?: throw ModException(ModException.Reason.OPEN)
        return importStream(stream, displayName)
    }

    internal fun importStream(stream: java.io.InputStream, displayName: String): Mod {
        dir.mkdirs()
        val partial = File(dir, ".partial-${System.currentTimeMillis()}")
        try {
            stream.buffered().use { input ->
                input.mark(8)
                val head = ByteArray(6)
                val n = input.read(head)
                input.reset()
                if (n >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
                    // zip (a .rb2mod is a zip)
                } else if (n >= 4 && (head[0] == 0x37.toByte() || head[0] == 'R'.code.toByte())) {
                    throw ModException(ModException.Reason.UNSUPPORTED_FORMAT) // 7z / rar
                } else {
                    throw ModException(ModException.Reason.NOT_A_MOD)
                }
                val content = File(partial, CONTENT)
                val (count, bytes) = unzip(input, content)
                return finish(partial, content, displayName, count, bytes)
            }
        } catch (e: ModException) {
            partial.deleteRecursively()
            throw e
        } catch (e: IOException) {
            partial.deleteRecursively()
            throw ModException(ModException.Reason.IO, e.message ?: "")
        } catch (e: Exception) {
            partial.deleteRecursively()
            throw ModException(ModException.Reason.IO, e.message ?: "")
        }
    }

    private fun unzip(input: java.io.InputStream, into: File): Pair<Int, Long> {
        val base = into.canonicalFile
        base.mkdirs()
        var files = 0
        var total = 0L
        ZipInputStream(input, Charsets.UTF_8).use { zip ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name.replace('\\', '/').trimStart('/')
                if (e.isDirectory || name.isEmpty()) continue
                val out = File(base, name).canonicalFile
                // Zip-slip: nothing may land outside the mod's own folder.
                if (!out.path.startsWith(base.path + File.separator)) throw ModException(ModException.Reason.NOT_A_MOD, name)
                if (++files > MAX_FILES) throw ModException(ModException.Reason.TOO_BIG)
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    while (true) {
                        val r = zip.read(buf)
                        if (r < 0) break
                        total += r
                        if (total > MAX_BYTES) throw ModException(ModException.Reason.TOO_BIG)
                        o.write(buf, 0, r)
                    }
                }
                if (files % 64 == 0 && base.usableSpace < (64L shl 20)) throw ModException(ModException.Reason.NO_SPACE)
            }
        }
        if (files == 0) throw ModException(ModException.Reason.NOT_A_MOD)
        return files to total
    }

    private fun finish(partial: File, content: File, displayName: String, files: Int, bytes: Long): Mod {
        // The manifest of a .rb2mod, at the top or one folder down.
        val manifestFile = content.walkTopDown().maxDepth(2).firstOrNull { it.isFile && (it.name.equals("rb2mod.json", true) || it.name.equals("mod.json", true)) }
        val manifest = manifestFile?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        val packages = manifest?.optJSONArray("packages") ?: JSONArray()
        val isCharacter = (0 until packages.length()).any { packages.optJSONObject(it)?.optString("kind") == "character" } ||
            content.walkTopDown().maxDepth(3).any { it.isFile && it.name.equals("character.json", true) }
        val ids = (0 until packages.length()).mapNotNull { packages.optJSONObject(it)?.takeIf { p -> p.has("id") }?.optInt("id") }

        var overlayRel = ""
        if (!isCharacter) {
            // Replacement mod: the shallowest folder that holds a `data` folder (whole files) or an `afs` folder
            // (entries of the st_pack_*.afs archives, afs/<archive>/<index>.bin) is the overlay root.
            val dataDir = content.walkTopDown().maxDepth(4)
                .filter { it.isDirectory && (it.name.equals("data", true) || it.name.equals("afs", true)) }
                .minByOrNull { it.relativeTo(content).path.count { c -> c == File.separatorChar } }
                ?: throw ModException(ModException.Reason.NOT_A_MOD)
            overlayRel = (dataDir.parentFile ?: content).relativeTo(content).path
        }

        val name = (manifest?.optString("name")?.takeIf { it.isNotBlank() }
            ?: displayName.substringBeforeLast('.').ifBlank { "Mod" }).trim()
        // A mod with the same name is an update: it replaces the old copy and keeps its on/off state.
        val previous = list().firstOrNull { it.name.equals(name, true) }
        previous?.let { File(dir, it.id).deleteRecursively() }
        val id = slug(name) + "-" + java.lang.Long.toString(System.currentTimeMillis(), 36)

        val meta = JSONObject()
            .put("name", name)
            .put("author", manifest?.optString("author") ?: "")
            .put("version", manifest?.optString("version") ?: "")
            .put("description", manifest?.optString("description") ?: "")
            .put("kind", if (isCharacter) "character" else "replacement")
            .put("enabled", previous?.enabled ?: !isCharacter)
            .put("overlayRoot", overlayRel)
            .put("characterIds", JSONArray(ids))
            .put("preview", manifest?.optString("preview")?.let { rel ->
                val base = manifestFile?.parentFile ?: content
                File(base, rel).takeIf { rel.isNotEmpty() && it.isFile }?.relativeTo(content)?.path ?: ""
            } ?: "")
            .put("size", bytes)
            .put("files", files)
            .put("installedAt", System.currentTimeMillis())
        File(partial, META).writeText(meta.toString(2))
        val target = File(dir, id)
        if (!partial.renameTo(target)) throw ModException(ModException.Reason.IO, "rename")
        return read(target) ?: throw ModException(ModException.Reason.IO, "metadata")
    }

    private fun slug(s: String): String =
        s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "mod" }

    fun setEnabled(id: String, enabled: Boolean) {
        val f = File(File(dir, id), META)
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return
        o.put("enabled", enabled)
        f.writeText(o.toString(2))
    }

    fun delete(id: String) {
        if (id.isEmpty() || id.contains('/') || id.startsWith(".")) return
        File(dir, id).deleteRecursively()
    }

    /**
     * Rewrites active.txt for the engine: the overlay folders of the enabled replacement mods, newest first
     * (the first line wins when two mods replace the same file). Nothing is written while the master switch
     * is off or no mod is on, and the file is removed so the engine skips the overlay altogether.
     */
    fun writeActive(master: Boolean) {
        val roots = if (master) list().filter { it.enabled && it.kind == ModKind.REPLACEMENT }.mapNotNull { it.overlayRoot } else emptyList()
        if (roots.isEmpty()) {
            activeList.delete()
            return
        }
        dir.mkdirs()
        activeList.writeText(roots.joinToString("\n") { it.absolutePath } + "\n")
    }

    /** Character IDs claimed by more than one enabled-or-not character mod: the PC Mod Manager warns about these too. */
    fun idConflicts(mods: List<Mod>): Set<Int> =
        mods.filter { it.kind == ModKind.CHARACTER }.flatMap { it.characterIds.distinct() }
            .groupingBy { it }.eachCount().filterValues { it > 1 }.keys
}
