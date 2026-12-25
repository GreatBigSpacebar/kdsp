package kdsp.core

/**
 * Built-in one-pole lowpass filter [DspComponent].
 * Always outputs 100% wet filtered signal.
 */
object LowpassComponent : DspComponent {
    override val id: String = "kdsp.builtin.lowpass"
    override val cppStructName: String = "KdspLowpass"
    override val includes: List<String> = listOf("<algorithm>", "<cmath>")

    override fun emitCppStruct(): String = """
        struct KdspLowpass {
            float z[2]{0.0f, 0.0f};
            double sample_rate = 44100.0;
            void prepare(double sr) { sample_rate = sr; }
            void reset() { z[0] = 0.0f; z[1] = 0.0f; }
            float process(int ch, float x, float cutoff_hz) {
                float fc = std::clamp(cutoff_hz, 20.0f, static_cast<float>(sample_rate * 0.45));
                float a = 1.0f - std::exp(-2.0f * 3.14159265f * fc / static_cast<float>(sample_rate));
                z[ch] += a * (x - z[ch]);
                return z[ch];
            }
        };
    """.trimIndent()
}

/**
 * Built-in stereo delay line [DspComponent].
 * Always outputs 100% wet delayed signal.
 */
class DelayComponent(val timeMs: Float) : DspComponent {
    override val id: String = "kdsp.builtin.delay"
    override val cppStructName: String = "KdspDelay"
    override val includes: List<String> = listOf("<algorithm>", "<vector>")

    override fun emitInitArgs(config: Map<String, Any>): String = "{}, {0, 0}, ${timeMs}f"

    override fun emitCppStruct(): String = """
        struct KdspDelay {
            std::vector<float> buf[2];
            int write_idx[2]{0, 0};
            float delay_ms = 250.0f;
            void prepare(double sr) {
                int samples = std::max(1, static_cast<int>(sr * delay_ms / 1000.0));
                for (int ch = 0; ch < 2; ++ch) {
                    buf[ch].assign(samples, 0.0f);
                    write_idx[ch] = 0;
                }
            }
            void reset() {
                for (int ch = 0; ch < 2; ++ch) {
                    std::fill(buf[ch].begin(), buf[ch].end(), 0.0f);
                    write_idx[ch] = 0;
                }
            }
            float process(int ch, float x, float feedback) {
                auto& b = buf[ch];
                if (b.empty()) return x;
                int idx = write_idx[ch];
                float delayed = b[idx];
                float fb = std::clamp(feedback, 0.0f, 0.95f);
                b[idx] = x + delayed * fb;
                write_idx[ch] = (idx + 1) % static_cast<int>(b.size());
                return delayed;
            }
        };
    """.trimIndent()
}

/**
 * Peak/RMS envelope follower [DspComponent].
 * Returns 100% wet envelope level signal.
 */
object EnvelopeFollowerComponent : DspComponent {
    override val id: String = "kdsp.builtin.envelope_follower"
    override val cppStructName: String = "KdspEnvelopeFollower"
    override val includes: List<String> = listOf("<algorithm>", "<cmath>")

    override fun emitCppStruct(): String = """
        struct KdspEnvelopeFollower {
            float env[2]{0.0f, 0.0f};
            double sample_rate = 44100.0;
            void prepare(double sr) { sample_rate = sr; }
            void reset() { env[0] = 0.0f; env[1] = 0.0f; }
            float process(int ch, float x, float attack_ms, float release_ms) {
                float rect = std::fabs(x);
                float att_sec = std::max(0.001f, attack_ms * 0.001f);
                float rel_sec = std::max(0.001f, release_ms * 0.001f);
                float ga = std::exp(-1.0f / (static_cast<float>(sample_rate) * att_sec));
                float gr = std::exp(-1.0f / (static_cast<float>(sample_rate) * rel_sec));
                if (rect > env[ch]) {
                    env[ch] = rect + ga * (env[ch] - rect);
                } else {
                    env[ch] = rect + gr * (env[ch] - rect);
                }
                return env[ch];
            }
        };
    """.trimIndent()
}

/**
 * Dynamic range compressor [DspComponent] supporting external sidechain input.
 * Always outputs 100% wet gain-reduced audio signal.
 */
object CompressorComponent : DspComponent {
    override val id: String = "kdsp.builtin.compressor"
    override val cppStructName: String = "KdspCompressor"
    override val includes: List<String> = listOf("<algorithm>", "<cmath>")

    override fun emitCppStruct(): String = """
        struct KdspCompressor {
            float env[2]{0.0f, 0.0f};
            double sample_rate = 44100.0;
            void prepare(double sr) { sample_rate = sr; }
            void reset() { env[0] = 0.0f; env[1] = 0.0f; }
            float process(int ch, float x, float sidechain, float threshold_db, float ratio, float attack_ms, float release_ms, float knee_db) {
                float det = std::fabs(sidechain);
                float att_sec = std::max(0.001f, attack_ms * 0.001f);
                float rel_sec = std::max(0.001f, release_ms * 0.001f);
                float ga = std::exp(-1.0f / (static_cast<float>(sample_rate) * att_sec));
                float gr = std::exp(-1.0f / (static_cast<float>(sample_rate) * rel_sec));
                if (det > env[ch]) {
                    env[ch] = det + ga * (env[ch] - det);
                } else {
                    env[ch] = det + gr * (env[ch] - det);
                }
                float env_db = 20.0f * std::log10(std::max(1e-6f, env[ch]));
                float over_db = env_db - threshold_db;
                float gr_db = 0.0f;
                float k = std::max(0.0f, knee_db);
                if (k > 0.0f && over_db > -k * 0.5f && over_db < k * 0.5f) {
                    float slope = 1.0f - 1.0f / std::max(1.0f, ratio);
                    float tmp = (over_db + k * 0.5f);
                    gr_db = -slope * (tmp * tmp) / (2.0f * k);
                } else if (over_db > 0.0f) {
                    float slope = 1.0f - 1.0f / std::max(1.0f, ratio);
                    gr_db = -over_db * slope;
                }
                float gain_lin = std::pow(10.0f, gr_db / 20.0f);
                return x * gain_lin;
            }
        };
    """.trimIndent()
}

/**
 * Filter modes for [BiquadComponent].
 */
enum class BiquadType(val code: Int) {
    Lowpass(0),
    Highpass(1),
    Bandpass(2),
    Notch(3),
    Peak(4),
    LowShelf(5),
    HighShelf(6),
}

/**
 * 2nd-order Direct Form II Transposed Biquad Filter [DspComponent].
 * Always outputs 100% wet filtered signal.
 */
object BiquadComponent : DspComponent {
    override val id: String = "kdsp.builtin.biquad"
    override val cppStructName: String = "KdspBiquad"
    override val includes: List<String> = listOf("<algorithm>", "<cmath>")

    override fun emitCppStruct(): String = """
        struct KdspBiquad {
            float v1[2]{0.0f, 0.0f};
            float v2[2]{0.0f, 0.0f};
            double sample_rate = 44100.0;
            void prepare(double sr) { sample_rate = sr; }
            void reset() {
                v1[0] = 0.0f; v1[1] = 0.0f;
                v2[0] = 0.0f; v2[1] = 0.0f;
            }
            float process(int ch, float x, float cutoff_hz, float q, float gain_db, float type_code) {
                float fc = std::clamp(cutoff_hz, 20.0f, static_cast<float>(sample_rate * 0.45));
                float Q = std::max(0.01f, q);
                float w0 = 2.0f * 3.14159265f * fc / static_cast<float>(sample_rate);
                float alpha = std::sin(w0) / (2.0f * Q);
                float cosw = std::cos(w0);
                float A = std::pow(10.0f, gain_db / 40.0f);

                float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f, a0 = 1.0f, a1 = 0.0f, a2 = 0.0f;
                int type = static_cast<int>(type_code);

                switch (type) {
                    case 0: // Lowpass
                        b0 = (1.0f - cosw) * 0.5f; b1 = 1.0f - cosw; b2 = (1.0f - cosw) * 0.5f;
                        a0 = 1.0f + alpha; a1 = -2.0f * cosw; a2 = 1.0f - alpha;
                        break;
                    case 1: // Highpass
                        b0 = (1.0f + cosw) * 0.5f; b1 = -(1.0f + cosw); b2 = (1.0f + cosw) * 0.5f;
                        a0 = 1.0f + alpha; a1 = -2.0f * cosw; a2 = 1.0f - alpha;
                        break;
                    case 2: // Bandpass
                        b0 = alpha; b1 = 0.0f; b2 = -alpha;
                        a0 = 1.0f + alpha; a1 = -2.0f * cosw; a2 = 1.0f - alpha;
                        break;
                    case 3: // Notch
                        b0 = 1.0f; b1 = -2.0f * cosw; b2 = 1.0f;
                        a0 = 1.0f + alpha; a1 = -2.0f * cosw; a2 = 1.0f - alpha;
                        break;
                    case 4: // Peak
                        b0 = 1.0f + alpha * A; b1 = -2.0f * cosw; b2 = 1.0f - alpha * A;
                        a0 = 1.0f + alpha / A; a1 = -2.0f * cosw; a2 = 1.0f - alpha / A;
                        break;
                    case 5: // LowShelf
                        b0 = A * ((A + 1.0f) - (A - 1.0f) * cosw + 2.0f * std::sqrt(A) * alpha);
                        b1 = 2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosw);
                        b2 = A * ((A + 1.0f) - (A - 1.0f) * cosw - 2.0f * std::sqrt(A) * alpha);
                        a0 = (A + 1.0f) + (A - 1.0f) * cosw + 2.0f * std::sqrt(A) * alpha;
                        a1 = -2.0f * ((A - 1.0f) + (A + 1.0f) * cosw);
                        a2 = (A + 1.0f) + (A - 1.0f) * cosw - 2.0f * std::sqrt(A) * alpha;
                        break;
                    case 6: // HighShelf
                        b0 = A * ((A + 1.0f) + (A - 1.0f) * cosw + 2.0f * std::sqrt(A) * alpha);
                        b1 = -2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosw);
                        b2 = A * ((A + 1.0f) + (A - 1.0f) * cosw - 2.0f * std::sqrt(A) * alpha);
                        a0 = (A + 1.0f) - (A - 1.0f) * cosw + 2.0f * std::sqrt(A) * alpha;
                        a1 = 2.0f * ((A - 1.0f) - (A + 1.0f) * cosw);
                        a2 = (A + 1.0f) - (A - 1.0f) * cosw - 2.0f * std::sqrt(A) * alpha;
                        break;
                }

                float nb0 = b0 / a0, nb1 = b1 / a0, nb2 = b2 / a0;
                float na1 = a1 / a0, na2 = a2 / a0;

                float y = nb0 * x + v1[ch];
                v1[ch] = nb1 * x - na1 * y + v2[ch];
                v2[ch] = nb2 * x - na2 * y;
                return y;
            }
        };
    """.trimIndent()
}

/**
 * Interpolated stereo fractional delay line [DspComponent].
 * Always outputs 100% wet delayed signal.
 */
class FractionalDelayComponent(val maxTimeMs: Float = 1000.0f) : DspComponent {
    override val id: String = "kdsp.builtin.fractional_delay"
    override val cppStructName: String = "KdspFractionalDelay"
    override val includes: List<String> = listOf("<algorithm>", "<cmath>", "<vector>")

    override fun emitInitArgs(config: Map<String, Any>): String = "{}, {0, 0}, ${maxTimeMs}f"

    override fun emitCppStruct(): String = """
        struct KdspFractionalDelay {
            std::vector<float> buf[2];
            int write_idx[2]{0, 0};
            float max_delay_ms = 1000.0f;
            double sample_rate = 44100.0;
            void prepare(double sr) {
                sample_rate = sr;
                int samples = std::max(1, static_cast<int>(sr * max_delay_ms / 1000.0)) + 4;
                for (int ch = 0; ch < 2; ++ch) {
                    buf[ch].assign(samples, 0.0f);
                    write_idx[ch] = 0;
                }
            }
            void reset() {
                for (int ch = 0; ch < 2; ++ch) {
                    std::fill(buf[ch].begin(), buf[ch].end(), 0.0f);
                    write_idx[ch] = 0;
                }
            }
            float process(int ch, float x, float delay_ms, float feedback) {
                auto& b = buf[ch];
                if (b.empty()) return x;
                int sz = static_cast<int>(b.size());
                float d_samples = std::clamp(delay_ms * 0.001f * static_cast<float>(sample_rate), 1.0f, static_cast<float>(sz - 2));
                float read_pos = static_cast<float>(write_idx[ch]) - d_samples;
                while (read_pos < 0.0f) read_pos += static_cast<float>(sz);
                int i1 = static_cast<int>(read_pos) % sz;
                int i2 = (i1 + 1) % sz;
                float frac = read_pos - std::floor(read_pos);
                float delayed = b[i1] + frac * (b[i2] - b[i1]);
                float fb = std::clamp(feedback, 0.0f, 0.95f);
                b[write_idx[ch]] = x + delayed * fb;
                write_idx[ch] = (write_idx[ch] + 1) % sz;
                return delayed;
            }
        };
    """.trimIndent()
}
