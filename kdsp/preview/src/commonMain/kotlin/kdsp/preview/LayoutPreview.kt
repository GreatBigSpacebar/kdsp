package kdsp.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier as ComposeModifier
import androidx.compose.ui.unit.dp
import kdsp.ui.CanvasSource
import kdsp.ui.LayoutNode
import kdsp.ui.LayoutSpec

@Composable
fun KdspLayoutPreview(layoutSpec: LayoutSpec, modifier: ComposeModifier = ComposeModifier) {
    Surface(
        modifier = modifier.size(layoutSpec.width.dp, layoutSpec.height.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Box(modifier = ComposeModifier.fillMaxSize().padding(8.dp)) {
            RenderNode(layoutSpec.root)
        }
    }
}

@Composable
private fun RenderNode(node: LayoutNode) {
    when (node) {
        is LayoutNode.Column -> {
            Column(
                modifier = ComposeModifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                node.children.forEach { child ->
                    RenderNode(child)
                }
            }
        }
        is LayoutNode.Row -> {
            Row(
                modifier = ComposeModifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                node.children.forEach { child ->
                    RenderNode(child)
                }
            }
        }
        is LayoutNode.Box -> {
            Box(modifier = ComposeModifier.fillMaxSize()) {
                node.children.forEach { child ->
                    RenderNode(child)
                }
            }
        }
        is LayoutNode.Knob -> {
            ElevatedCard(modifier = ComposeModifier.padding(4.dp)) {
                Column(
                    modifier = ComposeModifier.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text = node.label, style = MaterialTheme.typography.labelMedium)
                    Spacer(modifier = ComposeModifier.height(4.dp))
                    Box(
                        modifier = ComposeModifier.size(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = node.paramKey, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        is LayoutNode.Slider -> {
            Column(modifier = ComposeModifier.padding(4.dp)) {
                Text(text = node.label, style = MaterialTheme.typography.labelMedium)
                Slider(value = 0.5f, onValueChange = {})
            }
        }
        is LayoutNode.Meter -> {
            Card(modifier = ComposeModifier.padding(4.dp).height(24.dp).fillMaxWidth()) {
                Box(modifier = ComposeModifier.fillMaxSize().padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                    Text(text = "${node.label}: -6 dB", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        is LayoutNode.Canvas -> {
            Box(modifier = ComposeModifier.fillMaxSize()) {
                val suffix = if (node.source is CanvasSource.SpectralWaterfall) " [Scrolling Waterfall]" else " [Canvas / Display]"
                Text(text = "${node.label}$suffix", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
