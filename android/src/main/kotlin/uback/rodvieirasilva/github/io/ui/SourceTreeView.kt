package uback.rodvieirasilva.github.io.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.backup.SourceNode
import uback.rodvieirasilva.github.io.formatBytes

/** Every row reserves the chevron slot, so checkboxes align at the same depth. */
private val ChevronSlot: Dp = 48.dp

/** One hierarchy level, and the spacing between the ancestor guide lines. */
private val IndentStep: Dp = 24.dp

/** Material minimum touch target. */
private val RowMinHeight: Dp = 48.dp

/**
 * Hierarchical tri-state source selector.
 *
 * Parents and leaves share the same leading slots, ancestor guide lines keep
 * the depth readable, and expansion animates. The expanded set is owned by the
 * caller so it can be persisted with the rest of the session state.
 */
@Composable
internal fun SourceTreeView(
    tree: List<SourceNode>,
    enabled: Set<String>,
    stats: Map<String, Map<String, Any>>,
    expanded: Set<String>,
    onToggle: (Set<String>, Boolean) -> Unit,
    onExpand: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.testTag(TestKeys.SOURCE_TREE)) {
        for (node in tree) {
            SourceTreeRow(
                node = node,
                depth = 0,
                enabled = enabled,
                stats = stats,
                expanded = expanded,
                onToggle = onToggle,
                onExpand = onExpand,
            )
        }
    }
}

@Composable
private fun SourceTreeRow(
    node: SourceNode,
    depth: Int,
    enabled: Set<String>,
    stats: Map<String, Map<String, Any>>,
    expanded: Set<String>,
    onToggle: (Set<String>, Boolean) -> Unit,
    onExpand: (String) -> Unit,
) {
    val leaves = node.leafIds
    val selected = leaves.count { it in enabled }
    val checkState = when {
        selected == 0 -> ToggleableState.Off
        selected == leaves.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    val readOnly = leaves.isNotEmpty() && leaves.all {
        SourceCatalog.deletePolicy(it) == SourceCatalog.DeletePolicy.NEVER
    }
    val open = node.id in expanded
    val chevronRotation by animateFloatAsState(
        targetValue = if (open) 90f else 0f,
        label = "source-chevron",
    )
    val guideColor = MaterialTheme.colorScheme.outlineVariant

    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RowMinHeight)
                .drawBehind {
                    // One faint vertical line per ancestor level, aligned with
                    // the centre of that level's chevron.
                    val step = IndentStep.toPx()
                    val chevronCenter = ChevronSlot.toPx() / 2
                    for (level in 0 until depth) {
                        val x = level * step + chevronCenter
                        drawLine(
                            color = guideColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }
                .padding(start = IndentStep * depth)
                .testTag(TestKeys.sourceRow(node.id)),
        ) {
            if (node.isLeaf) {
                Spacer(Modifier.width(ChevronSlot))
            } else {
                IconButton(
                    onClick = { onExpand(node.id) },
                    modifier = Modifier.testTag(TestKeys.sourceChevron(node.id)),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = if (open) {
                            "Collapse ${node.label}"
                        } else {
                            "Expand ${node.label}"
                        },
                        modifier = Modifier.rotate(chevronRotation),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TriStateCheckbox(
                state = checkState,
                onClick = { onToggle(leaves, checkState != ToggleableState.On) },
                modifier = Modifier
                    .testTag(TestKeys.sourceCheckbox(node.id))
                    .semantics { contentDescription = node.label },
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = node.label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // Read-only sources are never deleted, even in crop mode.
                    if (readOnly) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Read-only source",
                            modifier = Modifier.padding(start = 4.dp).size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val files = countOf(stats, leaves)
                if (files > 0) {
                    Text(
                        text = "$files ${if (files == 1L) "file" else "files"} • " +
                            formatBytes(bytesOf(stats, leaves)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        AnimatedVisibility(visible = open) {
            Column {
                for (child in node.children) {
                    SourceTreeRow(
                        node = child,
                        depth = depth + 1,
                        enabled = enabled,
                        stats = stats,
                        expanded = expanded,
                        onToggle = onToggle,
                        onExpand = onExpand,
                    )
                }
            }
        }
    }
}

internal fun countOf(stats: Map<String, Map<String, Any>>, leaf: String): Long =
    (stats[leaf]?.get("count") as? Number)?.toLong() ?: 0L

internal fun countOf(stats: Map<String, Map<String, Any>>, leaves: Set<String>): Long =
    leaves.sumOf { countOf(stats, it) }

internal fun bytesOf(stats: Map<String, Map<String, Any>>, leaf: String): Long =
    (stats[leaf]?.get("totalBytes") as? Number)?.toLong() ?: 0L

internal fun bytesOf(stats: Map<String, Map<String, Any>>, leaves: Set<String>): Long =
    leaves.sumOf { bytesOf(stats, it) }
