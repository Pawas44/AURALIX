import Foundation

struct ArtworkUrlHelper {
    /**
     * Transforms any thumbnail / album art URL into its highest possible reliable resolution.
     * - Apple / iTunes CDN (mzstatic.com): upgrades /\d+x\d+bb to /800x800bb studio square art.
     * - Spotify CDN (scdn.co): upgrades 64px/300px hashes (4851/1e02) to 640px (b273).
     * - YouTube Music (Google User Content / GGPHT): uses =w800-h800-l90-rj, stripping session query parameters.
     * - YouTube Video Thumbnails: clean https://i.ytimg.com/vi/<videoId>/hqdefault.jpg.
     */
    static func getHighResArtworkUrl(_ url: String?, videoId: String = "") -> String {
        let raw = url?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if raw.isEmpty || raw.lowercased() == "null" {
            return videoId.isEmpty ? "" : "https://i.ytimg.com/vi/\(videoId)/hqdefault.jpg"
        }

        let cleanUrl = raw.hasPrefix("//") ? "https:\(raw)" : raw

        // 0. Apple Music / iTunes CDN
        if cleanUrl.contains("mzstatic.com"),
           let regex = try? NSRegularExpression(pattern: #"/\d+x\d+bb"#) {
            let range = NSRange(cleanUrl.startIndex..., in: cleanUrl)
            return regex.stringByReplacingMatches(in: cleanUrl, options: [], range: range, withTemplate: "/800x800bb")
        }

        // 0b. Spotify CDN upgrade
        if cleanUrl.contains("scdn.co/image/ab67616d0000") {
            return cleanUrl
                .replacingOccurrences(of: "ab67616d00001e02", with: "ab67616d0000b273")
                .replacingOccurrences(of: "ab67616d00004851", with: "ab67616d0000b273")
        }

        // 1. Google User Content / YouTube Music Album Cover CDN
        if cleanUrl.contains("googleusercontent.com") || cleanUrl.contains("ggpht.com") {
            let base = cleanUrl.components(separatedBy: "?").first ?? cleanUrl
            if let regex = try? NSRegularExpression(pattern: "=w\\d+-h\\d+[^?#]*") {
                let range = NSRange(base.startIndex..., in: base)
                let replaced = regex.stringByReplacingMatches(in: base, options: [], range: range, withTemplate: "=w800-h800-l90-rj")
                if replaced != base { return replaced }
            }
            if let regex = try? NSRegularExpression(pattern: "=s\\d+[^?#]*") {
                let range = NSRange(base.startIndex..., in: base)
                let replaced = regex.stringByReplacingMatches(in: base, options: [], range: range, withTemplate: "=s800-c-k-no-rj")
                if replaced != base { return replaced }
            }
            if !base.contains("=") {
                return "\(base)=w800-h800-l90-rj"
            }
            return base
        }

        // 2. YouTube Thumbnail URLs
        if cleanUrl.contains("ytimg.com") || cleanUrl.contains("youtube.com") {
            var extractedId = videoId
            if extractedId.isEmpty {
                if let regex = try? NSRegularExpression(pattern: #"/vi(?:_webp)?/([a-zA-Z0-9_-]{11})/"#) {
                    let range = NSRange(cleanUrl.startIndex..., in: cleanUrl)
                    if let match = regex.firstMatch(in: cleanUrl, options: [], range: range),
                       let r = Range(match.range(at: 1), in: cleanUrl) {
                        extractedId = String(cleanUrl[r])
                    }
                }
            }
            if !extractedId.isEmpty {
                return "https://i.ytimg.com/vi/\(extractedId)/hqdefault.jpg"
            }
            return cleanUrl.components(separatedBy: "?").first ?? cleanUrl
        }

        return cleanUrl
    }
}
