import XCTest

/// Walks through the whole app on a simulated iPhone against a local stand-in network, saving a screenshot of each stop.
/// A step that fails is recorded and the tour carries on, so one problem doesn't hide the rest.
final class TourTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = true
        app = XCUIApplication()
        let environment = ProcessInfo.processInfo.environment
        for key in ["KIKU_SERVER", "KIKU_SEED_DIR"] { app.launchEnvironment[key] = environment[key] }
    }

    private func snap(_ name: String) {
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    private func pause(_ seconds: TimeInterval) {
        _ = app.wait(for: .unknown, timeout: seconds)
    }

    private func tap(_ element: XCUIElement, _ description: String, timeout: TimeInterval = 15) {
        if element.waitForExistence(timeout: timeout) {
            element.tap()
        } else {
            XCTFail("Not on screen: \(description)")
        }
    }

    private func button(startingWith text: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch
    }

    private func tab(_ name: String) -> XCUIElement { app.buttons["tab-\(name)"] }

    func testTour() {
        app.launch()

        // First launch
        let nameField = app.textFields["name-field"]
        XCTAssertTrue(nameField.waitForExistence(timeout: 20), "the name screen appears")
        pause(1.5)
        snap("01-name")
        nameField.tap()
        nameField.typeText("Tester")
        tap(app.buttons["Continue"], "Continue")

        // The genre question, then the library arranged by genre
        let arrange = app.alerts.buttons["Arrange"]
        XCTAssertTrue(arrange.waitForExistence(timeout: 20), "the genre question appears")
        snap("02-genre-question")
        arrange.tap()
        pause(2)
        snap("03-library-by-genre")

        // Music of the Day
        tap(app.buttons["Turn on"], "Turn on")
        addUIInterruptionMonitor(withDescription: "Location") { alert in
            let allow = alert.buttons["Allow While Using App"]
            if allow.exists {
                allow.tap()
                return true
            }
            return false
        }
        pause(8)
        app.swipeUp(velocity: .slow)
        app.swipeDown(velocity: .slow)
        pause(2)
        snap("04-music-of-the-day")

        // Playlists
        tap(tab("Playlists"), "Playlists tab")
        pause(2)
        snap("05-playlists")
        tap(button(startingWith: "New playlist"), "New playlist")
        let playlistName = app.alerts.textFields.firstMatch
        if playlistName.waitForExistence(timeout: 5) {
            playlistName.typeText("Road Trip")
            app.alerts.buttons["Create"].tap()
        }
        tap(button(startingWith: "Road Trip"), "Road Trip")
        pause(1)
        snap("06-playlist")
        tap(app.buttons["Add songs"], "Add songs")
        pause(2)
        snap("07-add-songs")
        app.swipeDown(velocity: .fast)
        pause(1)
        app.navigationBars.buttons.firstMatch.tap()
        pause(1)
        tap(button(startingWith: "Other"), "the Other genre")
        pause(1)
        snap("08-genre-page")

        // Real audio, and each way of watching it
        tap(button(startingWith: "Beat Check"), "Beat Check")
        pause(3)
        snap("09-mini-player")
        tap(app.staticTexts["Beat Check"].firstMatch, "the mini player")
        pause(3)
        snap("10-player-cover")
        tap(app.buttons["Visual"], "Visual")
        pause(2)
        snap("11-visual-ring")
        tap(app.buttons["visualizer"], "the visualizer")
        pause(2)
        snap("12-visual-bars")
        tap(app.buttons["visualizer"], "the visualizer")
        pause(2)
        snap("13-visual-waves")
        tap(app.buttons["Lyrics"], "Lyrics")
        pause(4)
        snap("14-lyrics")
        tap(app.buttons["Sound"], "Sound")
        pause(2)
        snap("15-sound")
        app.swipeDown(velocity: .fast)
        pause(1)
        tap(app.buttons["Close player"], "Close player")
        pause(1)

        // Online: one step to an account, then a search and a download
        tap(tab("Online"), "Online tab")
        pause(2)
        snap("16-sign-in")
        tap(app.buttons["Continue"], "Continue")
        let search = app.textFields["search-field"]
        XCTAssertTrue(search.waitForExistence(timeout: 15), "signing in leads to the search field")
        snap("17-signed-in")
        search.tap()
        search.typeText("weeknd\n")
        pause(8)
        snap("18-results")
        tap(app.buttons["Download"].firstMatch, "Download")
        pause(12)
        snap("19-downloaded")

        // Settings
        tap(tab("Library"), "Library tab")
        pause(2)
        app.swipeDown(velocity: .fast)
        tap(app.buttons["Settings"], "Settings")
        pause(2)
        snap("20-settings")
        tap(app.buttons["About Kiku"], "About Kiku")
        pause(2)
        snap("21-about")
        app.swipeDown(velocity: .fast)
        pause(1)
        app.swipeDown(velocity: .fast)
        pause(1)

        // Swiping a song asks before deleting
        app.swipeUp(velocity: .slow)
        pause(1)
        let row = button(startingWith: "Levitating")
        if row.waitForExistence(timeout: 5) {
            row.swipeLeft()
            pause(1)
            snap("22-swiped")
            app.buttons["Delete"].firstMatch.tap()
            pause(1)
            snap("23-delete-question")
        } else {
            XCTFail("Not on screen: Levitating")
        }
    }
}
