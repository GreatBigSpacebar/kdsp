package kdsp.core

/**
 * DSL marker restricting receiver scopes across Tier 1 ([SignalScope]),
 * Tier 2 ([ModuleBuilder]), and Tier 3 ([PluginBuilder]).
 */
@DslMarker
annotation class KdspDsl

/**
 * Tier 1: Pure signal-math DSL scope.
 */
@KdspDsl
interface SignalScope {
    fun const(value: Float): Signal.Const = Signal.Const(value)

    fun Signal.gain(amount: Signal): Signal = Signal.Gain(this, amount)
    fun Signal.gain(amount: Float): Signal = Signal.Gain(this, Signal.Const(amount))

    operator fun Signal.plus(other: Signal): Signal = Signal.Add(this, other)
    operator fun Signal.times(other: Signal): Signal = Signal.Multiply(this, other)
    operator fun Signal.times(scalar: Float): Signal = Signal.Multiply(this, Signal.Const(scalar))

    fun Signal.mix(wet: Signal, amount: Signal): Signal = Signal.Mix(this, wet, amount)
    fun Signal.mix(wet: Signal, amount: Float): Signal = Signal.Mix(this, wet, Signal.Const(amount))

    fun Signal.clip(min: Float = -1f, max: Float = 1f): Signal = Signal.Clip(this, min, max)

    fun Signal.abs(): Signal = Signal.Abs(this)
    fun Signal.dbToLin(): Signal = Signal.DbToLin(this)
    fun Signal.linToDb(): Signal = Signal.LinToDb(this)
}

/**
 * Tier 2: Composable DSP module scope with parameter declarations and stateful nodes.
 */
@KdspDsl
interface ModuleBuilder : SignalScope {
    fun param(
        key: String,
        range: ClosedFloatingPointRange<Float>,
        default: Float,
    ): Signal.Param

    fun Signal.lowpass(cutoff: Signal): Signal =
        Signal.CustomNode(LowpassComponent, this, listOf(cutoff))

    fun Signal.lowpass(cutoff: Float): Signal =
        Signal.CustomNode(LowpassComponent, this, listOf(Signal.Const(cutoff)))

    fun Signal.delay(time: Milliseconds, feedback: Signal): Signal =
        Signal.CustomNode(DelayComponent(time.value), this, listOf(feedback))

    fun Signal.delay(time: Milliseconds, feedback: Float): Signal =
        Signal.CustomNode(DelayComponent(time.value), this, listOf(Signal.Const(feedback)))

    fun Signal.envelopeFollower(attack: Milliseconds, release: Milliseconds): Signal =
        Signal.CustomNode(EnvelopeFollowerComponent, this, listOf(Signal.Const(attack.value), Signal.Const(release.value)))

    fun Signal.compressor(
        sidechain: Signal = this,
        thresholdDb: Signal,
        ratio: Signal,
        attack: Milliseconds,
        release: Milliseconds,
        kneeDb: Signal = Signal.Const(0f),
    ): Signal = Signal.CustomNode(
        CompressorComponent,
        this,
        listOf(sidechain, thresholdDb, ratio, Signal.Const(attack.value), Signal.Const(release.value), kneeDb),
    )

    fun Signal.compressor(
        sidechain: Signal = this,
        thresholdDb: Float,
        ratio: Float,
        attack: Milliseconds,
        release: Milliseconds,
        kneeDb: Float = 0f,
    ): Signal = compressor(
        sidechain = sidechain,
        thresholdDb = Signal.Const(thresholdDb),
        ratio = Signal.Const(ratio),
        attack = attack,
        release = release,
        kneeDb = Signal.Const(kneeDb),
    )

    fun Signal.biquad(
        type: BiquadType,
        cutoff: Signal,
        q: Signal = Signal.Const(0.707f),
        gainDb: Signal = Signal.Const(0f),
    ): Signal = Signal.CustomNode(
        BiquadComponent,
        this,
        listOf(cutoff, q, gainDb, Signal.Const(type.code.toFloat())),
    )

    fun Signal.biquad(
        type: BiquadType,
        cutoff: Float,
        q: Float = 0.707f,
        gainDb: Float = 0f,
    ): Signal = biquad(
        type = type,
        cutoff = Signal.Const(cutoff),
        q = Signal.Const(q),
        gainDb = Signal.Const(gainDb),
    )

    fun Signal.fractionalDelay(
        timeMs: Signal,
        feedback: Signal = Signal.Const(0f),
        maxTimeMs: Float = 1000f,
    ): Signal = Signal.CustomNode(
        FractionalDelayComponent(maxTimeMs),
        this,
        listOf(timeMs, feedback),
    )

    fun Signal.fractionalDelay(
        timeMs: Milliseconds,
        feedback: Float = 0f,
        maxTimeMs: Float = 1000f,
    ): Signal = fractionalDelay(
        timeMs = Signal.Const(timeMs.value),
        feedback = Signal.Const(feedback),
        maxTimeMs = maxTimeMs,
    )

    fun Signal.custom(
        component: DspComponent,
        vararg signalArgs: Signal,
        config: Map<String, Any> = emptyMap(),
    ): Signal = Signal.CustomNode(component, this, signalArgs.toList(), config)
}

/**
 * DSL scope for defining a plugin's custom UI.
 */
@KdspDsl
class UiBuilder {
    private val controls = mutableListOf<UiControl>()

    fun knob(param: Signal.Param, label: String = param.key) {
        controls += UiControl(paramKey = param.key, label = label)
    }

    internal fun build(width: Int, height: Int): UiSpec =
        UiSpec(width = width, height = height, controls = controls.toList())
}

/**
 * Tier 3: Top-level DSL scope for defining a kdsp plugin graph.
 */
@KdspDsl
class PluginBuilder(
    private val id: String,
    private val name: String,
) : ModuleBuilder {
    private val parameters = mutableListOf<ParameterDef>()
    private val installedFeatures = mutableMapOf<String, Any>()
    private var outputSignal: Signal? = null
    private var uiSpec: UiSpec? = null

    val input: Signal = Signal.Input
    val sidechain: Signal = Signal.Sidechain

    fun <TConfig : Any, TFeature : Any> install(
        feature: KdspFeature<TConfig, TFeature>,
        configure: TConfig.() -> Unit = {},
    ): TFeature {
        val instance = feature.install(this, configure)
        installedFeatures[feature.key] = instance
        return instance
    }

    override fun param(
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

    fun ui(width: Int = 360, height: Int = 200, block: UiBuilder.() -> Unit) {
        val builder = UiBuilder()
        builder.block()
        uiSpec = builder.build(width, height)
    }

    /**
     * Composes a reusable DSP module within this plugin's [ModuleBuilder] scope.
     */
    fun <T> module(block: ModuleBuilder.() -> T): T = block()

    /**
     * Defines the plugin's DSP graph within a [ModuleBuilder] scope.
     */
    fun dsp(block: ModuleBuilder.() -> Unit) {
        block()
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
