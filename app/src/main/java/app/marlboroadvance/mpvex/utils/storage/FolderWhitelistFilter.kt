package app.marlboroadvance.mpvex.utils.storage

import java.io.File

/**
 * Pure allowlist (whitelist) directory filtering helpers.
 * Keeps path normalization and matching deterministic and unit-testable.
 */
object FolderWhitelistFilter {
  fun normalizePath(path: String): String {
    val cleaned = path.trim().replace('\\', '/')
    if (cleaned == "/") return "/"
    return cleaned.trimEnd('/')
  }

  /**
   * Returns true if [folderPath] matches a whitelisted directory.
   * When [includeSubfolders] is true, any nested descendant directory also matches.
   * When [whitelistedFolders] is empty, strictly returns false.
   */
  fun isFolderAllowed(
    folderPath: String,
    whitelistedFolders: Set<String>,
    includeSubfolders: Boolean,
  ): Boolean {
    if (whitelistedFolders.isEmpty()) return false
    val target = normalizePath(folderPath)
    if (target.isEmpty()) return false

    return whitelistedFolders.any { rawAllowed ->
      val allowed = normalizePath(rawAllowed)
      if (allowed.isEmpty()) return false
      if (target == allowed) return true
      if (!includeSubfolders) return false
      if (allowed == "/") target.startsWith("/") else target.startsWith("$allowed/")
    }
  }

  /**
   * Partitions whitelisted folders into (accessible, inaccessible) pairs so
   * deleted folders or revoked permissions are flagged or pruned safely without crashing.
   */
  fun partitionAccessible(
    whitelistedFolders: Set<String>,
    existsAndReadable: (String) -> Boolean = { path ->
      runCatching {
        val dir = File(path)
        dir.exists() && dir.isDirectory && dir.canRead()
      }.getOrDefault(false)
    },
  ): Pair<Set<String>, Set<String>> {
    val accessible = LinkedHashSet<String>()
    val inaccessible = LinkedHashSet<String>()
    for (raw in whitelistedFolders) {
      val norm = normalizePath(raw)
      if (norm.isEmpty()) continue
      if (existsAndReadable(norm)) {
        accessible += norm
      } else {
        inaccessible += norm
      }
    }
    return accessible to inaccessible
  }
}
