package tv.clairbox.core.adb

/** Parses the text output of the box's commands. Pure functions (port of the desktop `AdbOutputParser`). */
internal object AdbOutputParser {
    private val GETPROP_LINE = Regex("""^\[([^\]]+)\]:\s*\[([^\]]*)\]\s*$""")

    /** Parses `getprop` output (`[key]: [value]`). */
    fun parseGetprop(output: String): Map<String, String> {
        val props = HashMap<String, String>()
        for (line in lines(output)) {
            val match = GETPROP_LINE.matchEntire(line) ?: continue
            props[match.groupValues[1]] = match.groupValues[2]
        }
        return props
    }

    /** Reads the "Available" kilobytes of the first data row of `df -k`. */
    fun parseDfAvailableKilobytes(output: String): Long? {
        for (line in lines(output).drop(1)) {
            val parts = line.trim().split(WHITESPACE).filter { it.isNotEmpty() }
            if (parts.size >= 4 && parts[3].all { it in '0'..'9' }) {
                parts[3].toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    /** Reads the package names of `pm list packages`. */
    fun parsePackages(output: String): Set<String> =
        lines(output).map { it.trim() }
            .filter { it.startsWith("package:") }
            .mapTo(HashSet()) { it.removePrefix("package:") }

    /** Reads the feature names of `pm list features` (`feature:name=version` keeps `name`). */
    fun parseFeatures(output: String): Set<String> =
        lines(output).map { it.trim() }
            .filter { it.startsWith("feature:") }
            .mapTo(HashSet()) { it.removePrefix("feature:").substringBefore('=') }

    fun lines(output: String): List<String> = output.replace("\r", "").split('\n')

    private val WHITESPACE = Regex("\\s+")
}
