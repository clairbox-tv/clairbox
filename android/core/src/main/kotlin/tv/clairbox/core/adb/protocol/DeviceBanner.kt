package tv.clairbox.core.adb.protocol

/**
 * What the box says about itself in its CNXN message, for example
 * `device::ro.product.name=foo;ro.product.model=AFTKRT;ro.product.device=bar;features=shell_v2,cmd`.
 *
 * @property systemType `device`, `recovery`, `sideload`… (the part before `::`).
 * @property properties every `key=value` pair except `features`.
 * @property features the features the box's adbd supports, such as `shell_v2`.
 */
public data class DeviceBanner(
    val systemType: String,
    val properties: Map<String, String>,
    val features: Set<String>,
) {
    /** `ro.product.model`, e.g. `AFTKRT`. */
    val model: String? get() = properties["ro.product.model"]

    /** `ro.product.name`. */
    val productName: String? get() = properties["ro.product.name"]

    /** `ro.product.device`. */
    val device: String? get() = properties["ro.product.device"]

    /** True when the box understands the shell v2 protocol (separate exit code). */
    val supportsShellV2: Boolean get() = FEATURE_SHELL_V2 in features

    public companion object {
        /** Feature name of the shell v2 protocol. */
        public const val FEATURE_SHELL_V2: String = "shell_v2"

        /** Parses a banner. Lenient: empty or malformed entries are skipped, trailing NULs are ignored. */
        public fun parse(banner: String): DeviceBanner {
            val trimmed = banner.trimEnd('\u0000')
            val separator = trimmed.indexOf("::")
            val systemType = if (separator < 0) trimmed else trimmed.substring(0, separator)
            val rest = if (separator < 0) "" else trimmed.substring(separator + 2)
            val properties = LinkedHashMap<String, String>()
            var features = emptySet<String>()
            for (entry in rest.split(';')) {
                val equals = entry.indexOf('=')
                if (equals <= 0) continue
                val key = entry.substring(0, equals)
                val value = entry.substring(equals + 1)
                if (key == "features") {
                    features = value.split(',').filter(String::isNotEmpty).toSet()
                } else {
                    properties[key] = value
                }
            }
            return DeviceBanner(systemType, properties, features)
        }
    }
}
