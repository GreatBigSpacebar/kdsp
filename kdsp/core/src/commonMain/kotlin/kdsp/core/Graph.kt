package kdsp.core

/**
 * Deterministic parameter ID derived from the string key (FNV-1a 32-bit hash).
 * Parameter IDs never depend on declaration order so saved DAW projects remain compatible.
 */
fun parameterIdFromKey(key: String): UInt {
    var hash = 0x811c9dc5u
    for (byte in key.encodeToByteArray()) {
        hash = hash xor (byte.toUInt() and 0xFFu)
        hash *= 0x01000193u
    }
    return hash
}

/**
 * Definition of a float plugin parameter.
 */
data class ParameterDef(
    val key: String,
    val min: Float,
    val max: Float,
    val default: Float,
    val id: UInt = parameterIdFromKey(key),
)

/**
 * Duration in milliseconds for delay times.
 */
data class Milliseconds(val value: Float)

val Int.ms: Milliseconds get() = Milliseconds(this.toFloat())
val Float.ms: Milliseconds get() = Milliseconds(this)

/**
 * Immutable DSP graph node.
 */
sealed interface Signal {
    data object Input : Signal
    data object Sidechain : Signal
    data class Param(val key: String) : Signal
    data class Const(val value: Float) : Signal
    data class Add(val left: Signal, val right: Signal) : Signal
    data class Multiply(val left: Signal, val right: Signal) : Signal
    data class Gain(val input: Signal, val amount: Signal) : Signal
    data class Mix(val dry: Signal, val wet: Signal, val amount: Signal) : Signal
    data class Clip(val input: Signal, val min: Float, val max: Float) : Signal
    data class Abs(val input: Signal) : Signal
    data class DbToLin(val input: Signal) : Signal
    data class LinToDb(val input: Signal) : Signal
    @Deprecated("Use Signal.CustomNode with LowpassComponent", level = DeprecationLevel.WARNING)
    data class Lowpass(val input: Signal, val cutoff: Signal) : Signal
    @Deprecated("Use Signal.CustomNode with DelayComponent", level = DeprecationLevel.WARNING)
    data class Delay(val input: Signal, val timeMs: Float, val feedback: Signal) : Signal
    data class CustomNode(
        val component: DspComponent,
        val audioInput: Signal,
        val signalArgs: List<Signal> = emptyList(),
        val config: Map<String, Any> = emptyMap(),
    ) : Signal
}

/**
 * Optional custom UI control bound to a parameter.
 */
data class UiControl(
    val paramKey: String,
    val label: String,
)

/**
 * Optional custom UI specification for a plugin.
 */
data class UiSpec(
    val width: Int = 360,
    val height: Int = 200,
    val controls: List<UiControl> = emptyList(),
)

/**
 * Validated, immutable description of a kdsp audio plugin.
 */
data class PluginGraph(
    val id: String,
    val name: String,
    val parameters: List<ParameterDef>,
    val output: Signal,
    val ui: UiSpec? = null,
    val metadata: Map<String, Any> = emptyMap(),
) {
    /**
     * Validates this graph and throws [GraphValidationException] with all issues if invalid.
     */
    fun validate(): PluginGraph {
        val errors = collectValidationErrors()
        if (errors.isNotEmpty()) {
            throw GraphValidationException(errors)
        }
        return this
    }

    /**
     * Returns all validation errors found in this graph, or an empty list if valid.
     */
    fun collectValidationErrors(): List<String> {
        val errors = mutableListOf<String>()

        if (id.isBlank()) {
            errors += "Plugin id must not be blank."
        }
        if (name.isBlank()) {
            errors += "Plugin name must not be blank."
        }

        val seenKeys = mutableSetOf<String>()
        val seenIds = mutableMapOf<UInt, String>()
        for (p in parameters) {
            if (p.key.isBlank()) {
                errors += "Parameter key must not be blank."
                continue
            }
            if (!seenKeys.add(p.key)) {
                errors += "Duplicate parameter key: '${p.key}'."
            }
            val prevKey = seenIds.put(p.id, p.key)
            if (prevKey != null && prevKey != p.key) {
                errors += "Parameter ID hash collision between '$prevKey' and '${p.key}'."
            }
            if (!p.min.isFinite() || !p.max.isFinite() || !p.default.isFinite()) {
                errors += "Parameter '${p.key}' must have finite min, max, and default values."
            } else {
                if (p.min >= p.max) {
                    errors += "Parameter '${p.key}' min (${p.min}) must be less than max (${p.max})."
                }
                if (p.default < p.min || p.default > p.max) {
                    errors += "Parameter '${p.key}' default (${p.default}) must be within ${p.min}..${p.max}."
                }
            }
        }

        val visiting = mutableSetOf<Signal>()
        val visited = mutableSetOf<Signal>()
        val seenStructToId = mutableMapOf<String, String>()
        val cppIdentRegex = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
        fun walk(node: Signal) {
            if (node in visited) return
            if (!visiting.add(node)) {
                errors += "Cycle detected in signal graph at node: $node."
                return
            }
            when (node) {
                Signal.Input, Signal.Sidechain -> Unit
                is Signal.Const -> if (!node.value.isFinite()) {
                    errors += "Constant signal value must be finite (got ${node.value})."
                }
                is Signal.Param -> if (node.key !in seenKeys) {
                    errors += "Unknown parameter reference: '${node.key}'."
                }
                is Signal.Add -> {
                    walk(node.left)
                    walk(node.right)
                }
                is Signal.Multiply -> {
                    walk(node.left)
                    walk(node.right)
                }
                is Signal.Gain -> {
                    walk(node.input)
                    walk(node.amount)
                }
                is Signal.Mix -> {
                    walk(node.dry)
                    walk(node.wet)
                    walk(node.amount)
                }
                is Signal.Clip -> {
                    if (!node.min.isFinite() || !node.max.isFinite() || node.min >= node.max) {
                        errors += "Clip range must be finite with min < max (got ${node.min}..${node.max})."
                    }
                    walk(node.input)
                }
                is Signal.Abs -> walk(node.input)
                is Signal.DbToLin -> walk(node.input)
                is Signal.LinToDb -> walk(node.input)
                is Signal.Lowpass -> {
                    walk(node.input)
                    walk(node.cutoff)
                }
                is Signal.Delay -> {
                    if (!node.timeMs.isFinite() || node.timeMs <= 0f) {
                        errors += "Delay timeMs must be finite and > 0 (got ${node.timeMs})."
                    }
                    walk(node.input)
                    walk(node.feedback)
                }
                is Signal.CustomNode -> {
                    val comp = node.component
                    if (comp.id.isBlank()) {
                        errors += "DspComponent id must not be blank."
                    }
                    if (!cppIdentRegex.matches(comp.cppStructName)) {
                        errors += "DspComponent '${comp.id}' cppStructName '${comp.cppStructName}' must be a valid C++ identifier."
                    } else {
                        val prevId = seenStructToId.put(comp.cppStructName, comp.id)
                        if (prevId != null && prevId != comp.id) {
                            errors += "DspComponent cppStructName '${comp.cppStructName}' collision between '$prevId' and '${comp.id}'."
                        }
                    }
                    walk(node.audioInput)
                    for (arg in node.signalArgs) {
                        walk(arg)
                    }
                }
            }
            visiting.remove(node)
            visited.add(node)
        }
        walk(output)

        ui?.let { spec ->
            if (spec.width <= 0 || spec.height <= 0) {
                errors += "UI dimensions must be positive (got ${spec.width}x${spec.height})."
            }
            for (ctrl in spec.controls) {
                if (ctrl.paramKey !in seenKeys) {
                    errors += "UI control references unknown parameter: '${ctrl.paramKey}'."
                }
            }
        }

        return errors
    }
}

class GraphValidationException(val errors: List<String>) :
    IllegalArgumentException("Invalid plugin graph:\n" + errors.joinToString("\n") { "- $it" })
