package com.dfdx047.dragonblast.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dfdx047.dragonblast.R
import com.dfdx047.dragonblast.data.Mod
import com.dfdx047.dragonblast.data.ModKind
import com.dfdx047.dragonblast.data.ModStore
import com.dfdx047.dragonblast.ui.LauncherViewModel
import com.dfdx047.dragonblast.ui.components.CardsPage
import com.dfdx047.dragonblast.ui.components.Level
import com.dfdx047.dragonblast.ui.components.Pill
import com.dfdx047.dragonblast.ui.components.SectionCard
import com.dfdx047.dragonblast.ui.components.SettingSwitch
import com.dfdx047.dragonblast.ui.components.StatusLine
import com.dfdx047.dragonblast.ui.components.formatBytes
import com.dfdx047.dragonblast.ui.components.help
import com.dfdx047.dragonblast.ui.theme.DbColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The Mods tab: import a .zip / .rb2mod, switch each mod on or off, remove it. Changes reach the game the
 * next time it starts (the engine reads the list at boot).
 */
@Composable
fun ModsScreen(vm: LauncherViewModel) {
    val mods = vm.mods
    var confirmDelete by remember { mutableStateOf<Mod?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.importMod(uri)
    }
    val conflicts = ModStore.idConflicts(mods)

    CardsPage(fullWidthFirst = true) {
        SectionCard(stringResource(R.string.mods_title), Icons.Outlined.Extension, subtitle = stringResource(R.string.mods_subtitle)) {
            SettingSwitch(
                stringResource(R.string.mods_master),
                help(R.string.mods_master_short, R.string.mods_master_long),
                vm.settings.modsEnabled,
            ) { vm.setModsEnabled(it) }
            OutlinedButton(
                // Archives from GameBanana are zips; Android often labels .rb2mod as octet-stream, so offer everything.
                onClick = { pick.launch(arrayOf("*/*")) },
                enabled = vm.busy == null,
                border = BorderStroke(1.dp, DbColors.Line),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Outlined.FileOpen, null, tint = DbColors.Ember)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.mods_import), color = DbColors.Text)
            }
            StatusLine(stringResource(R.string.mods_import_help), Level.INFO)
            StatusLine(stringResource(R.string.mods_restart_note), Level.INFO)
            if (mods.isEmpty()) StatusLine(stringResource(R.string.mods_empty), Level.INFO)
        }

        mods.forEach { mod -> ModCard(vm, mod, conflicts) { confirmDelete = mod } }
    }

    confirmDelete?.let { mod ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = DbColors.SlateHigh,
            title = { Text(stringResource(R.string.mods_delete_title, mod.name)) },
            text = { Text(stringResource(R.string.mods_delete_text), color = DbColors.TextDim) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; vm.deleteMod(mod) }) {
                    Text(stringResource(R.string.mods_delete), color = DbColors.Error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel), color = DbColors.TextDim) } },
        )
    }
}

@Composable
private fun ModCard(vm: LauncherViewModel, mod: Mod, conflicts: Set<Int>, onDelete: () -> Unit) {
    val character = mod.kind == ModKind.CHARACTER
    val by = listOfNotNull(
        mod.author.takeIf { it.isNotBlank() }?.let { stringResource(R.string.mods_by, it) },
        mod.version.takeIf { it.isNotBlank() }?.let { "v$it" },
    ).joinToString(" · ")
    SectionCard(
        title = mod.name,
        subtitle = by.ifEmpty { null },
        trailing = {
            Pill(
                stringResource(if (character) R.string.mods_kind_character else R.string.mods_kind_replacement),
                if (character) DbColors.Warn else DbColors.Steel,
            )
        },
    ) {
        mod.preview?.let { Preview(it) }
        if (mod.description.isNotBlank()) {
            Text(mod.description, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = DbColors.TextDim)
        }
        StatusLine(stringResource(R.string.mods_files, mod.fileCount, formatBytes(mod.sizeBytes)), Level.INFO)
        if (character) {
            if (mod.characterIds.isNotEmpty()) {
                StatusLine(stringResource(R.string.mods_character_ids, mod.characterIds.joinToString(", ")), Level.INFO)
            }
            mod.characterIds.filter { it in conflicts }.forEach {
                StatusLine(stringResource(R.string.mods_id_conflict, it), Level.WARN)
            }
            StatusLine(stringResource(R.string.mods_character_unsupported), Level.WARN)
        }
        SettingSwitch(
            stringResource(R.string.mods_enabled),
            checked = mod.enabled,
            enabled = !character && vm.busy == null,
        ) { vm.setModEnabled(mod, it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, null, tint = DbColors.Error)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.mods_delete), color = DbColors.Error)
            }
        }
    }
}

/** The mod's picture, decoded at thumbnail size off the main thread. */
@Composable
private fun Preview(file: File) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 720) sample *= 2
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    bmp?.let {
        Image(
            it, null,
            Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Crop,
        )
    }
}
