package com.ogomez92.vibessh.data.sshimport

/** One `Host` (or the implicit global) section of an OpenSSH client config. Keywords are lower case. */
data class SshConfigBlock(val patterns: List<String>, val options: List<Pair<String, String>>)

/** The settings `ssh` would use for one host alias. */
data class ResolvedHost(
    val alias: String,
    val hostName: String,
    val user: String?,
    val port: Int?,
    /** Every IdentityFile that applies, in the order ssh would try them. */
    val identityFiles: List<String>,
    /** Options that matter for connecting but that the app cannot honour (ProxyJump...). */
    val unsupported: List<String>,
)

/**
 * Parses `~/.ssh/config` the way OpenSSH reads it: sections start at `Host` (or `Match`, which is not
 * supported and never applies), the first value found for a keyword wins, and IdentityFile values
 * accumulate. `Include` lines are expanded in place through [include].
 */
object SshConfigParser {
    private const val MAX_INCLUDE_DEPTH = 5
    private val keywordLine = Regex("""^(\S+?)(?:\s*=\s*|\s+)(.*)$""")
    private val unsupportedKeywords = mapOf(
        "proxyjump" to "ProxyJump (jump hosts are not supported; the app connects directly)",
        "proxycommand" to "ProxyCommand (not supported; the app connects directly)",
        "localforward" to "LocalForward (port forwarding is not supported)",
        "remoteforward" to "RemoteForward (port forwarding is not supported)",
        "dynamicforward" to "DynamicForward (port forwarding is not supported)",
        "certificatefile" to "CertificateFile (certificates are not supported)",
    )

    /** [include] receives an Include argument and returns the text of every file it matches. */
    fun parse(text: String, include: (String) -> List<String> = { emptyList() }): List<SshConfigBlock> {
        val blocks = mutableListOf<SshConfigBlock>()
        var patterns = listOf("*")
        var options = mutableListOf<Pair<String, String>>()

        fun processText(source: String, depth: Int) {
            for (rawLine in source.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val match = keywordLine.find(line) ?: continue
                val keyword = match.groupValues[1].lowercase()
                val value = match.groupValues[2].trim()
                when (keyword) {
                    "host", "match" -> {
                        blocks += SshConfigBlock(patterns, options)
                        // Match blocks depend on conditions we cannot evaluate; treat them as never matching.
                        patterns = if (keyword == "host") splitArguments(value) else listOf(NEVER_MATCHES)
                        options = mutableListOf()
                    }
                    "include" -> if (depth < MAX_INCLUDE_DEPTH) {
                        splitArguments(value).flatMap(include).forEach { processText(it, depth + 1) }
                    }
                    else -> options += keyword to unquote(value)
                }
            }
        }

        processText(text, 0)
        blocks += SshConfigBlock(patterns, options)
        return blocks.filter { it.options.isNotEmpty() || it.patterns.any(::isConcreteAlias) }
    }

    /** Host aliases that name one machine (no wildcards or negations), in file order. */
    fun aliases(blocks: List<SshConfigBlock>): List<String> =
        blocks.flatMap { block -> block.patterns.filter(::isConcreteAlias) }.distinct()

    fun resolve(blocks: List<SshConfigBlock>, alias: String): ResolvedHost {
        val values = mutableMapOf<String, String>()
        val identities = mutableListOf<String>()
        for (block in blocks) {
            if (!matches(block.patterns, alias)) continue
            for ((keyword, value) in block.options) {
                if (keyword == "identityfile") identities += value else values.putIfAbsent(keyword, value)
            }
        }
        val hostName = values["hostname"]?.replace("%h", alias)?.takeIf { it.isNotBlank() } ?: alias
        return ResolvedHost(
            alias = alias,
            hostName = hostName,
            user = values["user"]?.takeUnless { it.contains('%') },
            port = values["port"]?.toIntOrNull(),
            identityFiles = identities.distinct(),
            unsupported = unsupportedKeywords.filterKeys { it in values && !values[it].equals("none", ignoreCase = true) }.values.toList(),
        )
    }

    fun matches(patterns: List<String>, alias: String): Boolean {
        var matched = false
        for (pattern in patterns) {
            val negated = pattern.startsWith("!")
            if (globMatches(pattern.removePrefix("!"), alias)) {
                if (negated) return false
                matched = true
            }
        }
        return matched
    }

    fun isConcreteAlias(pattern: String): Boolean =
        pattern != NEVER_MATCHES && pattern.none { it == '*' || it == '?' || it == '!' }

    private fun globMatches(pattern: String, text: String): Boolean {
        val regex = buildString {
            for (c in pattern) when (c) {
                '*' -> append(".*")
                '?' -> append('.')
                else -> append(Regex.escape(c.toString()))
            }
        }
        return Regex(regex, RegexOption.IGNORE_CASE).matches(text)
    }

    /** Splits on whitespace, keeping "quoted values" together. */
    fun splitArguments(value: String): List<String> =
        Regex(""""([^"]*)"|(\S+)""").findAll(value).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()

    private fun unquote(value: String): String =
        if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) value.substring(1, value.length - 1) else value

    private const val NEVER_MATCHES = "\u0000match"
}

/**
 * Maps an IdentityFile path from the original machine (`~/.ssh/work`, `/home/me/.ssh/work`,
 * `%d/.ssh/keys/work`, `C:\Users\me\.ssh\work`) to a path relative to the imported .ssh folder.
 */
fun identityFileToRelativePath(raw: String): String {
    val path = raw.trim().trim('"').replace('\\', '/')
    val sshDir = path.lastIndexOf(".ssh/")
    if (sshDir >= 0) return path.substring(sshDir + ".ssh/".length)
    val withoutHome = path.removePrefix("~/").removePrefix("%d/")
    return if (withoutHome.startsWith("/") || withoutHome.contains(':')) withoutHome.substringAfterLast('/') else withoutHome
}
