package app.marlboroadvance.mpvex.utils.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderWhitelistFilterTest {
  @Test
  fun emptyWhitelist_rejectsAllFolders() {
    assertFalse(
      FolderWhitelistFilter.isFolderAllowed(
        folderPath = "/storage/emulated/0/Movies",
        whitelistedFolders = emptySet(),
        includeSubfolders = true,
      ),
    )
    assertFalse(
      FolderWhitelistFilter.isFolderAllowed(
        folderPath = "/storage/emulated/0/Movies",
        whitelistedFolders = emptySet(),
        includeSubfolders = false,
      ),
    )
  }

  @Test
  fun exactAndNestedSubfolders_respectIncludeSubfoldersFlag() {
    val allowed = setOf("/storage/emulated/0/Anime/")

    // Exact match works regardless of trailing slash or subfolder toggle
    assertTrue(FolderWhitelistFilter.isFolderAllowed("/storage/emulated/0/Anime", allowed, false))
    assertTrue(FolderWhitelistFilter.isFolderAllowed("/storage/emulated/0/Anime/", allowed, true))

    // Nested subfolders only allowed when includeSubfolders = true
    assertFalse(FolderWhitelistFilter.isFolderAllowed("/storage/emulated/0/Anime/Season1", allowed, false))
    assertTrue(FolderWhitelistFilter.isFolderAllowed("/storage/emulated/0/Anime/Season1", allowed, true))
    assertTrue(FolderWhitelistFilter.isFolderAllowed("/storage/emulated/0/Anime/Season1/Specials", allowed, true))

    // Prefix collision protection (/Anime must NOT match /AnimeExtra)
    assertFalse(FolderWhitelistFilter.isFolderAllowed("/storage/emulated/0/AnimeExtra", allowed, true))
  }

  @Test
  fun partitionAccessible_separatesDeletedOrRevokedPaths() {
    val configured = setOf(
      "/storage/emulated/0/Movies/",
      "/storage/emulated/0/DeletedFolder",
      "/storage/1234-5678/Anime",
    )
    val readableSet = setOf("/storage/emulated/0/Movies", "/storage/1234-5678/Anime")

    val (accessible, inaccessible) = FolderWhitelistFilter.partitionAccessible(configured) { path ->
      path in readableSet
    }

    assertEquals(setOf("/storage/emulated/0/Movies", "/storage/1234-5678/Anime"), accessible)
    assertEquals(setOf("/storage/emulated/0/DeletedFolder"), inaccessible)
  }
}
