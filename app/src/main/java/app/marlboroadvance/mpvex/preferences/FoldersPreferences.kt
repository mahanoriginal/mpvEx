package app.marlboroadvance.mpvex.preferences

import app.marlboroadvance.mpvex.preferences.preference.PreferenceStore

/**
 * Preferences for explicit folder whitelisting (allowlisting).
 */
class FoldersPreferences(
  preferenceStore: PreferenceStore,
) {
  // Set of explicitly whitelisted folder paths to scan and show in the media library
  val whitelistedFolders = preferenceStore.getStringSet("whitelisted_folders", emptySet())

  // Whether nested subfolders inside whitelisted directories are also indexed
  val includeSubfolders = preferenceStore.getBoolean("whitelist_include_subfolders", true)
}
