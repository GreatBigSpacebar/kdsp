package kdsp.ui

import kdsp.core.KdspDsl
import kdsp.core.PluginBuilder
import kdsp.core.PluginGraph
import kdsp.core.Signal
import kdsp.core.GraphValidationException

/**
 * Immutable modifier chain for layout styling and sizing.
 */
sealed interface Modifier {
    object Identity : Modifier
    data class Padding(val all: Int) : Modifier
    data class Size(val width: Int, val height: Int) : Modifier
    data class Width(val width: Int) : Modifier
    data class Height(val height: Int) : Modifier
    data class Background(val colorHex: String) : Modifier
    data class Border(val width: Int, val colorHex: String) : Modifier
    object FillMaxSize : Modifier
    data class Combined(val outer: Modifier, val inner: Modifier) : Modifier

    companion object : Modifier
}

fun Modifier.padding(all: Int): Modifier = Modifier.Combined(this, Modifier.Padding(all))
fun Modifier.size(width: Int, height: Int): Modifier = Modifier.Combined(this, Modifier.Size(width, height))
fun Modifier.width(width: Int): Modifier = Modifier.Combined(this, Modifier.Width(width))
fun Modifier.height(height: Int): Modifier = Modifier.Combined(this, Modifier.Height(height))
fun Modifier.background(colorHex: String): Modifier = Modifier.Combined(this, Modifier.Background(colorHex))
fun Modifier.border(width: Int, colorHex: String): Modifier = Modifier.Combined(this, Modifier.Border(width, colorHex))
fun Modifier.fillMaxSize(): Modifier = Modifier.Combined(this, Modifier.FillMaxSize)

/**
 * Advanced layout node hierarchy for `kdsp-ui`.
 */
sealed interface LayoutNode {
    val modifier: Modifier

    data class Row(val children: List<LayoutNode>, override val modifier: Modifier = Modifier.Identity) : LayoutNode
    data class Column(val children: List<LayoutNode>, override val modifier: Modifier = Modifier.Identity) : LayoutNode
    data class Box(val children: List<LayoutNode>, override val modifier: Modifier = Modifier.Identity) : LayoutNode
    data class Knob(val paramKey: String, val label: String, override val modifier: Modifier = Modifier.Identity) : LayoutNode
    data class Slider(val paramKey: String, val label: String, override val modifier: Modifier = Modifier.Identity) : LayoutNode
    data class Meter(val telemetry: String, val label: String, override val modifier: Modifier = Modifier.Identity) : LayoutNode
    data class Canvas(override val modifier: Modifier = Modifier.Identity) : LayoutNode
}

/**
 * Advanced layout specification for a plugin.
 */
data class LayoutSpec(
    val width: Int = 480,
    val height: Int = 260,
    val root: LayoutNode,
)

/**
 * DSL scope for defining advanced kdsp-ui layouts (`layout`).
 */
@KdspDsl
class LayoutBuilder {
    private val children = mutableListOf<LayoutNode>()

    fun row(modifier: Modifier = Modifier.Identity, block: LayoutBuilder.() -> Unit) {
        val sub = LayoutBuilder().apply(block)
        children += LayoutNode.Row(sub.children.toList(), modifier)
    }

    fun column(modifier: Modifier = Modifier.Identity, block: LayoutBuilder.() -> Unit) {
        val sub = LayoutBuilder().apply(block)
        children += LayoutNode.Column(sub.children.toList(), modifier)
    }

    fun box(modifier: Modifier = Modifier.Identity, block: LayoutBuilder.() -> Unit) {
        val sub = LayoutBuilder().apply(block)
        children += LayoutNode.Box(sub.children.toList(), modifier)
    }

    fun knob(param: Signal.Param, label: String = param.key, modifier: Modifier = Modifier.Identity) {
        children += LayoutNode.Knob(paramKey = param.key, label = label, modifier = modifier)
    }

    fun knob(paramKey: String, label: String = paramKey, modifier: Modifier = Modifier.Identity) {
        children += LayoutNode.Knob(paramKey = paramKey, label = label, modifier = modifier)
    }

    fun slider(param: Signal.Param, label: String = param.key, modifier: Modifier = Modifier.Identity) {
        children += LayoutNode.Slider(paramKey = param.key, label = label, modifier = modifier)
    }

    fun slider(paramKey: String, label: String = paramKey, modifier: Modifier = Modifier.Identity) {
        children += LayoutNode.Slider(paramKey = paramKey, label = label, modifier = modifier)
    }

    fun meter(telemetry: String, label: String = telemetry, modifier: Modifier = Modifier.Identity) {
        children += LayoutNode.Meter(telemetry = telemetry, label = label, modifier = modifier)
    }

    fun canvas(modifier: Modifier = Modifier.Identity) {
        children += LayoutNode.Canvas(modifier = modifier)
    }

    internal fun build(width: Int, height: Int): LayoutSpec {
        val rootNode = if (children.size == 1) children.first() else LayoutNode.Column(children.toList())
        return LayoutSpec(width = width, height = height, root = rootNode)
    }
}

private val pluginLayouts = mutableMapOf<PluginBuilder, LayoutSpec>()

/**
 * Extension on PluginBuilder to define advanced kdsp-ui layouts.
 */
fun PluginBuilder.layout(width: Int = 480, height: Int = 260, block: LayoutBuilder.() -> Unit) {
    val builder = LayoutBuilder()
    builder.block()
    val spec = builder.build(width, height)
    pluginLayouts[this] = spec
}

/**
 * Extended plugin builder that validates layout nodes against parameter keys.
 */
fun plugin(
    id: String,
    name: String,
    block: PluginBuilder.() -> Unit,
): PluginGraph {
    val builder = PluginBuilder(id, name)
    builder.block()
    val graph = builder.build()
    
    val layoutSpec = pluginLayouts.remove(builder)
    if (layoutSpec != null) {
        val errors = mutableListOf<String>()
        if (layoutSpec.width <= 0 || layoutSpec.height <= 0) {
            errors += "Layout dimensions must be positive (got ${layoutSpec.width}x${layoutSpec.height})."
        }
        val seenKeys = graph.parameters.map { it.key }.toSet()
        fun validateNode(node: LayoutNode) {
            when (node) {
                is LayoutNode.Row -> node.children.forEach(::validateNode)
                is LayoutNode.Column -> node.children.forEach(::validateNode)
                is LayoutNode.Box -> node.children.forEach(::validateNode)
                is LayoutNode.Knob -> {
                    if (node.paramKey !in seenKeys) {
                        errors += "Layout knob references unknown parameter: '${node.paramKey}'."
                    }
                }
                is LayoutNode.Slider -> {
                    if (node.paramKey !in seenKeys) {
                        errors += "Layout slider references unknown parameter: '${node.paramKey}'."
                    }
                }
                is LayoutNode.Meter, is LayoutNode.Canvas -> Unit
            }
        }
        validateNode(layoutSpec.root)
        if (errors.isNotEmpty()) {
            throw GraphValidationException(errors)
        }
        return graph.copy(metadata = graph.metadata + ("kdsp.layout" to layoutSpec))
    }
    return graph
}
