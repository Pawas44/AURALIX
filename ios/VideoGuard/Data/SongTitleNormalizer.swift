import Foundation

struct SongTitleNormalizer {

    private static let videoFluffPatterns: [String] = [
        "(?i)\\b(official music video|official video|music video|lyric video|lyrical video|visualizer|audio video)\\b",
        "(?i)\\b(official audio|original audio|full audio|studio audio)\\b",
        "(?i)\\b(full song|full video|complete song|title track|full track)\\b",
        "(?i)\\b(4k ultra hd|4k uhd|4k video|4k|1080p|720p|hd video|hd|uhd)\\b",
        "(?i)\\b(remastered|remaster|digitally remastered|dolby atmos|spatial audio)\\b",
        "(?i)\\b(lyrics|with lyrics|lyric|lyrics video|song lyrics)\\b",
        "(?i)\\b(best bollywood songs?|romantic songs?|love songs?|trending songs?|hit songs?|sad songs?)\\b",
        "(?i)\\b(best songs?|latest songs?|new songs?|top hits?|playlist|jukebox)\\b",
        "(?i)\\b(prod(?:uced)?\\.?\\s+by\\s+[^|\\-]+)",
        "(?i)\\b(directed by\\s+[^|\\-]+)",
        "(?i)\\b(choreography by\\s+[^|\\-]+)",
        "(?i)\\b(teaser|trailer|promo|glimpse|sneak peek)\\b",
        "(?i)\\b(status|whatsapp status|fullscreen status|shorts|reels)\\b",
        "(?i)#[a-zA-Z0-9_]+",
        "(?i)\\b(20[12][0-9]|19[89][0-9])\\b"
    ]

    static func removeEmojis(_ text: String) -> String {
        return text.unicodeScalars
            .filter { !$0.properties.isEmojiPresentation && !$0.properties.isEmoji }
            .map { String($0) }
            .joined()
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func removeVideoFluff(_ text: String) -> String {
        var clean = text
        for pattern in videoFluffPatterns {
            if let regex = try? NSRegularExpression(pattern: pattern) {
                let range = NSRange(clean.startIndex..., in: clean)
                clean = regex.stringByReplacingMatches(in: clean, options: [], range: range, withTemplate: " ")
            }
        }
        return clean.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func cleanPunctuation(_ text: String) -> String {
        let dollarNormalized = text.replacingOccurrences(of: "$", with: "s").replacingOccurrences(of: "&", with: " and ")
        let pattern = "[^a-zA-Z0-9\\s\\u0900-\\u097F\\u0A00-\\u0A7F\\u0600-\\u06FF]"
        if let regex = try? NSRegularExpression(pattern: pattern) {
            let range = NSRange(dollarNormalized.startIndex..., in: dollarNormalized)
            let cleaned = regex.stringByReplacingMatches(in: dollarNormalized, options: [], range: range, withTemplate: " ")
            return cleaned.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return dollarNormalized
    }

    static func normalizeRomanizedPhonetics(_ text: String) -> String {
        var s = text.lowercased()
        s = s.replacingOccurrences(of: "aa+", with: "a", options: .regularExpression)
        s = s.replacingOccurrences(of: "ee+", with: "i", options: .regularExpression)
        s = s.replacingOccurrences(of: "oo+", with: "u", options: .regularExpression)
        s = s.replacingOccurrences(of: "kh", with: "k")
        s = s.replacingOccurrences(of: "gh", with: "g")
        s = s.replacingOccurrences(of: "ph", with: "f")
        s = s.replacingOccurrences(of: "th", with: "t")
        s = s.replacingOccurrences(of: "bh", with: "b")
        s = s.replacingOccurrences(of: "dh", with: "d")
        s = s.replacingOccurrences(of: "sh", with: "s")
        s = s.replacingOccurrences(of: "z", with: "j")
        s = s.replacingOccurrences(of: "v", with: "w")
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func normalizeForSearch(_ text: String) -> String {
        let withoutEmoji = removeEmojis(text)
        let withoutFluff = removeVideoFluff(withoutEmoji)
        var clean = withoutFluff
            .replacingOccurrences(of: "(?i)\\[.*?\\]|\\(.*?\\)", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "(?i)\\b(ft\\.?|feat\\.?|featuring)\\s+[^|\\-]+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "[|/•&\\-_]+", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)

        if clean.hasPrefix("\"") && clean.hasSuffix("\"") && clean.count > 1 {
            clean = String(clean.dropFirst().dropLast())
        }
        return clean.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func normalizeForMatching(_ text: String) -> String {
        let withoutEmoji = removeEmojis(text)
        let withoutFluff = removeVideoFluff(withoutEmoji)
        return cleanPunctuation(withoutFluff).lowercased()
    }

    static func levenshteinDistance(_ s1: String, _ s2: String) -> Int {
        let a = Array(s1)
        let b = Array(s2)
        let len1 = a.count
        let len2 = b.count
        if len1 == 0 { return len2 }
        if len2 == 0 { return len1 }

        var dp = Array(repeating: Array(repeating: 0, count: len2 + 1), count: len1 + 1)
        for i in 0...len1 { dp[i][0] = i }
        for j in 0...len2 { dp[0][j] = j }

        for i in 1...len1 {
            for j in 1...len2 {
                let cost = a[i - 1] == b[j - 1] ? 0 : 1
                dp[i][j] = min(dp[i - 1][j] + 1, min(dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost))
            }
        }
        return dp[len1][len2]
    }

    static func calculateSimilarity(_ a: String, _ b: String) -> Double {
        let n1 = normalizeForMatching(a)
        let n2 = normalizeForMatching(b)
        if n1 == n2 { return 1.0 }
        if n1.isEmpty || n2.isEmpty { return 0.0 }

        if n1.contains(n2) || n2.contains(n1) {
            let minLen = Double(min(n1.count, n2.count))
            let maxLen = Double(max(n1.count, n2.count))
            let ratio = maxLen > 0 ? minLen / maxLen : 0.0
            if minLen >= 4.0 && ratio >= 0.72 { return ratio }
        }

        let tokens1 = Set(n1.split(separator: " ").map(String.init).filter { $0.count > 1 })
        let tokens2 = Set(n2.split(separator: " ").map(String.init).filter { $0.count > 1 })
        let intersection = tokens1.intersection(tokens2).count
        let union = tokens1.union(tokens2).count
        let jaccard = union > 0 ? Double(intersection) / Double(union) : 0.0

        let maxLen = max(n1.count, n2.count)
        let levRatio = maxLen > 0 ? (1.0 - Double(levenshteinDistance(n1, n2)) / Double(maxLen)) : 0.0

        let p1 = normalizeRomanizedPhonetics(n1)
        let p2 = normalizeRomanizedPhonetics(n2)
        let phoneticRatio: Double
        if p1 == p2 {
            phoneticRatio = 1.0
        } else {
            let pMax = max(p1.count, p2.count)
            phoneticRatio = pMax > 0 ? (1.0 - Double(levenshteinDistance(p1, p2)) / Double(pMax)) : 0.0
        }

        return max(jaccard, max(levRatio, phoneticRatio))
    }
}
