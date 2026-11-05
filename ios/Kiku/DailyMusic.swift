import CoreLocation
import Observation
import SwiftUI

// MARK: - Choosing the song

/// The weather, the genres that suit it, and the colours of its card.
enum Weather: String, Codable {
    case clear, cloudy, rain, storm, snow

    var label: String {
        switch self {
        case .clear: return "Clear"
        case .cloudy: return "Cloudy"
        case .rain: return "Rainy"
        case .storm: return "Stormy"
        case .snow: return "Snowy"
        }
    }

    var moods: Set<String> {
        switch self {
        case .clear: return ["Pop", "Dance", "Electronic", "K-Pop", "Latin", "Reggae"]
        case .cloudy: return ["Alternative", "Singer/Songwriter", "Indie Pop", "Pop"]
        case .rain: return ["R&B/Soul", "Singer/Songwriter", "Jazz", "Alternative", "Instrumental"]
        case .storm: return ["Rock", "Hard Rock", "Metal", "Hip-Hop/Rap", "Alternative"]
        case .snow: return ["Christmas", "Holiday", "Classical", "Jazz", "Singer/Songwriter"]
        }
    }

    var colors: [Color] {
        switch self {
        case .clear: return [Color(hex: 0x2E6BE6), Color(hex: 0x123066)]
        case .cloudy: return [Color(hex: 0x4A5A78), Color(hex: 0x1E2636)]
        case .rain: return [Color(hex: 0x2C3E5C), Color(hex: 0x111A2B)]
        case .storm: return [Color(hex: 0x3A2C5C), Color(hex: 0x120E24)]
        case .snow: return [Color(hex: 0x5B7FA6), Color(hex: 0x1E2F45)]
        }
    }
}

/// Open-Meteo reports weather as a WMO code.
func weatherFromCode(_ code: Int) -> Weather {
    switch code {
    case 0, 1: return .clear
    case 51...67, 80...82: return .rain
    case 71...77, 85, 86: return .snow
    case 95...99: return .storm
    default: return .cloudy
    }
}

struct ChartSong: Equatable {
    let title: String
    let artist: String
    let artURL: String
    let genre: String
}

/// Prefers songs whose genre suits the weather. The day number keeps the pick the same all day and different tomorrow.
func pickForToday(_ chart: [ChartSong], weather: Weather?, day: Int) -> ChartSong? {
    if chart.isEmpty { return nil }
    let suited = chart.filter { song in weather?.moods.contains(song.genre) == true }
    let fitting = suited.isEmpty ? chart : suited
    return fitting[day % fitting.count]
}

struct DailyPick: Codable {
    let day: Int
    let weather: Weather?
    let isDay: Bool
    let temperature: Int?
    let country: String
    let title: String
    let artist: String
    let artURL: String
}

private func today() -> Int {
    Calendar.current.ordinality(of: .day, in: .era, for: Date()) ?? 0
}

// MARK: - Fetching it

/// Music of the Day: today's weather (Open-Meteo, free and with no key to leak) plus what's popular in the person's
/// country (Apple's public chart). It's opt-in, runs once a day, and never stores the location. Only coordinates rounded
/// to about 10 km ever leave the phone.
@Observable final class DailyMusic {
    static let shared = DailyMusic()

    private(set) var turnedOn = false
    private(set) var hidden = false
    private(set) var pick: DailyPick?
    private(set) var failed = false

    private let location = OneShotLocation()

    private init() {
        let defaults = UserDefaults.standard
        turnedOn = defaults.bool(forKey: "daily_on")
        hidden = defaults.bool(forKey: "daily_hidden")
        if let data = defaults.data(forKey: "daily_pick"), let saved = try? JSONDecoder().decode(DailyPick.self, from: data), saved.day == today() {
            pick = saved
        }
    }

    func turnOn() {
        turnedOn = true
        hidden = false
        UserDefaults.standard.set(true, forKey: "daily_on")
        UserDefaults.standard.set(false, forKey: "daily_hidden")
    }

    func hide() {
        hidden = true
        turnedOn = false
        pick = nil
        UserDefaults.standard.set(false, forKey: "daily_on")
        UserDefaults.standard.set(true, forKey: "daily_hidden")
        UserDefaults.standard.removeObject(forKey: "daily_pick")
    }

    func retry() {
        failed = false
    }

    /// The day changed while Kiku stayed open, so yesterday's song makes way for a new one.
    func dropIfOld() {
        if let pick, pick.day != today() { self.pick = nil }
    }

    @MainActor func refresh() async {
        failed = false
        let coordinates = await location.approximate()
        let result = await fetch(coordinates)
        pick = result
        failed = result == nil
        if let result, let data = try? JSONEncoder().encode(result) {
            UserDefaults.standard.set(data, forKey: "daily_pick")
        }
    }

    private func fetch(_ coordinates: (latitude: Double, longitude: Double)?) async -> DailyPick? {
        var code = countryCode()
        var current: [String: Any]?
        var place = coordinates
        if place == nil { place = await timeZoneCity(country: code) }
        if let place {
            let address = "https://api.open-meteo.com/v1/forecast?latitude=\(place.latitude)&longitude=\(place.longitude)&current=temperature_2m,weather_code,is_day"
            if let body = try? await httpGet(address), let json = jsonObject(body) { current = json["current"] as? [String: Any] }
        }
        // An unsupported country gets an error instead of a chart, so fall back to the US one.
        var chart = await chartFor(code)
        if chart == nil {
            code = "us"
            chart = await chartFor(code)
        }
        guard let chart else { return nil }
        let weather = (current?["weather_code"] as? Int).map(weatherFromCode)
        let day = today()
        guard let song = pickForToday(chart, weather: weather, day: day) else { return nil }
        return DailyPick(
            day: day,
            weather: weather,
            isDay: (current?["is_day"] as? Int ?? 1) != 0,
            temperature: (current?["temperature_2m"] as? Double).map { Int($0.rounded()) },
            country: Locale.current.localizedString(forRegionCode: code.uppercased()) ?? code.uppercased(),
            title: song.title,
            artist: song.artist,
            artURL: song.artURL
        )
    }

    private func jsonObject(_ body: String) -> [String: Any]? {
        guard let data = body.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private func chartFor(_ country: String) async -> [ChartSong]? {
        guard let body = try? await httpGet("https://itunes.apple.com/\(country)/rss/topsongs/limit=25/json"),
              let json = jsonObject(body),
              let feed = json["feed"] as? [String: Any],
              let entries = feed["entry"] as? [[String: Any]] else { return nil }
        func label(_ item: Any?) -> String? { (item as? [String: Any])?["label"] as? String }
        let songs = entries.compactMap { entry -> ChartSong? in
            guard let title = label(entry["im:name"]), let artist = label(entry["im:artist"]) else { return nil }
            let art = label((entry["im:image"] as? [Any])?.last) ?? ""
            let category = (entry["category"] as? [String: Any])?["attributes"] as? [String: Any]
            return ChartSong(title: title, artist: artist, artURL: art.replacingOccurrences(of: "170x170", with: "300x300"), genre: category?["label"] as? String ?? "")
        }
        return songs.isEmpty ? nil : songs
    }

    private func countryCode() -> String {
        let region = Locale.current.region?.identifier.lowercased() ?? ""
        return region.count == 2 && region.allSatisfy(\.isLetter) ? region : "us"
    }

    /// With no location to go on (refused, or no fix), the main city of the phone's time zone is close enough for the weather.
    private func timeZoneCity(country: String) async -> (latitude: Double, longitude: Double)? {
        let zone = TimeZone.current.identifier
        if !zone.contains("/") || zone.hasPrefix("Etc/") { return nil }
        let city = encoded(zone.afterLast("/").replacingOccurrences(of: "_", with: " "))
        guard let body = try? await httpGet("https://geocoding-api.open-meteo.com/v1/search?name=\(city)&count=5"),
              let places = jsonObject(body)?["results"] as? [[String: Any]],
              let place = places.first(where: { ($0["country_code"] as? String)?.lowercased() == country }),
              let latitude = place["latitude"] as? Double, let longitude = place["longitude"] as? Double else { return nil }
        return (latitude, longitude)
    }
}

/// One rough location, rounded to about 10 km: enough for the weather, not enough to say where someone is.
private final class OneShotLocation: NSObject, CLLocationManagerDelegate {
    private var manager: CLLocationManager? // kept after finishing: letting go of it can take Apple's question off the screen
    private var waiting: CheckedContinuation<(latitude: Double, longitude: Double)?, Never>?
    private var timeout: DispatchWorkItem?

    @MainActor func approximate() async -> (latitude: Double, longitude: Double)? {
        await withCheckedContinuation { continuation in
            waiting = continuation
            let manager = CLLocationManager()
            manager.delegate = self
            manager.desiredAccuracy = kCLLocationAccuracyKilometer
            self.manager = manager
            ask(manager)
        }
    }

    private func ask(_ manager: CLLocationManager) {
        switch manager.authorizationStatus {
        case .notDetermined:
            manager.requestWhenInUseAuthorization()
            giveUp(after: 90) // the person's time to read the question, which shouldn't be rushed
        case .authorizedWhenInUse, .authorizedAlways:
            manager.requestLocation()
            giveUp(after: 8)
        default:
            finish(nil)
        }
    }

    private func giveUp(after seconds: Double) {
        timeout?.cancel()
        let work = DispatchWorkItem { [weak self] in self?.finish(nil) }
        timeout = work
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if waiting != nil && manager.authorizationStatus != .notDetermined { ask(manager) }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        finish(locations.last)
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        finish(nil)
    }

    private func finish(_ location: CLLocation?) {
        guard let continuation = waiting else { return }
        waiting = nil
        timeout?.cancel()
        continuation.resume(returning: location.map {
            (($0.coordinate.latitude * 10).rounded() / 10, ($0.coordinate.longitude * 10).rounded() / 10)
        })
    }
}

// MARK: - The card

struct DailyCard: View {
    let songs: [Song]
    let onPlay: (Song) -> Void
    @Environment(\.scenePhase) private var scenePhase

    private var daily: DailyMusic { .shared }

    private enum CardState {
        case invite, pick, failed, loading
    }

    private var state: CardState {
        if !daily.turnedOn { return .invite }
        if daily.pick != nil { return .pick }
        return daily.failed ? .failed : .loading
    }

    var body: some View {
        if !daily.hidden {
            card
                .task(id: "\(daily.turnedOn)|\(daily.pick == nil)|\(daily.failed)") {
                    if daily.turnedOn && daily.pick == nil && !daily.failed { await daily.refresh() }
                }
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active { daily.dropIfOld() }
                }
        }
    }

    private var card: some View {
        let shape = RoundedRectangle(cornerRadius: 24, style: .continuous)
        return VStack(alignment: .leading, spacing: 8) {
            Text("MUSIC OF THE DAY")
                .font(.system(size: 11, weight: .bold))
                .tracking(1.4)
                .foregroundStyle(Color.white.opacity(0.85))
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            ZStack {
                LinearGradient(colors: daily.pick?.weather?.colors ?? [.kikuDefaultArt, Color(hex: 0x17161C)], startPoint: .topLeading, endPoint: .bottomTrailing)
                if let pick = daily.pick { WeatherScene(weather: pick.weather, isDay: pick.isDay) }
            }
        }
        .clipShape(shape)
        .overlay(shape.strokeBorder(glassRim, lineWidth: 1))
        .animation(.easeInOut(duration: 0.35), value: state)
    }

    @ViewBuilder private var content: some View {
        switch state {
        case .invite:
            Text("A song for today's weather, from what's popular in your country.")
                .font(.system(size: 15, weight: .medium))
            Text("Uses your approximate location, rounded to about 10 km and never saved.")
                .font(.system(size: 12))
                .foregroundStyle(Color.white.opacity(0.7))
            HStack(spacing: 10) {
                PillButton(label: "Turn on", icon: "sun.max.fill", background: .white, foreground: .black) { daily.turnOn() }
                    .frame(width: 140)
                Button("Not now") { daily.hide() }
                    .buttonStyle(.plain)
                    .foregroundStyle(Color.white.opacity(0.8))
                    .padding(.horizontal, 8)
            }
            .padding(.top, 2)
        case .loading:
            Text("Checking today's weather…")
                .font(.system(size: 15))
                .foregroundStyle(Color.white.opacity(0.8))
        case .failed:
            Text("Couldn't get today's music.")
                .font(.system(size: 15))
                .foregroundStyle(Color.white.opacity(0.8))
            PillButton(label: "Try again", icon: "arrow.clockwise", background: Color.white.opacity(0.18), foreground: .white) { daily.retry() }
                .frame(width: 150)
        case .pick:
            if let pick = daily.pick { PickRow(pick: pick, songs: songs, onPlay: onPlay) }
        }
    }
}

private struct PickRow: View {
    let pick: DailyPick
    let songs: [Song]
    let onPlay: (Song) -> Void

    var body: some View {
        let owned = songs.first { normalized($0.title) == normalized(pick.title) && normalized($0.artist) == normalized(pick.artist) }
        let forecast = [pick.weather?.label, pick.temperature.map { "\($0)°" }].compactMap { $0 }.joined(separator: "  ·  ")
        if !forecast.isEmpty {
            Text(forecast)
                .font(.system(size: 13, weight: .semibold))
                .lineLimit(1)
                .padding(.bottom, 2)
        }
        HStack(spacing: 12) {
            AsyncImage(url: URL(string: pick.artURL)) { image in
                image.resizable().scaledToFill()
            } placeholder: {
                ZStack {
                    Color.white.opacity(0.12)
                    Image(systemName: "music.note").foregroundStyle(Color.white.opacity(0.5))
                }
            }
            .frame(width: 64, height: 64)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            VStack(alignment: .leading, spacing: 1) {
                Text(pick.title).font(.system(size: 17, weight: .bold)).lineLimit(1)
                Text(pick.artist).font(.system(size: 14)).foregroundStyle(Color.white.opacity(0.8)).lineLimit(1)
                Text("Popular in \(pick.country)").font(.system(size: 12)).foregroundStyle(Color.white.opacity(0.65)).lineLimit(1)
            }
        }
        .padding(.bottom, 4)
        if let owned {
            PillButton(label: "Play", icon: "play.fill", background: .white, foreground: .black) { onPlay(owned) }
        } else {
            PillButton(label: "Find online", icon: "globe", background: .white, foreground: .black) {
                AppUI.shared.findOnline("\(pick.artist) \(pick.title)")
            }
        }
    }
}

// MARK: - The animated sky behind it

/// A gentle 20 frames a second: this sits on the home screen and shouldn't work the phone hard.
private struct WeatherScene: View {
    let weather: Weather?
    let isDay: Bool
    @Environment(\.pageVisible) private var visible
    @State private var started = Date()

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 20, paused: !visible)) { timeline in
            Canvas { context, size in
                let t = timeline.date.timeIntervalSince(started)
                switch weather {
                case .clear:
                    if isDay { drawSun(&context, size, t) } else { drawStars(&context, size, t) }
                case .cloudy:
                    drawClouds(&context, size, t, alpha: 0.2)
                case .rain:
                    drawClouds(&context, size, t, alpha: 0.14)
                    drawRain(&context, size, t, drops: 36, speed: 1)
                case .storm:
                    drawClouds(&context, size, t, alpha: 0.1)
                    drawRain(&context, size, t, drops: 60, speed: 1.5)
                    // A flash every few seconds.
                    let flash = t.truncatingRemainder(dividingBy: 5)
                    if flash < 0.12 {
                        context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Color.white.opacity(0.2 * (1 - flash / 0.12))))
                    }
                case .snow:
                    drawClouds(&context, size, t, alpha: 0.12)
                    drawSnow(&context, size, t)
                case nil:
                    break
                }
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func drawSun(_ context: inout GraphicsContext, _ size: CGSize, _ t: Double) {
        let hub = CGPoint(x: size.width * 0.86, y: size.height * 0.14)
        let radius = min(size.width, size.height) * 0.15
        let glow = radius * 3.4
        context.fill(
            Path(ellipseIn: CGRect(x: hub.x - glow, y: hub.y - glow, width: glow * 2, height: glow * 2)),
            with: .radialGradient(Gradient(colors: [Color(hex: 0xFFD54F, alpha: 0.4), .clear]), center: hub, startRadius: 0, endRadius: glow)
        )
        context.fill(Path(ellipseIn: CGRect(x: hub.x - radius, y: hub.y - radius, width: radius * 2, height: radius * 2)), with: .color(Color(hex: 0xFFD54F)))
        for ray in 0..<12 {
            let angle = Double(ray) * Double.pi / 6 + t * 0.25
            let dx = CGFloat(cos(angle)), dy = CGFloat(sin(angle))
            var line = Path()
            line.move(to: CGPoint(x: hub.x + dx * radius * 1.3, y: hub.y + dy * radius * 1.3))
            line.addLine(to: CGPoint(x: hub.x + dx * radius * 1.8, y: hub.y + dy * radius * 1.8))
            context.stroke(line, with: .color(Color(hex: 0xFFD54F, alpha: 0.67)), style: StrokeStyle(lineWidth: 3, lineCap: .round))
        }
    }

    private func drawStars(_ context: inout GraphicsContext, _ size: CGSize, _ t: Double) {
        for star in 0..<26 {
            let x = (Double(star) * 137.5).truncatingRemainder(dividingBy: 100) / 100
            let y = (Double(star) * 61.8).truncatingRemainder(dividingBy: 100) / 100
            let twinkle = 0.35 + 0.65 * ((sin(t * 1.4 + Double(star)) + 1) / 2)
            let center = CGPoint(x: size.width * x, y: size.height * y * 0.7)
            context.fill(Path(ellipseIn: CGRect(x: center.x - 1.4, y: center.y - 1.4, width: 2.8, height: 2.8)), with: .color(Color.white.opacity(0.7 * twinkle)))
        }
    }

    private func drawClouds(_ context: inout GraphicsContext, _ size: CGSize, _ t: Double, alpha: Double) {
        let side = min(size.width, size.height)
        let color = Color.white.opacity(alpha)
        for cloud in 0..<3 {
            let span = size.width * 1.4
            let moved = (t * (9 + Double(cloud) * 5) + Double(cloud) * Double(span) / 3).truncatingRemainder(dividingBy: Double(span))
            let x = CGFloat(moved) - size.width * 0.2
            let y = size.height * (0.1 + CGFloat(cloud) * 0.12)
            let puff = side * (0.15 - CGFloat(cloud) * 0.02)
            for (dx, dy, scale) in [(CGFloat(0), CGFloat(0), CGFloat(1)), (1.1, 0.15, 0.8), (-1.0, 0.2, 0.7)] {
                let radius = puff * scale
                context.fill(Path(ellipseIn: CGRect(x: x + puff * dx - radius, y: y + puff * dy - radius, width: radius * 2, height: radius * 2)), with: .color(color))
            }
        }
    }

    private func drawRain(_ context: inout GraphicsContext, _ size: CGSize, _ t: Double, drops: Int, speed: Double) {
        for drop in 0..<drops {
            let x = (Double(drop) * 73.1).truncatingRemainder(dividingBy: 100) / 100 * Double(size.width)
            let fall = (t * speed * (0.55 + Double(drop % 5) * 0.08) + Double(drop) * 0.37).truncatingRemainder(dividingBy: 1)
            let y = fall * Double(size.height)
            var line = Path()
            line.move(to: CGPoint(x: x, y: y))
            line.addLine(to: CGPoint(x: x - 2, y: y + 10))
            context.stroke(line, with: .color(Color.white.opacity(0.28)), style: StrokeStyle(lineWidth: 1.2, lineCap: .round))
        }
    }

    private func drawSnow(_ context: inout GraphicsContext, _ size: CGSize, _ t: Double) {
        for flake in 0..<30 {
            let fall = (t * (0.08 + Double(flake % 4) * 0.02) + Double(flake) * 0.41).truncatingRemainder(dividingBy: 1)
            let x = (Double(flake) * 59.3).truncatingRemainder(dividingBy: 100) / 100 * Double(size.width) + sin(t + Double(flake)) * 6
            let radius = 1.2 + Double(flake % 3)
            context.fill(
                Path(ellipseIn: CGRect(x: x - radius, y: fall * Double(size.height) - radius, width: radius * 2, height: radius * 2)),
                with: .color(Color.white.opacity(0.6))
            )
        }
    }
}
