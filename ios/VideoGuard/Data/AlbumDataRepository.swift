import Foundation

final class AlbumDataRepository {
    static let shared = AlbumDataRepository()

    static let curatedReleases: [AlbumItem] = [
        AlbumItem(
            id: "album_glory",
            title: "GLORY",
            artist: "Yo Yo Honey Singh",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273760bc21008f1b621e25e4f45",
            year: "2024",
            trackCount: 18,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_moosetape",
            title: "Moosetape",
            artist: "Sidhu Moose Wala",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273e34b9d0738e44fa789b7eb50",
            year: "2021",
            trackCount: 32,
            releaseType: "Mixtape",
            isCurated: true
        ),
        AlbumItem(
            id: "album_making_memories",
            title: "Making Memories",
            artist: "Karan Aujla, Ikky",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273bc3674681329b3f9ff43e2f9",
            year: "2023",
            trackCount: 9,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_four_you",
            title: "Four You",
            artist: "Karan Aujla",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273752e5057b2cb7980ffca3260",
            year: "2023",
            trackCount: 4,
            releaseType: "EP",
            isCurated: true
        ),
        AlbumItem(
            id: "album_still_here",
            title: "Still Here",
            artist: "KR$NA",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b27393d6d539828d54157e841261",
            year: "2021",
            trackCount: 9,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_hard_drive",
            title: "Hard Drive Vol. 1",
            artist: "Raftaar",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b2733cba73be6be9bfec6f642646",
            year: "2022",
            trackCount: 7,
            releaseType: "Mixtape",
            isCurated: true
        ),
        AlbumItem(
            id: "album_rockstar",
            title: "Rockstar",
            artist: "A. R. Rahman, Mohit Chauhan",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273a7f80db27d5320c0f86eeff0",
            year: "2011",
            trackCount: 14,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_animal",
            title: "Animal",
            artist: "Pritam, Vishal Mishra, Manan",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b27318ff24f5a34e8f85eeecb510",
            year: "2023",
            trackCount: 14,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_ghost",
            title: "Ghost",
            artist: "Diljit Dosanjh",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b27301daec6faae61ba7f3295c2f",
            year: "2023",
            trackCount: 21,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_open_letter",
            title: "Open Letter",
            artist: "Talha Anjum, Umair",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273618146aaecf3e09886fdf06a",
            year: "2023",
            trackCount: 15,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_aashiqui2",
            title: "Aashiqui 2",
            artist: "Mithoon, Ankit Tiwari, Arijit Singh",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273cb181fa39fb39366e6eb293e",
            year: "2013",
            trackCount: 11,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_karam",
            title: "Karam",
            artist: "KSHMR",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b273860bb4f7960fa0a37e170da5",
            year: "2023",
            trackCount: 14,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_starboy",
            title: "Starboy",
            artist: "The Weeknd",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b2734718e2b124f79258be7bc452",
            year: "2016",
            trackCount: 18,
            releaseType: "Album",
            isCurated: true
        ),
        AlbumItem(
            id: "album_after_hours",
            title: "After Hours",
            artist: "The Weeknd",
            coverUrl: "https://i.scdn.co/image/ab67616d0000b2738863bc11d2aa12b54f5aeb36",
            year: "2020",
            trackCount: 14,
            releaseType: "Album",
            isCurated: true
        )
    ]

    func getUserAlbums() -> [AlbumItem] {
        var raw: [VideoItem] = []
        for pl in UserDataRepository.shared.playlists where MusicContentClassifier.shared.isMusicPlaylist(pl) {
            raw.append(contentsOf: pl.videos)
        }
        raw.append(contentsOf: UserDataRepository.shared.history)
        let all = MusicContentClassifier.shared.filterMusicOnly(raw)

        var groups: [String: [VideoItem]] = [:]
        for item in all {
            let alb = item.album.trimmingCharacters(in: .whitespacesAndNewlines)
            if alb.isEmpty || alb.lowercased() == "single" || alb.lowercased() == "unknown" || alb.lowercased() == "youtube music" { continue }
            let key = "\(alb.lowercased()):::\(item.artist.lowercased())"
            groups[key, default: []].append(item)
        }

        return groups.compactMap { (_, group) -> AlbumItem? in
            guard let first = group.first else { return nil }
            let albumName = first.album.trimmingCharacters(in: .whitespacesAndNewlines)
            let isMixtape = albumName.lowercased().contains("tape") ||
                            albumName.lowercased().contains("mix") ||
                            albumName.lowercased().contains("vol")
            let albumId = "user_album_\(abs(albumName.hashValue))"
            let artistName = first.artist.isEmpty ? first.channelName : first.artist
            let distinctTracks = SongDeduplicationEngine.deduplicate(group)
            let resolvedCover = AlbumArtworkResolver.shared.resolveArtwork(
                albumId: albumId,
                title: albumName,
                artist: artistName,
                primaryUrl: first.thumbnailUrl,
                tracks: distinctTracks
            )

            return AlbumItem(
                id: albumId,
                title: albumName,
                artist: artistName,
                coverUrl: resolvedCover.isEmpty ? first.thumbnailUrl : resolvedCover,
                year: "2024",
                trackCount: distinctTracks.count,
                releaseType: isMixtape ? "Mixtape" : "Album",
                tracks: distinctTracks,
                isCurated: false
            )
        }
    }

    func getAllAlbums() -> [AlbumItem] {
        let userAlbums = getUserAlbums()
        let userTitles = Set(userAlbums.map { $0.title.lowercased() })
        let remainingCurated = Self.curatedReleases.filter { !userTitles.contains($0.title.lowercased()) }
        return (userAlbums + remainingCurated)
    }

    func getMixtapes() -> [AlbumItem] {
        getAllAlbums().filter {
            $0.releaseType.lowercased() == "mixtape" ||
            $0.title.lowercased().contains("tape") ||
            $0.title.lowercased().contains("mix")
        }
    }

    func getPureAlbums() -> [AlbumItem] {
        getAllAlbums().filter {
            $0.releaseType.lowercased() != "mixtape" &&
            !$0.title.lowercased().contains("tape")
        }
    }

    func searchAlbums(query: String) async -> [AlbumItem] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return getAllAlbums() }

        var outList: [AlbumItem] = []
        guard let url = URL(string: "https://music.youtube.com/youtubei/v1/search?key=\(YouTubeSyncEngine.innerTubeApiKey)") else {
            return getAllAlbums().filter { $0.title.localizedCaseInsensitiveContains(trimmed) || $0.artist.localizedCaseInsensitiveContains(trimmed) }
        }

        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json; charset=UTF-8", forHTTPHeaderField: "Content-Type")
        req.setValue(YouTubeSyncEngine.desktopUA, forHTTPHeaderField: "User-Agent")
        req.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
        req.setValue("https://music.youtube.com/", forHTTPHeaderField: "Referer")
        req.setValue("67", forHTTPHeaderField: "X-YouTube-Client-Name")
        req.setValue("1.20240101.01.00", forHTTPHeaderField: "X-YouTube-Client-Version")

        let payload: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20240101.01.00",
                    "hl": "en",
                    "gl": "IN"
                ]
            ],
            "query": trimmed,
            "params": "EgWKAQIYAWoKEAkQChAFEAMQBA=="
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: payload)

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            if let http = resp as? HTTPURLResponse, http.statusCode == 200,
               let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] {
                let contents = json["contents"] as? [String: Any]
                let tabbed = contents?["tabbedSearchResultsRenderer"] as? [String: Any]
                let tabs = tabbed?["tabs"] as? [[String: Any]]
                let tab0 = tabs?.first?["tabRenderer"] as? [String: Any]
                let tabContent = tab0?["content"] as? [String: Any]
                let shelves = (tabContent?["sectionListRenderer"] as? [String: Any])?["contents"] as? [[String: Any]]

                if let shelves = shelves {
                    for shelf in shelves {
                        let musicShelf = shelf["musicShelfRenderer"] as? [String: Any]
                        let items = musicShelf?["contents"] as? [[String: Any]] ?? []

                        for it in items {
                            guard let itObj = it["musicResponsiveListItemRenderer"] as? [String: Any],
                                  let cols = itObj["flexColumns"] as? [[String: Any]], !cols.isEmpty else { continue }

                            let runs0 = ((cols[0]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])?["runs"] as? [[String: Any]]
                            let title = (runs0?.first?["text"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                            if title.isEmpty { continue }

                            let itData = (try? JSONSerialization.data(withJSONObject: itObj)) ?? Data()
                            let itStr = String(data: itData, encoding: .utf8) ?? ""

                            var browseId = ""
                            if let regex = try? NSRegularExpression(pattern: #""browseId":\s*"(MPREb_[^"]+)""#),
                               let m = regex.firstMatch(in: itStr, range: NSRange(itStr.startIndex..., in: itStr)),
                               let r = Range(m.range(at: 1), in: itStr) {
                                browseId = String(itStr[r])
                            }

                            var pid = ""
                            if let regex = try? NSRegularExpression(pattern: #""playlistId":\s*"([^"]+)""#),
                               let m = regex.firstMatch(in: itStr, range: NSRange(itStr.startIndex..., in: itStr)),
                               let r = Range(m.range(at: 1), in: itStr) {
                                pid = String(itStr[r])
                            }

                            let effectiveId = !browseId.isEmpty ? browseId : (!pid.isEmpty ? pid : "album_\(abs(title.hashValue))")

                            let thumbObj = itObj["thumbnail"] as? [String: Any]
                            let thumbs = ((thumbObj?["musicThumbnailRenderer"] as? [String: Any])?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]]
                                ?? ((thumbObj?["croppedSquareThumbnailRenderer"] as? [String: Any])?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]]
                                ?? (thumbObj?["thumbnails"] as? [[String: Any]])

                            var thumbUrl = thumbs?.last?["url"] as? String ?? ""
                            thumbUrl = AlbumArtworkResolver.cleanUrl(thumbUrl)

                            var relType = "Album"
                            var year = "2024"
                            var artists: [String] = []

                            if cols.count > 1 {
                                let runs1 = ((cols[1]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])?["runs"] as? [[String: Any]] ?? []
                                for r in runs1 {
                                    let t = (r["text"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                                    if t == "•" || t == "," || t == "&" || t.isEmpty { continue }
                                    let low = t.lowercased()
                                    if low == "album" || low == "ep" || low == "single" || low == "mixtape" {
                                        relType = t
                                    } else if t.range(of: #"^\d{4}$"#, options: .regularExpression) != nil {
                                        year = t
                                    } else if t.count > 1 {
                                        artists.append(t)
                                    }
                                }
                            }

                            let artistName = artists.isEmpty ? trimmed : artists.joined(separator: ", ")
                            let resolvedCover = AlbumArtworkResolver.shared.resolveArtwork(
                                albumId: effectiveId,
                                title: title,
                                artist: artistName,
                                primaryUrl: thumbUrl
                            )

                            outList.append(
                                AlbumItem(
                                    id: effectiveId,
                                    title: title,
                                    artist: artistName,
                                    coverUrl: resolvedCover.isEmpty ? thumbUrl : resolvedCover,
                                    year: year,
                                    releaseType: relType
                                )
                            )
                        }
                    }
                }
            }
        } catch {}

        if !outList.isEmpty {
            var seen = Set<String>()
            return outList.filter { seen.insert(MusicMetadataEngine.shared.normalizeMatchKey($0.title)).inserted }
        } else {
            return getAllAlbums().filter {
                $0.title.localizedCaseInsensitiveContains(trimmed) ||
                $0.artist.localizedCaseInsensitiveContains(trimmed)
            }
        }
    }

    func fetchArtistDiscography(artistName: String) async -> [AlbumItem] {
        let structured = await MusicMetadataEngine.shared.fetchArtistDiscography(artistName: artistName)
        let ytAlbums = await searchAlbums(query: artistName).filter { cand in
            cand.artist.localizedCaseInsensitiveContains(artistName) ||
            artistName.localizedCaseInsensitiveContains(cand.artist.components(separatedBy: ",").first ?? "")
        }
        var seen = Set<String>()
        let merged = (ytAlbums + structured).filter { alb in
            let k = MusicMetadataEngine.shared.normalizeMatchKey(alb.title)
            return !k.isEmpty && seen.insert(k).inserted
        }
        let order: [String: Int] = ["Album": 0, "EP": 1, "Mixtape": 2, "Soundtrack": 3, "Compilation": 4]
        return merged.sorted {
            let p0 = order[$0.releaseType] ?? 5
            let p1 = order[$1.releaseType] ?? 5
            if p0 != p1 { return p0 < p1 }
            return $0.year > $1.year
        }
    }

    func getOrFetchAlbumTracks(albumId: String, albumTitle: String = "") async -> [VideoItem] {
        if let existing = getAllAlbums().first(where: { $0.id == albumId }) {
            return await getOrFetchAlbumTracks(album: existing)
        }
        let album = AlbumItem(id: albumId, title: albumTitle.isEmpty ? "Album" : albumTitle, artist: "Various Artists", coverUrl: "")
        return await getOrFetchAlbumTracks(album: album)
    }

    func getOrFetchAlbumTracks(album: AlbumItem) async -> [VideoItem] {
        if !album.tracks.isEmpty && !album.id.hasPrefix("user_album_") { return album.tracks }

        if album.id.hasPrefix("itunes_") {
            let ytCands = await searchAlbums(query: "\(album.title) \(album.artist)")
            let titleKey = MusicMetadataEngine.shared.normalizeMatchKey(album.title)
            var matchingYt: [VideoItem] = []
            if let mpreb = ytCands.first(where: { $0.id.hasPrefix("MPREb_") && MusicMetadataEngine.shared.normalizeMatchKey($0.title) == titleKey }),
               let rel = await YouTubeSyncEngine.shared.fetchAlbumRelease(browseId: mpreb.id) {
                matchingYt = rel.tracks
            }
            if let full = await MusicMetadataEngine.shared.fetchReleaseByCollectionId(album.id, existingTracks: matchingYt),
               !full.tracks.isEmpty {
                return full.tracks
            }
            if !matchingYt.isEmpty { return matchingYt }
        }

        if album.id.hasPrefix("MPREb_") || album.id.hasPrefix("OLAK5uy_") {
            if let release = await YouTubeSyncEngine.shared.fetchAlbumRelease(browseId: album.id),
               !release.tracks.isEmpty {
                return release.tracks
            }
        }
        if album.id.hasPrefix("OLAK5uy_") || album.id.hasPrefix("MPREb_") || album.id.hasPrefix("PL") || album.id.hasPrefix("VL") {
            let plTracks = await YouTubeSyncEngine.shared.fetchPlaylistVideos(playlistId: album.id)
            if !plTracks.isEmpty {
                let enriched = plTracks.map { track in
                    var t = track
                    t.album = album.title
                    if t.artist.isEmpty || t.artist == "YouTube Music" {
                        t.artist = album.artist
                    }
                    return t
                }
                let resolvedCover = AlbumArtworkResolver.shared.resolveArtwork(
                    albumId: album.id,
                    title: album.title,
                    artist: album.artist,
                    primaryUrl: album.coverUrl,
                    tracks: enriched
                )
                if !resolvedCover.isEmpty {
                    AlbumArtworkResolver.shared.cacheAlbumArtwork(albumId: album.id, title: album.title, artist: album.artist, artworkUrl: resolvedCover)
                }
                return enriched
            }
        }

        // Resolve canonical MPREb_ release for curated (album_*) or history stub (user_album_*) albums
        let remoteQuery = [album.title, album.artist].filter { !$0.isEmpty }.joined(separator: " ")
        var remoteMatches = await searchAlbums(query: remoteQuery)
        if remoteMatches.isEmpty {
            remoteMatches = await searchAlbums(query: album.title)
        }
        if let canonical = remoteMatches.first(where: {
            $0.id.hasPrefix("MPREb_") &&
            ($0.title.caseInsensitiveCompare(album.title) == .orderedSame ||
             $0.title.localizedCaseInsensitiveContains(album.title) ||
             album.title.localizedCaseInsensitiveContains($0.title))
        }) ?? remoteMatches.first(where: { $0.id.hasPrefix("MPREb_") }),
           let release = await YouTubeSyncEngine.shared.fetchAlbumRelease(browseId: canonical.id),
           release.tracks.count > album.tracks.count {
            return release.tracks
        }

        if !album.tracks.isEmpty {
            return album.tracks
        }

        // Secondary fallback search
        let query = "\(album.title) \(album.artist) songs"
        let searchResults = await YouTubeSearchEngine.shared.searchVideos(query, isMusicOnly: true)
        let tracks = searchResults.map { track in
            var t = track
            t.album = album.title
            if t.artist.isEmpty || t.artist == "YouTube Music" {
                t.artist = album.artist
            }
            return t
        }
        return tracks
    }

    func toUserPlaylist(album: AlbumItem) -> UserPlaylist {
        let resolvedCover = AlbumArtworkResolver.shared.resolveArtwork(
            albumId: album.id,
            title: album.title,
            artist: album.artist,
            primaryUrl: album.coverUrl,
            tracks: album.tracks
        )
        return UserPlaylist(
            id: album.id,
            title: album.title,
            description: "\(album.releaseType.uppercased()) • \(album.artist) • \(album.year) • \(album.trackCount > 0 ? "\(album.trackCount) tracks" : "Full Album")",
            videos: album.tracks,
            isSystem: false,
            iconType: "album",
            customCoverUrl: resolvedCover.isEmpty ? album.coverUrl : resolvedCover
        )
    }

    func resolveAlbumForTrack(_ track: VideoItem) async -> AlbumItem? {
        let rawTitle = (track.originalTitle.isEmpty ? track.title : track.originalTitle)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let rawArtist = (track.originalArtist.isEmpty ? (track.artist.isEmpty ? track.channelName : track.artist) : track.originalArtist)
            .replacingOccurrences(of: #"\s*-\s*Topic$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let primaryArtist = rawArtist
            .components(separatedBy: CharacterSet(charactersIn: ",&|"))
            .first?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? rawArtist
        let rawAlbum = track.album.trimmingCharacters(in: .whitespacesAndNewlines)

        func stripNoiseTitle(_ s: String) -> String {
            var out = s
                .replacingOccurrences(of: #"\([^)]*\)"#, with: " ", options: .regularExpression)
                .replacingOccurrences(of: #"\[[^\]]*\]"#, with: " ", options: .regularExpression)
                .replacingOccurrences(of: #"\b(official\s*(music\s*)?(video|audio)|lyric(al)?\s*video|full\s*(song|video|audio)|visualizer|slowed|reverb|status|hd|4k)\b"#, with: " ", options: [.regularExpression, .caseInsensitive])
                .replacingOccurrences(of: #"\b(feat\.|ft\.).*$"#, with: " ", options: [.regularExpression, .caseInsensitive])
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if let pipeRange = out.range(of: " | ") {
                out = String(out[..<pipeRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            if let range = out.range(of: " - ") {
                let left = String(out[..<range.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
                let right = String(out[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                if right.count >= 2 && (primaryArtist.isEmpty || left.localizedCaseInsensitiveContains(primaryArtist) || rawArtist.localizedCaseInsensitiveContains(left)) {
                    out = right
                }
            }
            return out.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
        }

        let cleanTitle = {
            let stripped = stripNoiseTitle(rawTitle)
            return stripped.isEmpty ? rawTitle : stripped
        }()

        let lowerPrimary = primaryArtist.lowercased()
        let isLabelChannel = lowerPrimary.isEmpty ||
            lowerPrimary == "youtube creator" ||
            lowerPrimary == "youtube music" ||
            lowerPrimary == "various artists" ||
            lowerPrimary.contains("t-series") ||
            lowerPrimary.contains("sony music") ||
            lowerPrimary.contains("zee music") ||
            lowerPrimary.contains("speed records") ||
            lowerPrimary.contains("yrf") ||
            lowerPrimary.contains("tips") ||
            lowerPrimary.contains("saregama") ||
            lowerPrimary.contains("desi music") ||
            lowerPrimary.contains("white hill") ||
            lowerPrimary.contains("jass records") ||
            lowerPrimary.contains("geet mp3") ||
            lowerPrimary.hasSuffix("vevo") ||
            lowerPrimary.contains("records") ||
            lowerPrimary.contains("entertainment") ||
            lowerPrimary.contains("official")
        let effectiveArtistQuery = isLabelChannel ? "" : primaryArtist

        let hasNamedAlbum = !rawAlbum.isEmpty &&
            rawAlbum.caseInsensitiveCompare("Single") != .orderedSame &&
            rawAlbum.caseInsensitiveCompare("Unknown") != .orderedSame &&
            rawAlbum.caseInsensitiveCompare("Unknown Album") != .orderedSame &&
            rawAlbum.caseInsensitiveCompare("YouTube Music") != .orderedSame

        func normalizeKey(_ s: String) -> String {
            return SongTitleNormalizer.cleanPunctuation(stripNoiseTitle(s).lowercased())
                .replacingOccurrences(of: " ", with: "")
        }

        func isMultiTrackAlbum(_ alb: AlbumItem) -> Bool {
            return alb.tracks.count > 1 ||
                (alb.releaseType.caseInsensitiveCompare("Single") != .orderedSame && alb.trackCount != 1)
        }

        func artistOverlaps(_ alb: AlbumItem, _ fetchedTracks: [VideoItem]) -> Bool {
            if isLabelChannel { return true }
            let tokenSet = Set(
                [rawArtist, primaryArtist]
                    .joined(separator: " ")
                    .lowercased()
                    .components(separatedBy: CharacterSet.alphanumerics.inverted)
                    .filter { $0.count >= 2 }
            )
            if tokenSet.isEmpty { return true }
            var pool: [String] = [alb.artist]
            for ft in fetchedTracks {
                pool.append(ft.artist)
                pool.append(ft.channelName)
            }
            return pool.contains(where: { cand in
                let lower = cand.lowercased()
                return cand.localizedCaseInsensitiveContains(primaryArtist)
                    || rawArtist.localizedCaseInsensitiveContains(cand)
                    || tokenSet.contains(where: { lower.contains($0) })
            })
        }

        func albumContainsSong(_ alb: AlbumItem, _ tracks: [VideoItem], _ targetKey: String) -> Bool {
            if tracks.contains(where: { $0.id == track.id }) { return true }
            guard !targetKey.isEmpty else { return false }
            if let titleMatch = tracks.first(where: { cand in
                let ck = normalizeKey(cand.title)
                let minL = min(ck.count, targetKey.count), maxL = max(ck.count, targetKey.count)
                return ck == targetKey || (minL >= 6 && Double(minL) / Double(max(maxL, 1)) >= 0.72 && (ck.contains(targetKey) || targetKey.contains(ck)))
            }) {
                return artistOverlaps(alb, [titleMatch])
            }
            return false
        }

        let targetTitleKey = normalizeKey(cleanTitle)
        let localAlbums = getAllAlbums()
        var fallbackSingle: AlbumItem? = nil
        var offlineStubFallback: AlbumItem? = nil

        // 1. Check ONLY curated non-stub local albums first
        if let localCurated = localAlbums.first(where: { !$0.id.hasPrefix("user_album_") && $0.tracks.contains(where: { $0.id == track.id }) }) {
            let tracks = await getOrFetchAlbumTracks(album: localCurated)
            var enriched = localCurated
            enriched.tracks = tracks
            enriched.trackCount = tracks.count > 0 ? tracks.count : enriched.trackCount
            if isMultiTrackAlbum(enriched) {
                return enriched
            }
        }
        if let userStub = localAlbums.first(where: { $0.id.hasPrefix("user_album_") && $0.tracks.contains(where: { $0.id == track.id }) }) {
            offlineStubFallback = userStub
        }

        if let sMeta = await MusicMetadataEngine.shared.resolveStructuredMetadata(for: track) {
            var existingYt: [VideoItem] = []
            if track.id.count == 11 {
                var tCopy = track
                tCopy.title = sMeta.trackTitle
                tCopy.originalTitle = sMeta.trackTitle
                existingYt.append(tCopy)
            }
            if sMeta.trackCount > 1 || sMeta.releaseType.caseInsensitiveCompare("Single") != .orderedSame {
                let ytCands = await searchAlbums(query: "\(sMeta.albumTitle) \(sMeta.primaryArtist)")
                let mpreb = ytCands.first(where: {
                    $0.id.hasPrefix("MPREb_") &&
                    MusicMetadataEngine.shared.normalizeMatchKey($0.title) == MusicMetadataEngine.shared.normalizeMatchKey(sMeta.albumTitle)
                })
                var ytRelTracks: [VideoItem] = []
                if let bid = mpreb?.id, let rel = await YouTubeSyncEngine.shared.fetchAlbumRelease(browseId: bid) {
                    ytRelTracks = rel.tracks
                }
                if var full = await MusicMetadataEngine.shared.fetchReleaseByCollectionId(sMeta.collectionId, existingTracks: ytRelTracks + existingYt),
                   isMultiTrackAlbum(full) {
                    if full.coverUrl.isEmpty, let alt = mpreb?.coverUrl {
                        full.coverUrl = alt
                    }
                    full.releaseType = sMeta.releaseType
                    return full
                }
            } else if fallbackSingle == nil {
                if var singleRel = await MusicMetadataEngine.shared.fetchReleaseByCollectionId(sMeta.collectionId, existingTracks: existingYt) {
                    singleRel.releaseType = "Single"
                    fallbackSingle = singleRel
                }
            }
        }

        if track.id.count == 11, let innerTubeAlbum = await YouTubeSyncEngine.shared.resolveTrackAlbumFromInnerTube(videoId: track.id) {
            var enriched = innerTubeAlbum
            if !enriched.tracks.isEmpty && albumContainsSong(enriched, enriched.tracks, targetTitleKey) {
                enriched.trackCount = enriched.tracks.count
                if isMultiTrackAlbum(enriched) {
                    return enriched
                }
                fallbackSingle = enriched
            }
        }

        if hasNamedAlbum {
            let albumKey = normalizeKey(rawAlbum)
            let namedQuery = [rawAlbum, effectiveArtistQuery].filter { !$0.isEmpty }.joined(separator: " ")
            var remoteNamed = await searchAlbums(query: namedQuery)
            if remoteNamed.isEmpty {
                remoteNamed = await searchAlbums(query: rawAlbum)
            }
            remoteNamed.sort { ($0.releaseType.caseInsensitiveCompare("Single") == .orderedSame ? 1 : 0) < ($1.releaseType.caseInsensitiveCompare("Single") == .orderedSame ? 1 : 0) }
            if let matched = remoteNamed.first(where: {
                normalizeKey($0.title) == albumKey &&
                (isLabelChannel || $0.artist.localizedCaseInsensitiveContains(primaryArtist) || rawArtist.localizedCaseInsensitiveContains($0.artist))
            }) ?? remoteNamed.first(where: { normalizeKey($0.title) == albumKey }) {
                let tracks = await getOrFetchAlbumTracks(album: matched)
                if !tracks.isEmpty && albumContainsSong(matched, tracks, targetTitleKey) {
                    var enriched = matched
                    enriched.tracks = tracks
                    enriched.trackCount = tracks.count
                    if isMultiTrackAlbum(enriched) {
                        return enriched
                    }
                    if fallbackSingle == nil { fallbackSingle = enriched }
                }
            }

            if let localByName = localAlbums.first(where: {
                !$0.id.hasPrefix("user_album_") &&
                (normalizeKey($0.title) == albumKey ||
                 ($0.title.caseInsensitiveCompare(rawAlbum) == .orderedSame &&
                  (isLabelChannel || $0.artist.localizedCaseInsensitiveContains(primaryArtist))))
            }) {
                let tracks = await getOrFetchAlbumTracks(album: localByName)
                if tracks.isEmpty || albumContainsSong(localByName, tracks, targetTitleKey) {
                    var enriched = localByName
                    enriched.tracks = tracks
                    enriched.trackCount = tracks.count > 0 ? tracks.count : enriched.trackCount
                    return enriched
                }
            }
        }

        let query = [cleanTitle, effectiveArtistQuery].filter { !$0.isEmpty }.joined(separator: " ")
        if !query.isEmpty {
            var songAlbumIds = await YouTubeSyncEngine.shared.searchSongAlbumBrowseIds(query: query)
            if songAlbumIds.isEmpty && cleanTitle != query {
                songAlbumIds = await YouTubeSyncEngine.shared.searchSongAlbumBrowseIds(query: cleanTitle)
            }
            for bid in songAlbumIds.prefix(4) {
                if let rel = await YouTubeSyncEngine.shared.fetchAlbumRelease(browseId: bid) {
                    guard albumContainsSong(rel, rel.tracks, targetTitleKey) else { continue }
                    if isMultiTrackAlbum(rel) {
                        return rel
                    }
                    if fallbackSingle == nil { fallbackSingle = rel }
                }
            }

            var candidates = await searchAlbums(query: query)
            if candidates.isEmpty {
                candidates = await searchAlbums(query: cleanTitle)
            }
            candidates.sort { ($0.releaseType.caseInsensitiveCompare("Single") == .orderedSame ? 1 : 0) < ($1.releaseType.caseInsensitiveCompare("Single") == .orderedSame ? 1 : 0) }

            for cand in candidates.prefix(5) {
                let tracks = await getOrFetchAlbumTracks(album: cand)
                let containsTrack = !tracks.isEmpty && albumContainsSong(cand, tracks, targetTitleKey)
                let isExplicitSingle = cand.releaseType.caseInsensitiveCompare("Single") == .orderedSame &&
                    !targetTitleKey.isEmpty &&
                    normalizeKey(cand.title) == targetTitleKey &&
                    artistOverlaps(cand, tracks)

                if containsTrack || isExplicitSingle {
                    var enriched = cand
                    enriched.tracks = tracks.isEmpty ? [track] : tracks
                    enriched.trackCount = enriched.tracks.count
                    if isMultiTrackAlbum(enriched) {
                        return enriched
                    }
                    if fallbackSingle == nil { fallbackSingle = enriched }
                }
            }
        }

        return fallbackSingle ?? offlineStubFallback
    }
}
