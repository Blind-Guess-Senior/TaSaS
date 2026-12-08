package io.github.blindguesssenior.tasas.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.blindguesssenior.tasas.R
import io.github.blindguesssenior.tasas.ui.theme.TagColorResolver

@Composable
fun HsvColorPicker(
    initialArgb: Int,
    onColorChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val initialHsv = remember(initialArgb) {
        val hsv = FloatArray(3)
        if (initialArgb != 0) {
            AndroidColor.colorToHSV(initialArgb, hsv)
        } else {
            hsv[0] = 200f
            hsv[1] = 0.7f
            hsv[2] = 0.75f
        }
        hsv
    }

    var hue by remember(initialArgb) { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember(initialArgb) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(initialArgb) { mutableFloatStateOf(initialHsv[2]) }

    val currentArgb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    val currentColor = Color(currentArgb)

    val hueGradient = remember {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red
            )
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(currentColor)
            )
            Text(
                text = TagColorResolver.toHex(currentColor),
                style = MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace
            )
        }

        Text(
            text = stringResource(R.string.color_picker_hue),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(hueGradient)
        )
        Slider(
            value = hue,
            onValueChange = {
                hue = it
                onColorChanged(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
            },
            valueRange = 0f..360f,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(R.string.color_picker_saturation),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = sat,
            onValueChange = {
                sat = it
                onColorChanged(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
            },
            valueRange = 0.05f..1f,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(R.string.color_picker_value),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value,
            onValueChange = {
                value = it
                onColorChanged(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
            },
            valueRange = 0.2f..1f,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
