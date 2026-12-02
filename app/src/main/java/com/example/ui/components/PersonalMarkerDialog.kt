package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.DateUtils
import com.example.data.PersonalAcademicMarker
import com.example.data.PersonalMarkerCategory
import com.example.ui.theme.LocalAttendanceColors

/**
 * Dialog for students to pin Personal Academic Markers directly onto their calendar
 * (e.g. Physics Practical, Term Test Start, SBA Deadline) with an optional
 * "Mandatory Lab / SBA Day" guard flag that warns against skipping even with 10+ safe skips left.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalMarkerDialog(
    dateKey: String,
    existingMarker: PersonalAcademicMarker? = null,
    onDismiss: () -> Unit,
    onSave: (
        dateKey: String,
        title: String,
        category: PersonalMarkerCategory,
        note: String?,
        existingId: String?,
        mandatorySbaLab: Boolean
    ) -> Unit
) {
    val semantic = LocalAttendanceColors.current
    var title by remember(existingMarker) { mutableStateOf(existingMarker?.title.orEmpty()) }
    var category by remember(existingMarker) {
        mutableStateOf(existingMarker?.categoryEnum ?: PersonalMarkerCategory.EXAM)
    }
    var note by remember(existingMarker) { mutableStateOf(existingMarker?.note.orEmpty()) }
    var mandatorySbaLab by remember(existingMarker) {
        mutableStateOf(
            existingMarker?.mandatorySbaLab
                ?: (existingMarker?.categoryEnum == PersonalMarkerCategory.PRACTICAL ||
                    existingMarker?.categoryEnum == PersonalMarkerCategory.DEADLINE)
        )
    }

    val quickTemplates = listOf(
        Triple("Physics SBA Practical", PersonalMarkerCategory.PRACTICAL, true),
        Triple("Chemistry Lab Practical", PersonalMarkerCategory.PRACTICAL, true),
        Triple("SBA Assessment Sign-Off", PersonalMarkerCategory.DEADLINE, true),
        Triple("Term Test Start", PersonalMarkerCategory.EXAM, false)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.BookmarkAdd, contentDescription = null) },
        title = {
            Text(
                text = if (existingMarker == null) "Pin Personal Academic Date" else "Edit Personal Marker",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("personal_marker_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Date: ${DateUtils.formatReadableFull(dateKey)}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )

                // Quick one-tap presets
                if (existingMarker == null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        quickTemplates.forEach { (presetTitle, presetCat, presetMandatory) ->
                            FilterChip(
                                selected = title == presetTitle,
                                onClick = {
                                    title = presetTitle
                                    category = presetCat
                                    mandatorySbaLab = presetMandatory
                                },
                                label = { Text(presetTitle, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 100) title = it },
                    label = { Text("Marker title") },
                    placeholder = { Text("e.g., Physics SBA Practical, Bio Lab") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personal_marker_title_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val categoryOptions = remember {
                        PersonalMarkerCategory.entries.map { cat ->
                            LiquidGlassSegmentOption(
                                label = cat.label,
                                testTag = "personal_marker_cat_${cat.name.lowercase()}"
                            )
                        }
                    }
                    SlidableLiquidGlassSegmentedBar(
                        options = categoryOptions,
                        selectedIndex = PersonalMarkerCategory.entries.indexOf(category).coerceAtLeast(0),
                        onOptionSelected = { idx ->
                            PersonalMarkerCategory.entries.getOrNull(idx)?.let { nextCat ->
                                category = nextCat
                                if (existingMarker == null &&
                                    (nextCat == PersonalMarkerCategory.PRACTICAL || nextCat == PersonalMarkerCategory.DEADLINE)
                                ) {
                                    mandatorySbaLab = true
                                }
                            }
                        },
                        barHeight = 42.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // SBA & Practical Lab Deadline Guard Toggle
                Surface(
                    color = if (mandatorySbaLab) {
                        semantic.absentContainer.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (mandatorySbaLab) semantic.absent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { mandatorySbaLab = !mandatorySbaLab }
                        .testTag("personal_marker_mandatory_sba_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Science,
                                contentDescription = "Mandatory Lab or SBA Day",
                                tint = if (mandatorySbaLab) semantic.absent else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Mandatory Lab / SBA Day",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (mandatorySbaLab) semantic.onAbsentContainer else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Warns \"Do NOT skip tomorrow\" even if you have 10+ safe skips left",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (mandatorySbaLab) {
                                        semantic.onAbsentContainer.copy(alpha = 0.88f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        Switch(
                            checked = mandatorySbaLab,
                            onCheckedChange = { mandatorySbaLab = it }
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 300) note = it },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("Room, chapters, or items to bring") },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.trim().isNotEmpty()) {
                        onSave(
                            dateKey,
                            title.trim(),
                            category,
                            note.trim().ifEmpty { null },
                            existingMarker?.id?.ifBlank { null },
                            mandatorySbaLab
                        )
                    }
                },
                enabled = title.trim().isNotEmpty(),
                modifier = Modifier.testTag("personal_marker_save_btn")
            ) {
                Text(if (existingMarker == null) "Pin to Calendar" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
