package kdsp.core

/**
 * DSL scope for defining a plugin's custom UI.
 */
class UiBuilder {
    private val controls = mutableListOf<UiControl>()

    fun knob(param: Signal.Param, label: String = param.key) {
        controls += UiControl(paramKey = param.key, label = label)
    }

    internal fun build(width: Int, height: Int): UiSpec =
        UiSpec(width = width, height = height, controls = controls.toList())
}

/**
 * DSL scope for defining a kdsp plugin graph.
 */
class PluginBuilder(
    private val id: String,
    private val name: String,
) {
    private val parameters = mutableListOf<ParameterDef>()
    private var outputSignal: Signal? = null
    private var uiSpec: UiSpec? = null

    val input: Signal = Signal.Input

    fun param(
        key: String,
        range: ClosedFloatingPointRange<Float>,
        default: Float,
    ): Signal.Param {
        parameters += ParameterDef(
            key = key,
            min = range.start,
            max = range.endInclusive,
            default = default,
        )
        return Signal.Param(key)
    }

    fun const(value: Float): Signal.Const = Signal.Const(value)

    fun Signal.gain(amount: Signal): Signal = Signal.Gain(this, amount)
    fun Signal.gain(amount: Float): Signal = Signal.Gain(this, Signal.Const(amount))

    operator fun Signal.plus(other: Signal): Signal = Signal.Add(this, other)
    operator fun Signal.times(other: Signal): Signal = Signal.Multiply(this, other)
    operator fun Signal.times(scalar: Float): Signal = Signal.Multiply(this, Signal.Const(scalar))

    fun Signal.mix(wet: Signal, amount: Signal): Signal = Signal.Mix(this, wet, amount)
    fun Signal.mix(wet: Signal, amount: Float): Signal = Signal.Mix(this, wet, Signal.Const(amount))

    fun Signal.clip(min: Float = -1f, max: Float = 1f): Signal = Signal.Clip(this, min, max)

    fun Signal.lowpass(cutoff: Signal): Signal = Signal.Lowpass(this, cutoff)
    fun Signal.lowpass(cutoff: Float): Signal = Signal.Lowpass(this, Signal.Const(cutoff))

    fun Signal.delay(time: Milliseconds, feedback: Signal): Signal =
        Signal.Delay(this, time.value, feedback)

    fun Signal.delay(time: Milliseconds, feedback: Float): Signal =
        Signal.Delay(this, time.value, Signal.Const(feedback))

    fun ui(width: Int = 360, height: Int = 200, block: UiBuilder.() -> Unit) {
        val builder = UiBuilder()
        builder.block()
        uiSpec = builder.build(width, height)
    }

    fun output(signal: Signal) {
        outputSignal = signal
    }

    fun build(): PluginGraph {
        val out = outputSignal ?: throw GraphValidationException(listOf("Plugin must declare an output(...)."))
        return PluginGraph(
            id = id,
            name = name,
            parameters = parameters.toList(),
            output = out,
            ui = uiSpec,
        ).validate()
    }
}

/**
 * Defines and validates a kdsp plugin graph.
 */
fun plugin(
    id: String,
    name: String,
    block: PluginBuilder.() -> Unit,
): PluginGraph {
    val builder = PluginBuilder(id, name)
    builder.block()
    return builder.build()
}
