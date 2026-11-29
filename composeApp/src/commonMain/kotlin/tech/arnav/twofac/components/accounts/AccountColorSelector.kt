package tech.arnav.twofac.components.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import tech.arnav.twofac.lib.theme.AccountColorTag
import tech.arnav.twofac.theme.TwoFacTheme
import tech.arnav.twofac.theme.toComposeColor
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.account_detail_color_none
import twofac.composeapp.generated.resources.account_detail_color_selected
import twofac.composeapp.generated.resources.account_detail_color_title

private val OptionMinWidth = 64.dp
private val OptionGap = 4.dp
private val OptionSwatchSize = 40.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountColorSelector(
    selectedColor: AccountColorTag?,
    onColorSelected: (AccountColorTag?) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.account_detail_color_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val optionCount = AccountColorTag.entries.size + 1
            // Lay options out as an evenly spaced grid: as many columns as fit, then
            // balance the rows (e.g. 5 + 4 instead of 7 + 2) and stretch cells to fill the width.
            val maxColumns = ((maxWidth + OptionGap) / (OptionMinWidth + OptionGap)).toInt().coerceIn(1, optionCount)
            val rows = (optionCount + maxColumns - 1) / maxColumns
            val columns = (optionCount + rows - 1) / rows
            val cellWidth = (maxWidth - OptionGap * (columns - 1)) / columns

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .alpha(if (enabled) 1f else 0.6f),
                horizontalArrangement = Arrangement.spacedBy(OptionGap),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                maxItemsInEachRow = columns,
            ) {
                AccountColorOption(
                    label = stringResource(Res.string.account_detail_color_none),
                    color = null,
                    selected = selectedColor == null,
                    enabled = enabled,
                    onClick = { onColorSelected(null) },
                    modifier = Modifier.width(cellWidth),
                )
                AccountColorTag.entries.forEach { colorTag ->
                    AccountColorOption(
                        label = colorTag.displayName,
                        color = colorTag,
                        selected = selectedColor == colorTag,
                        enabled = enabled,
                        onClick = { onColorSelected(colorTag) },
                        modifier = Modifier.width(cellWidth),
                    )
                }
            }
        }
    }
}

@Composable
fun AccountColorSwatch(
    color: AccountColorTag?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val swatchColor = color
        ?.color(isDarkTheme = androidx.compose.foundation.isSystemInDarkTheme())
        ?.toComposeColor()
        ?: MaterialTheme.colorScheme.surfaceVariant
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    }

    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(swatchColor)
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(Res.string.account_detail_color_selected),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AccountColorOption(
    label: String,
    color: AccountColorTag?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fillColor = color
        ?.color(isDarkTheme = androidx.compose.foundation.isSystemInDarkTheme())
        ?.toComposeColor()
        ?: colorScheme.surface
    // Selection ring sits outside the swatch with a small gap, so it reads clearly on any fill.
    val ringColor = if (selected) colorScheme.primary else Color.Transparent

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .semantics { contentDescription = label }
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(OptionSwatchSize + 8.dp)
                .border(width = 2.dp, color = ringColor, shape = CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(fillColor)
                .border(width = 1.dp, color = colorScheme.outlineVariant, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(Res.string.account_detail_color_selected),
                    tint = if (color == null) colorScheme.primary else colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )

                color == null -> Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview
@Composable
private fun AccountColorSelectorPreview() {
    TwoFacTheme {
        AccountColorSelector(
            selectedColor = AccountColorTag.TEAL,
            onColorSelected = {},
            enabled = true,
        )
    }
}
