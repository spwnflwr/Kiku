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

    /// The keyboard can take a few seconds to come up the first time on a fresh simulator.
    private func type(_ text: String, into field: XCUIElement) {
        field.tap()
        if !app.keyboards.firstMatch.waitForExistence(timeout: 15) {
            field.tap()
            XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 15), "tapping a text box brings up the keyboard")
        }
        field.typeText(text)
        // A fresh simulator can follow the first typing with Apple's one-time "slide to type" introduction.
        let introduction = app.otherElements["UIContinuousPathIntroductionView"].buttons["Continue"]
        if introduction.waitForExistence(timeout: 2) { introduction.tap() }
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
        type("Tester", into: nameField)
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
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Allow While Using App"]
        if allow.waitForExistence(timeout: 30) { allow.tap() } // it can take a while on a freshly made simulator
        pause(7)
        snap("04-music-of-the-day")

        // Playlists
        tap(tab("Playlists"), "Playlists tab")
        pause(2)
        snap("05-playlists")
        tap(button(startingWith: "New playlist"), "New playlist")
        let playlistName = app.alerts.textFields.firstMatch
        if playlistName.waitForExistence(timeout: 5) {
            type("Road Trip", into: playlistName)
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
        let account = app.textFields["account-name"]
        type(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 24) + "taken", into: account)
        tap(app.buttons["Continue"], "Continue")
        XCTAssertTrue(app.staticTexts["That name is taken. Try another."].waitForExistence(timeout: 10), "a taken name is explained")
        snap("16b-name-taken")
        type(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 8) + "tester2026", into: account)
        tap(app.buttons["Continue"], "Continue")
        let search = app.textFields["search-field"]
        XCTAssertTrue(search.waitForExistence(timeout: 15), "signing in leads to the search field")
        snap("17-signed-in")

        // A file that claims to be music but isn't must not be kept.
        type("not really\n", into: search)
        pause(5)
        tap(app.buttons["Download"].firstMatch, "Download")
        XCTAssertTrue(app.staticTexts["That file isn't really music, so it wasn't saved."].waitForExistence(timeout: 15), "the fake song is refused")
        snap("18-fake-refused")

        // A real one goes into the library.
        tap(app.buttons["Clear search"], "Clear search")
        type("starboy\n", into: search)
        pause(5)
        snap("18b-results")
        tap(app.buttons.matching(identifier: "Download").element(boundBy: 1), "the second song's Download")

        // A dialog left open while that download finishes and the library refreshes behind it has to stay open.
        tap(tab("Playlists"), "Playlists tab")
        let back = app.navigationBars.buttons.firstMatch
        if back.waitForExistence(timeout: 2) { back.tap() }
        tap(button(startingWith: "New playlist"), "New playlist")
        let dialogField = app.alerts.textFields.firstMatch
        if dialogField.waitForExistence(timeout: 5) {
            type("Keep", into: dialogField)
            pause(12)
            XCTAssertTrue(app.alerts.textFields.firstMatch.exists, "a dialog stays open while the library updates")
            snap("18c-dialog-during-download")
            tap(app.alerts.buttons["Cancel"], "Cancel")
        } else {
            XCTFail("Not on screen: the New playlist dialog")
        }
        tap(tab("Online"), "Online tab")
        XCTAssertTrue(app.buttons["In your library"].waitForExistence(timeout: 30), "the download finishes")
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
            tap(app.alerts.buttons["Delete"], "Delete")
            pause(2)
            XCTAssertFalse(button(startingWith: "Levitating").exists, "the song is gone after deleting")
            snap("24-deleted")
        } else {
            XCTFail("Not on screen: Levitating")
        }

        // After a restart the account is still there, read back from the Keychain.
        app.terminate()
        app.launch()
        tap(tab("Online"), "Online tab", timeout: 20)
        let searchAgain = app.textFields["search-field"]
        XCTAssertTrue(searchAgain.waitForExistence(timeout: 10), "still signed in after a restart")
        type("levitating\n", into: searchAgain)
        pause(5)
        snap("25-after-restart")
    }
}
