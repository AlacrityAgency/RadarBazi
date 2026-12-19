package com.matchmonitor.core.extraction.accessibility

import com.matchmonitor.core.extraction.model.ScreenSnapshot
import com.matchmonitor.core.extraction.model.UiNodeSnapshot
import com.matchmonitor.core.model.MonitoringConfig

/**
 * Contract Article 13 privacy filter & DOM sanitizer for browser packages (Chrome, Firefox,
 * Samsung Internet, Edge, Brave, Opera).
 *
 * - Extracts the active URL strictly from browser address-bar nodes (`url_bar`,
 *   `mozac_browser_toolbar_url_view`, `location_bar_edit_text`, etc.).
 * - Matches ONLY the URL host/authority against [MonitoringConfig.allowedBrowserDomains] so
 *   search queries like `google.com/search?q=1xbet` or banking/email tabs are strictly blocked.
 * - Fails closed when a browser window has no verifiable URL and no recently verified host.
 * - Strips browser toolbar / omnibox chrome (or isolates the `WebView` subtree) before passing
 *   the snapshot to `MatchScreenParser`.
 */
object BrowserPageFilter {

    /**
     * Maximum elapsed monotonic time to keep trusting a scroll-collapsed Chrome omnibox on the
     * exact same browser package after its URL bar was positively verified.
     */
    const val COLLAPSED_OMNIBOX_GRACE_NS: Long = 10L * 60L * 1_000_000_000L // 10 minutes

    private val URL_BAR_ID_TOKENS = listOf(
        "url_bar",
        "mozac_browser_toolbar_url_view",
        "url_bar_title",
        "location_bar_edit_text",
        "url_field",
        "address_bar",
        "omnibox_text"
    )

    private val BROWSER_CHROME_ID_TOKENS = listOf(
        "control_container",
        "toolbar",
        "url_bar",
        "location_bar",
        "omnibox",
        "tab_switcher",
        "menu_button",
        "home_button",
        "status_indicator",
        "security_button",
        "mozac_browser_toolbar",
        "bottom_toolbar",
        "navigation_bar",
        "find_toolbar"
    )

    private val URL_PLACEHOLDER_HINTS = listOf(
        "search or type",
        "search or enter",
        "type a url",
        "جستجو یا تایپ",
        "جستجو یا وارد",
        "نشانی وب",
        "new tab",
        "برگه جدید"
    )

    private val BLOCKED_NON_WEB_SCHEMES = listOf(
        "chrome://",
        "chrome-native://",
        "about:",
        "file://",
        "content://",
        "javascript:",
        "data:",
        "view-source:",
        "edge://",
        "brave://",
        "opera://"
    )

    private val BROWSER_UI_EXACT_NOISE = setOf(
        "search or type web address",
        "search or enter address",
        "جستجو یا تایپ نشانی وب",
        "switch or close tabs",
        "more options",
        "customize and control google chrome",
        "new tab",
        "برگه جدید",
        "reload",
        "stop",
        "share",
        "bookmarks",
        "downloads"
    )

    private val SCHEME_PREFIX_REGEX = Regex("""^https?://""", RegexOption.IGNORE_CASE)
    private val VALID_HOST_REGEX = Regex("""^[a-z0-9](?:[a-z0-9\-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9\-]*[a-z0-9])?)+$""")

    sealed interface BrowserEvaluation {
        data class Allowed(
            val sanitizedSnapshot: ScreenSnapshot,
            val resolvedHost: String?,
            val urlWasObservedNow: Boolean
        ) : BrowserEvaluation

        data class Blocked(
            val reason: String,
            val clearCachedVerification: Boolean
        ) : BrowserEvaluation
    }

    /**
     * Evaluates a captured [ScreenSnapshot] inside [MatchMonitorAccessibilityService] BEFORE OCR
     * fallback or tracker ingestion.
     */
    fun evaluateServiceSnapshot(
        snapshot: ScreenSnapshot,
        allowedDomains: Set<String>,
        lastVerifiedPackage: String?,
        lastVerifiedHost: String?,
        lastVerifiedMonoNs: Long
    ): BrowserEvaluation {
        if (!MonitoringConfig.isBrowserPackage(snapshot.packageName)) {
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot,
                resolvedHost = null,
                urlWasObservedNow = false
            )
        }

        val observedUrl = extractBrowserUrl(snapshot.rootNode)
        if (observedUrl != null) {
            val host = extractHost(observedUrl)
            if (!isHostAllowed(host, allowedDomains)) {
                return BrowserEvaluation.Blocked(
                    reason = "دامنه مرورگر مجاز نیست: ${host ?: observedUrl}",
                    clearCachedVerification = true
                )
            }
            val cleanedRoot = stripBrowserChrome(snapshot.rootNode)
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot.copy(
                    rootNode = cleanedRoot,
                    verifiedBrowserUrl = host ?: observedUrl
                ),
                resolvedHost = host,
                urlWasObservedNow = true
            )
        }

        // Address bar was not present in the accessibility hierarchy (e.g., scroll-collapsed omnibox).
        if (allowedDomains.isEmpty()) {
            val cleanedRoot = stripBrowserChrome(snapshot.rootNode)
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot.copy(
                    rootNode = cleanedRoot,
                    verifiedBrowserUrl = "all-domains-allowed"
                ),
                resolvedHost = null,
                urlWasObservedNow = false
            )
        }

        val elapsedNs = snapshot.observedAt.monoNs - lastVerifiedMonoNs
        val canReuseVerifiedHost = lastVerifiedPackage == snapshot.packageName &&
            !lastVerifiedHost.isNullOrBlank() &&
            isHostAllowed(lastVerifiedHost, allowedDomains) &&
            elapsedNs in 0L..COLLAPSED_OMNIBOX_GRACE_NS &&
            hasWebContentNode(snapshot.rootNode)

        if (canReuseVerifiedHost) {
            val cleanedRoot = stripBrowserChrome(snapshot.rootNode)
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot.copy(
                    rootNode = cleanedRoot,
                    verifiedBrowserUrl = lastVerifiedHost
                ),
                resolvedHost = lastVerifiedHost,
                urlWasObservedNow = false
            )
        }

        return BrowserEvaluation.Blocked(
            reason = "نشانی صفحه مرورگر قابل تأیید نیست (مسدود برای حفظ حریم خصوصی)",
            clearCachedVerification = false
        )
    }

    /**
     * Defense-in-depth evaluation inside [com.matchmonitor.core.extraction.tracker.SequentialMatchTracker]
     * so direct tracker calls also enforce Article 13 browser domain privacy and strip browser chrome.
     */
    fun evaluateForTracker(
        snapshot: ScreenSnapshot,
        allowedDomains: Set<String>
    ): BrowserEvaluation {
        if (!MonitoringConfig.isBrowserPackage(snapshot.packageName)) {
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot,
                resolvedHost = null,
                urlWasObservedNow = false
            )
        }

        val observedUrl = extractBrowserUrl(snapshot.rootNode)
        if (observedUrl != null) {
            val host = extractHost(observedUrl)
            if (!isHostAllowed(host, allowedDomains)) {
                return BrowserEvaluation.Blocked(
                    reason = "دامنه مرورگر مجاز نیست: ${host ?: observedUrl}",
                    clearCachedVerification = true
                )
            }
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot.copy(
                    rootNode = stripBrowserChrome(snapshot.rootNode),
                    verifiedBrowserUrl = host ?: observedUrl
                ),
                resolvedHost = host,
                urlWasObservedNow = true
            )
        }

        if (allowedDomains.isEmpty()) {
            return BrowserEvaluation.Allowed(
                sanitizedSnapshot = snapshot.copy(
                    rootNode = stripBrowserChrome(snapshot.rootNode),
                    verifiedBrowserUrl = snapshot.verifiedBrowserUrl ?: "all-domains-allowed"
                ),
                resolvedHost = null,
                urlWasObservedNow = false
            )
        }

        val preVerified = snapshot.verifiedBrowserUrl
        if (!preVerified.isNullOrBlank()) {
            val host = extractHost(preVerified) ?: preVerified.lowercase()
            if (isHostAllowed(host, allowedDomains)) {
                return BrowserEvaluation.Allowed(
                    sanitizedSnapshot = snapshot.copy(
                        rootNode = stripBrowserChrome(snapshot.rootNode),
                        verifiedBrowserUrl = host
                    ),
                    resolvedHost = host,
                    urlWasObservedNow = false
                )
            }
        }

        return BrowserEvaluation.Blocked(
            reason = "صفحه مرورگر بدون نشانی تأییدشده نادیده گرفته شد",
            clearCachedVerification = false
        )
    }

    fun extractBrowserUrl(rootNode: UiNodeSnapshot): String? {
        for (node in rootNode.flatten()) {
            val id = node.viewIdResourceName?.substringAfterLast('/')?.lowercase() ?: continue
            val isUrlBar = URL_BAR_ID_TOKENS.any { token -> id == token || id.contains(token) }
            if (!isUrlBar) continue

            val candidate = node.text?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.contentDescription?.trim()?.takeIf { it.isNotEmpty() }
                ?: continue

            val lower = candidate.lowercase()
            if (URL_PLACEHOLDER_HINTS.any { lower.contains(it) }) {
                return null
            }
            return candidate
        }
        return null
    }

    fun extractHost(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        val lower = trimmed.lowercase()
        if (BLOCKED_NON_WEB_SCHEMES.any { lower.startsWith(it) }) return null

        val withoutScheme = SCHEME_PREFIX_REGEX.replace(lower, "")
        // Reject any other unknown scheme like "mailto:" or "tel:" (distinguished from host:port)
        val slashIdx = withoutScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = if (slashIdx >= 0) withoutScheme.substring(0, slashIdx) else withoutScheme
        if (authority.isEmpty()) return null

        val withoutUserInfo = authority.substringAfterLast('@')
        val hostPart = withoutUserInfo.substringBefore(':').trimEnd('.')
        if (hostPart.isEmpty()) return null
        if (hostPart == "localhost") return hostPart

        return if (VALID_HOST_REGEX.matches(hostPart)) hostPart else null
    }

    fun isHostAllowed(host: String?, allowedDomains: Set<String>): Boolean {
        if (allowedDomains.isEmpty()) return true
        val normalizedHost = host?.trim()?.lowercase()?.trimEnd('.') ?: return false
        if (normalizedHost.isEmpty()) return false

        val hostLabels = normalizedHost.split('.')

        for (rawRule in allowedDomains) {
            val cleaned = normalizeDomainRule(rawRule) ?: continue
            if (cleaned.contains('.')) {
                // Full domain or subdomain rule (e.g., "1xbet.com", "m.1xbet.ir")
                if (normalizedHost == cleaned || normalizedHost.endsWith(".$cleaned")) {
                    return true
                }
            } else {
                // Brand / mirror token rule (e.g., "1xbet", "1x-bet", "xbet", "melbet")
                // Match against non-TLD labels (or single-label host) to handle mirror rotation safely
                // while rejecting query strings or unrelated sites.
                val matchableLabels = if (hostLabels.size > 1) hostLabels.dropLast(1) else hostLabels
                if (matchableLabels.any { label -> label.contains(cleaned) }) {
                    return true
                }
            }
        }
        return false
    }

    fun stripBrowserChrome(rootNode: UiNodeSnapshot): UiNodeSnapshot {
        // Prefer isolating the rendered WebView/GeckoView subtree when it contains readable content.
        val webSubtree = findPrimaryWebViewNode(rootNode)
        if (webSubtree != null && webSubtree.collectReadableLines().isNotEmpty()) {
            return webSubtree
        }
        return pruneChromeNodes(rootNode) ?: rootNode.copy(children = emptyList())
    }

    private fun hasWebContentNode(rootNode: UiNodeSnapshot): Boolean =
        findPrimaryWebViewNode(rootNode) != null ||
            rootNode.flatten().any { node ->
                val id = node.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
                id.contains("compositor_view") || id.contains("content_view") || id.contains("geckoview")
            }

    private fun findPrimaryWebViewNode(node: UiNodeSnapshot): UiNodeSnapshot? {
        if (node.isPassword) return null
        val cls = node.className.orEmpty()
        if (cls.endsWith("WebView") || cls.contains("GeckoView", ignoreCase = true)) {
            if (node.collectReadableLines().isNotEmpty()) {
                return node
            }
        }
        var best: UiNodeSnapshot? = null
        var bestLineCount = 0
        for (child in node.children) {
            val found = findPrimaryWebViewNode(child) ?: continue
            val count = found.collectReadableLines().size
            if (count > bestLineCount) {
                best = found
                bestLineCount = count
            }
        }
        return best
    }

    private fun pruneChromeNodes(node: UiNodeSnapshot): UiNodeSnapshot? {
        if (node.isPassword) return null
        val id = node.viewIdResourceName?.substringAfterLast('/')?.lowercase()
        if (id != null && BROWSER_CHROME_ID_TOKENS.any { token -> id == token || id.contains(token) }) {
            return null
        }

        val prunedChildren = node.children.mapNotNull { pruneChromeNodes(it) }
        val textNorm = node.text?.trim()?.lowercase()
        val descNorm = node.contentDescription?.trim()?.lowercase()
        val cleanText = if (textNorm != null && textNorm in BROWSER_UI_EXACT_NOISE) null else node.text
        val cleanDesc = if (descNorm != null && descNorm in BROWSER_UI_EXACT_NOISE) null else node.contentDescription

        return node.copy(
            text = cleanText,
            contentDescription = cleanDesc,
            children = prunedChildren
        )
    }

    private fun normalizeDomainRule(rawRule: String): String? {
        val trimmed = rawRule.trim().lowercase()
        if (trimmed.isEmpty()) return null
        val withoutScheme = SCHEME_PREFIX_REGEX.replace(trimmed, "")
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val withoutPort = authority.substringBefore(':')
        val cleaned = withoutPort
            .removePrefix("*.")
            .removePrefix("www.")
            .trim('.')
        return cleaned.takeIf { it.isNotEmpty() }
    }
}
