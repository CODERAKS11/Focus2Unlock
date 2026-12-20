package com.example.blocker

import java.net.URI
import java.util.Locale

/**
 * Pure, deterministic, 100% on-device kid-safe web filter engine.
 * Blocks adult/explicit domains, adult TLDs, explicit search keywords, and user-added
 * custom sites/keywords using safe boundary matching to prevent false positives on study terms.
 */
object AdultContentFilter {

    private val ADULT_TLDS = setOf(
        "xxx", "porn", "adult", "sex", "sexy", "cam", "cams", "tube", "xnxx"
    )

    // Curated kid-safe adult domain suffixes (matched strictly as exact domain or subdomain).
    private val BUILT_IN_ADULT_DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "tube8.com", "spankbang.com", "beeg.com", "brazzers.com",
        "bangbros.com", "realitykings.com", "naughtyamerica.com", "mofos.com",
        "chaturbate.com", "stripchat.com", "bongacams.com", "cam4.com", "myfreecams.com",
        "livejasmin.com", "onlyfans.com", "fansly.com", "manyvids.com", "clips4sale.com",
        "rule34.xxx", "nhentai.net", "hanime.tv", "hentaihaven.xxx", "e-hentai.org",
        "exhentai.org", "gelbooru.com", "danbooru.donmai.us", "sankakucomplex.com",
        "eporner.com", "txxx.com", "hclips.com", "vporn.com", "porntrex.com",
        "motherless.com", "heavy-r.com", "efukt.com", "hqporner.com", "daftsex.com",
        "fapello.com", "coomer.su", "kemono.su", "thothub.to", "leakedmodels.com",
        "erome.com", "literotica.com", "sex.com", "porn.com", "adultfriendfinder.com",
        "fling.com", "ashleymadison.com", "camsoda.com", "flirt4free.com", "jerkmate.com",
        "imlive.com", "streamate.com", "jasmin.com", "porndude.com", "theporndude.com",
        "mrskin.com", "playboy.com", "penthouse.com", "hustler.com", "brazzersnetwork.com",
        "wicked.com", "vivid.com", "digitalplayground.com", "blacked.com", "vixen.com",
        "tushy.com", "deeper.com", "slayed.com", "teamskeet.com", "nubiles.net",
        "twistys.com", "babes.com", "fakehub.com", "spizoo.com", "julesjordan.com",
        "evilangel.com", "kink.com", "burningangel.com", "girlsway.com", "metart.com",
        "hegre.com", "joymii.com", "femjoy.com", "xart.com", "watchmygf.me",
        "tnaflix.com", "drtuber.com", "sunporno.com", "empflix.com", "alotporn.com",
        "fuq.com", "gotporn.com", "porn300.com", "pornone.com", "upornia.com",
        "javhd.com", "javbus.com", "missav.com", "jable.tv", "supjav.com",
        "r18.com", "dmm.co.jp", "pornhd.com", "4tube.com", "fapvid.com",
        "porngo.com", "pornhat.com", "pornpics.com", "imagefap.com", "xbooru.com",
        "f95zone.to", "nutaku.net", "luscious.net", "multporn.net", "8muses.com",
        "tsumino.com", "hitomi.la", "asmhentai.com", "pururin.to", "nudevista.com",
        "tubegalore.com", "tblop.com", "ixxx.com", "pornmd.com", "findtubes.com"
    )

    // Built-in explicit keywords matched using strict word boundaries to avoid false positives
    // on academic words (e.g., "analysis", "assessment", "class", "document", "essex").
    private val BUILT_IN_ADULT_KEYWORDS = listOf(
        "porn", "porno", "pornography", "pornhub", "xvideos", "xnxx", "xhamster",
        "redtube", "youporn", "hentai", "nsfw", "xxx", "nude", "nudes", "nudity",
        "naked", "boobs", "tits", "pussy", "cock", "dick", "blowjob", "handjob",
        "footjob", "creampie", "bukkake", "gangbang", "threesome", "orgasm", "masturbate",
        "masturbation", "fap", "fapping", "erotica", "erotic", "stripclub", "stripper",
        "camgirl", "camboy", "webcam sex", "onlyfans", "fansly", "sex tape", "sextape",
        "sex video", "sex chat", "sext", "sexting", "milf", "bdsm", "fetish", "dildo",
        "vibrator", "incest", "bestiality", "deepfake porn", "rule34", "doujinshi",
        "ecchi", "ahegao", "jav", "playboy", "brazzers", "chaturbate", "escort service",
        "hot girls naked", "watch porn", "free porn", "adult video", "adult site"
    )

    private val BUILT_IN_KEYWORD_REGEXES: List<Regex> = BUILT_IN_ADULT_KEYWORDS.map { kw ->
        Regex("\\b${Regex.escape(kw)}\\b", RegexOption.IGNORE_CASE)
    }

    /**
     * Normalizes user input or browser bar text into a clean lowercase host string.
     */
    fun normalizeSiteInput(raw: String): String {
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val parsedHost = runCatching { URI(withScheme).host }.getOrNull()
        val rawHost = (parsedHost ?: trimmed.substringBefore('/').substringBefore('?').substringBefore('#'))
            .trim()
            .trimEnd('.')
            .removePrefix("www.")
            .removePrefix("m.")
        return rawHost.takeIf { it.contains('.') && !it.contains(' ') } ?: ""
    }

    fun normalizeKeywordInput(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }

    /**
     * Evaluates text captured from a browser address bar or search input.
     * Returns a safe BlockResult (never leaking explicit words) or null if allowed.
     */
    fun evaluateBrowserText(
        rawText: String,
        adultFilterEnabled: Boolean,
        customBlockedSites: Set<String>,
        customBlockedKeywords: Set<String>
    ): WebBlockMatch? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)

        // 1. Check host/domain against custom blocked sites and built-in adult domains/TLDs.
        val candidateHost = extractCandidateHost(lower)
        if (candidateHost != null) {
            if (customBlockedSites.any { site -> matchesDomain(candidateHost, site) }) {
                return WebBlockMatch(reason = WebBlockReason.CUSTOM_SITE, safeLabel = candidateHost)
            }
            if (adultFilterEnabled) {
                val tld = candidateHost.substringAfterLast('.', "")
                if (tld in ADULT_TLDS) {
                    return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
                }
                if (BUILT_IN_ADULT_DOMAINS.any { domain -> matchesDomain(candidateHost, domain) }) {
                    return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
                }
            }
        }

        // 2. Decode common URL query separators so "foo+bar" or "foo%20bar" matches word boundaries cleanly.
        val searchable = lower
            .replace("%20", " ")
            .replace('+', ' ')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('/', ' ')
            .replace('?', ' ')
            .replace('&', ' ')
            .replace('=', ' ')

        // 3. Check custom blocked keywords (strict word boundary matching).
        for (rawKw in customBlockedKeywords) {
            val kw = normalizeKeywordInput(rawKw)
            if (kw.isEmpty()) continue
            val regex = Regex("\\b${Regex.escape(kw)}\\b", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(searchable) || regex.containsMatchIn(lower)) {
                return WebBlockMatch(reason = WebBlockReason.CUSTOM_KEYWORD, safeLabel = kw)
            }
        }

        // 4. Check built-in kid-safe adult keywords (strict word boundary matching).
        if (adultFilterEnabled) {
            if (BUILT_IN_KEYWORD_REGEXES.any { it.containsMatchIn(searchable) }) {
                return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult content")
            }
        }

        return null
    }

    /**
     * Fast domain-only check used by SafeDnsVpnService for UDP port-53 DNS queries.
     */
    fun evaluateDomain(
        domain: String,
        adultFilterEnabled: Boolean,
        customBlockedSites: Set<String>,
        customBlockedKeywords: Set<String>
    ): WebBlockMatch? {
        val cleanHost = domain.trim().lowercase(Locale.ROOT).trimEnd('.').removePrefix("www.")
        if (cleanHost.isEmpty() || !cleanHost.contains('.')) return null

        // Ignore localhost/internal/connectivity checks and DNS servers.
        if (cleanHost.endsWith(".local") || cleanHost == "localhost") return null

        if (customBlockedSites.any { site -> matchesDomain(cleanHost, site) }) {
            return WebBlockMatch(reason = WebBlockReason.CUSTOM_SITE, safeLabel = cleanHost)
        }

        if (adultFilterEnabled) {
            val tld = cleanHost.substringAfterLast('.', "")
            if (tld in ADULT_TLDS) {
                return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
            }
            if (BUILT_IN_ADULT_DOMAINS.any { blocked -> matchesDomain(cleanHost, blocked) }) {
                return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
            }
        }

        val tokens = cleanHost.replace('.', ' ').replace('-', ' ').replace('_', ' ')
        for (rawKw in customBlockedKeywords) {
            val kw = normalizeKeywordInput(rawKw)
            if (kw.isEmpty()) continue
            val regex = Regex("\\b${Regex.escape(kw)}\\b", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(tokens) || regex.containsMatchIn(cleanHost)) {
                return WebBlockMatch(reason = WebBlockReason.CUSTOM_KEYWORD, safeLabel = kw)
            }
        }

        if (adultFilterEnabled) {
            if (BUILT_IN_KEYWORD_REGEXES.any { it.containsMatchIn(tokens) }) {
                return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
            }
        }

        return null
    }

    private fun extractCandidateHost(lowerText: String): String? {
        val candidate = lowerText.trim()
        if (candidate.isEmpty()) return null
        val withScheme = if (candidate.contains("://")) candidate else "https://$candidate"
        val host = runCatching { URI(withScheme).host }.getOrNull()
        val cleaned = (host ?: candidate.substringBefore('/').substringBefore('?').substringBefore(' '))
            .trim()
            .trimEnd('.')
            .removePrefix("www.")
        return cleaned.takeIf {
            it.contains('.') && !it.contains(' ') && it.length >= 4 && !it.startsWith('.')
        }
    }

    private fun matchesDomain(host: String, blockedDomain: String): Boolean {
        val cleanBlocked = blockedDomain.trim().lowercase(Locale.ROOT).removePrefix("www.").trimEnd('.')
        if (cleanBlocked.isEmpty()) return false
        return host == cleanBlocked || host.endsWith(".$cleanBlocked")
    }
}

enum class WebBlockReason {
    ADULT_CONTENT,
    CUSTOM_SITE,
    CUSTOM_KEYWORD
}

data class WebBlockMatch(
    val reason: WebBlockReason,
    val safeLabel: String
)
