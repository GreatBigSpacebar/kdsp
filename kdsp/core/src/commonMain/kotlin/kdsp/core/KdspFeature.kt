package kdsp.core

/**
 * Ktor-style feature SPI for installing host/runtime capabilities onto a [PluginBuilder].
 */
interface KdspFeature<TConfig : Any, TFeature : Any> {
    val key: String
    fun createConfig(): TConfig
    fun install(builder: PluginBuilder, configure: TConfig.() -> Unit): TFeature
}

/**
 * Configures audio port layout for the plugin.
 */
class AudioPorts private constructor(val channels: Int) {
    class Config {
        var channels: Int = 2
    }

    companion object Stereo : KdspFeature<Config, AudioPorts> {
        override val key: String = "kdsp.audioPorts"
        override fun createConfig(): Config = Config()
        override fun install(builder: PluginBuilder, configure: Config.() -> Unit): AudioPorts {
            val config = createConfig().apply(configure)
            return AudioPorts(config.channels)
        }
    }
}

/**
 * Enables host state persistence (e.g. CLAP_EXT_STATE).
 */
object StatePersistence : KdspFeature<StatePersistence.Config, StatePersistence> {
    class Config {
        var enabled: Boolean = true
    }

    override val key: String = "kdsp.statePersistence"
    override fun createConfig(): Config = Config()
    override fun install(builder: PluginBuilder, configure: Config.() -> Unit): StatePersistence {
        createConfig().apply(configure)
        return this
    }
}

/**
 * Configures parameter smoothing time in milliseconds.
 */
class ParameterSmoothing private constructor(val timeMs: Float) {
    class Config {
        var timeMs: Float = 5f
    }

    companion object : KdspFeature<Config, ParameterSmoothing> {
        override val key: String = "kdsp.parameterSmoothing"
        override fun createConfig(): Config = Config()
        override fun install(builder: PluginBuilder, configure: Config.() -> Unit): ParameterSmoothing {
            val config = createConfig().apply(configure)
            return ParameterSmoothing(config.timeMs)
        }
    }
}

/**
 * Configures plugin tail reporting duration in seconds.
 */
class TailReporting private constructor(val seconds: Double) {
    class Config {
        var seconds: Double = 2.0
    }

    companion object : KdspFeature<Config, TailReporting> {
        override val key: String = "kdsp.tailReporting"
        override fun createConfig(): Config = Config()
        override fun install(builder: PluginBuilder, configure: Config.() -> Unit): TailReporting {
            val config = createConfig().apply(configure)
            return TailReporting(config.seconds)
        }
    }
}

/**
 * Installs a Win32 custom UI specification onto the plugin.
 */
object Win32Ui : KdspFeature<Win32Ui.Config, UiSpec> {
    @KdspDsl
    class Config {
        private var width: Int = 360
        private var height: Int = 200
        private val controls = mutableListOf<UiControl>()

        fun size(width: Int, height: Int) {
            this.width = width
            this.height = height
        }

        fun knob(param: Signal.Param, label: String = param.key) {
            controls += UiControl(paramKey = param.key, label = label)
        }

        fun knob(paramKey: String, label: String = paramKey) {
            controls += UiControl(paramKey = paramKey, label = label)
        }

        internal fun toUiSpec(): UiSpec = UiSpec(
            width = width,
            height = height,
            controls = controls.toList(),
        )
    }

    override val key: String = "kdsp.win32Ui"
    override fun createConfig(): Config = Config()
    override fun install(builder: PluginBuilder, configure: Config.() -> Unit): UiSpec {
        val config = createConfig().apply(configure)
        val spec = config.toUiSpec()
        builder.ui(spec.width, spec.height) {
            for (control in spec.controls) {
                knob(Signal.Param(control.paramKey), control.label)
            }
        }
        return spec
    }
}
