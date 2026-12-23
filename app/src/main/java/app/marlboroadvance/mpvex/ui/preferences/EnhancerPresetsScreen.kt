package app.marlboroadvance.mpvex.ui.preferences

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.marlboroadvance.mpvex.R
import app.marlboroadvance.mpvex.domain.enhancer.EnhancerCategory
import app.marlboroadvance.mpvex.domain.enhancer.EnhancerManager
import app.marlboroadvance.mpvex.domain.enhancer.EnhancerPreset
import app.marlboroadvance.mpvex.preferences.DecoderPreferences
import app.marlboroadvance.mpvex.preferences.preference.collectAsState
import app.marlboroadvance.mpvex.presentation.Screen
import app.marlboroadvance.mpvex.ui.utils.LocalBackStack
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import me.zhanghai.compose.preference.ProvidePreferenceLocals
import me.zhanghai.compose.preference.SwitchPreference
import org.koin.compose.koinInject

@Serializable
object EnhancerPresetsScreen : Screen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val context = LocalContext.current
    val backstack = LocalBackStack.current
    val decoderPreferences = koinInject<DecoderPreferences>()
    val enhancerManager = koinInject<EnhancerManager>()
    val scope = rememberCoroutineScope()

    val selectedPresetId by decoderPreferences.defaultEnhancerPresetId.collectAsState()
    val enhancerActiveByDefault by decoderPreferences.enhancerActiveByDefault.collectAsState()

    var refreshTick by remember { mutableIntStateOf(0) }
    var missingByPreset by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    LaunchedEffect(refreshTick) {
      enhancerManager.ensureExtracted()
      val map = mutableMapOf<String, List<String>>()
      for (preset in EnhancerManager.ALL_PRESETS) {
        map[preset.id] = enhancerManager.findMissingShaders(preset)
      }
      missingByPreset = map
    }

    val importLauncher = rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      scope.launch {
        enhancerManager.importExternalShader(uri)
          .onSuccess { importedName ->
            refreshTick++
            Toast.makeText(context, "Imported $importedName", Toast.LENGTH_SHORT).show()
          }
          .onFailure { err ->
            Toast.makeText(context, "Import failed: ${err.message}", Toast.LENGTH_LONG).show()
          }
      }
    }

    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Text(
              text = stringResource(R.string.pref_enhancer_title),
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.primary,
            )
          },
          navigationIcon = {
            IconButton(onClick = backstack::removeLastOrNull) {
              Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
              )
            }
          },
        )
      },
    ) { padding ->
      ProvidePreferenceLocals {
        LazyColumn(
          modifier = Modifier
            .fillMaxSize()
            .padding(padding),
        ) {
          item {
            PreferenceSectionHeader(title = "Default Behavior")
          }
          item {
            PreferenceCard {
              SwitchPreference(
                value = enhancerActiveByDefault,
                onValueChange = { decoderPreferences.enhancerActiveByDefault.set(it) },
                title = { Text(stringResource(R.string.pref_enhancer_auto_enable_title)) },
                summary = {
                  Text(
                    stringResource(R.string.pref_enhancer_auto_enable_summary),
                    color = MaterialTheme.colorScheme.outline,
                  )
                },
              )
            }
          }

          EnhancerCategory.entries.forEach { category ->
            val presets = EnhancerManager.presetsForCategory(category)
            item {
              PreferenceSectionHeader(title = category.displayTitle)
            }
            item {
              PreferenceCard {
                presets.forEachIndexed { index, preset ->
                  val missing = missingByPreset[preset.id].orEmpty()
                  PresetOptionRow(
                    preset = preset,
                    isSelected = selectedPresetId == preset.id,
                    missingShaders = missing,
                    onSelect = {
                      decoderPreferences.defaultEnhancerPresetId.set(preset.id)
                      if (missing.isEmpty()) {
                        Toast.makeText(context, "Default Enhancer: ${preset.title}", Toast.LENGTH_SHORT).show()
                      }
                    },
                    onImportClick = { importLauncher.launch(arrayOf("*/*")) },
                  )
                  if (index < presets.lastIndex) {
                    PreferenceDivider()
                  }
                }
              }
            }
          }

          item {
            PreferenceSectionHeader(title = "Custom Shaders")
          }
          item {
            PreferenceCard {
              Column(modifier = Modifier.padding(16.dp)) {
                Text(
                  text = "Import optional external GLSL shaders (such as FSRCNNX, KrigBilateral, or SSimSuperRes) into app storage. See SHADERS.md in the repository root for official download URLs.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                  onClick = { importLauncher.launch(arrayOf("*/*")) },
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(14.dp),
                ) {
                  Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Import .glsl Shader")
                }
              }
            }
          }

          item {
            Spacer(modifier = Modifier.height(24.dp))
          }
        }
      }
    }
  }
}

@Composable
private fun PresetOptionRow(
  preset: EnhancerPreset,
  isSelected: Boolean,
  missingShaders: List<String>,
  onSelect: () -> Unit,
  onImportClick: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onSelect)
      .padding(horizontal = 16.dp, vertical = 12.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      RadioButton(
        selected = isSelected,
        onClick = onSelect,
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = preset.title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
          color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = preset.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    if (missingShaders.isNotEmpty()) {
      Spacer(modifier = Modifier.height(8.dp))
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
              Icons.Outlined.Warning,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Missing shader(s): ${missingShaders.joinToString(", ")}",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
          }
          Text(
            text = "1. Download the shader file(s) listed in SHADERS.md.\n2. Tap \"Import .glsl Shader\" below to install into files/shaders/.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
          )
          Text(
            text = "Tap to import now",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
              .padding(top = 4.dp)
              .clickable(onClick = onImportClick),
          )
        }
      }
    }
  }
}
