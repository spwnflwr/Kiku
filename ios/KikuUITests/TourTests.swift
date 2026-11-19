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

        // The terms come before anything else
        let agree = app.buttons["Agree and continue"]
        XCTAssertTrue(agree.waitForExistence(timeout: 20), "the terms come first")
        pause(1.5)
        snap("00-terms")
        tap(app.buttons["Read the full terms and privacy notice"], "Read the full terms")
        pause(1.5)
        snap("00b-full-terms")
        app.swipeDown(velocity: .fast)
        pause(1)
        tap(agree, "Agree and continue")

        // First launch
        let nameField = app.textFields["name-field"]
        XCTAssertTrue(nameField.waitForExistence(timeout: 20), "the name screen appears")
        pause(1.5)
        snap("01-name")
        type("Tester", into: nameField)
        tap(app.buttons["Continue"], "Continue")

        // The genre question, on Home, where Kiku opens
        let arrange = app.alerts.buttons["Arrange"]
        XCTAssertTrue(arrange.waitForExistence(timeout: 20), "the genre question appears")
        snap("02-genre-question")
        arrange.tap()
        pause(2)
        snap("02b-home")

        // Music of the Day, on Home
        tap(app.buttons["Turn on"], "Turn on")
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Allow While Using App"]
        if allow.waitForExistence(timeout: 30) { allow.tap() } // it can take a while on a freshly made simulator
        pause(7)
        snap("04-music-of-the-day")

        // The library arranged by genre. Sorting is one dropdown beside the search.
        tap(tab("Library"), "Library tab")
        pause(2)
        snap("03-library-by-genre")
        tap(app.buttons["sort-menu"], "the sort menu")
        pause(1)
        snap("03b-sort-menu")
        tap(app.buttons["Genre"].firstMatch, "Genre, in the sort menu")
        pause(1)

        // Playlists
        tap(tab("Playlists"), "Playlists tab")
        pause(2)
        snap("05-playlists")
        tap(button(startingWith: "New playlist"), "New playlist")
        let playlistName = app.textFields["playlist-name"]
        if playlistName.waitForExistence(timeout: 5) {
            type("Road Trip", into: playlistName)
            snap("05b-new-playlist")
            app.buttons["playlist-done"].tap()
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
        tap(app.buttons["like"], "Like")
        pause(1)
        snap("10b-liked")
        tap(app.buttons["Visual"], "Visual")
        pause(2)
        snap("11-visual-vinyl")
        tap(app.buttons["visualizer"], "the visualizer")
        pause(2)
        snap("12-visual-orb")
        tap(app.buttons["visualizer"], "the visualizer")
        pause(2)
        snap("13-visual-halo")
        tap(app.buttons["Lyrics"], "Lyrics")
        pause(4)
        snap("14-lyrics")
        tap(app.buttons["Sound"], "Sound")
        pause(2)
        snap("15-sound")
        // A drag mustn't carry the sheet away (it used to, taking the sliders with it): only Done closes it.
        app.swipeDown(velocity: .fast)
        pause(1)
        XCTAssertTrue(app.buttons["Done"].exists, "a drag leaves the sound sheet where it is")
        tap(app.buttons["Done"], "Done, on the sound sheet")
        pause(1)
        tap(app.buttons["Close player"], "Close player")
        pause(1)
        let backToPlaylists = app.navigationBars.buttons.firstMatch
        if backToPlaylists.waitForExistence(timeout: 2) { backToPlaylists.tap() }
        pause(1)
        snap("15b-liked-songs")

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

        // The best copy's owner refuses, so Kiku moves on to someone else's by itself.
        tap(app.buttons["Clear search"], "Clear search")
        type("starboy\n", into: search)
        pause(5)
        snap("18b-results")
        tap(app.buttons.matching(identifier: "Download").firstMatch, "Starboy's Download")

        // A dialog left open while that download finishes and the library refreshes behind it has to stay open.
        tap(tab("Playlists"), "Playlists tab")
        let back = app.navigationBars.buttons.firstMatch
        if back.waitForExistence(timeout: 2) { back.tap() }
        tap(button(startingWith: "New playlist"), "New playlist")
        let dialogField = app.textFields["playlist-name"]
        if dialogField.waitForExistence(timeout: 5) {
            type("Keep", into: dialogField)
            pause(12)
            XCTAssertTrue(app.textFields["playlist-name"].exists, "a dialog stays open while the library updates")
            snap("18c-dialog-during-download")
            tap(app.buttons["Cancel"], "Cancel")
        } else {
            XCTFail("Not on screen: the New playlist dialog")
        }
        tap(tab("Online"), "Online tab")
        XCTAssertTrue(app.buttons["In your library"].waitForExistence(timeout: 30), "the download finishes")
        snap("19-downloaded")
        tap(app.buttons["Downloads"], "Downloads")
        pause(2)
        snap("19a-downloads-list")
        tap(app.buttons["Done"], "Done, on the downloads list")
        pause(1)

        // A fake that passes a first look is caught by actually decoding it, and someone else's real copy comes instead.
        tap(app.buttons["Clear search"], "Clear search")
        type("die for you\n", into: search)
        pause(5)
        tap(app.buttons.matching(identifier: "Download").firstMatch, "Die For You's Download")
        XCTAssertTrue(app.buttons["In your library"].waitForExistence(timeout: 40), "a fake copy is swapped for a real one")
        snap("19b-fake-swapped")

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

        // Sharing is explained first. Then strangers on the stand-in network browse, attack and download, and it logs the verdicts.
        // The switch itself, at the row's right end: tapping a SwiftUI toggle's words doesn't flip it.
        let shareToggle = app.switches["share-toggle"]
        if shareToggle.waitForExistence(timeout: 5) {
            shareToggle.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap()
        } else {
            XCTFail("Not on screen: Share my downloads")
        }
        XCTAssertTrue(app.buttons["confirm-share"].waitForExistence(timeout: 5), "turning sharing on explains it first")
        snap("21b-share-question")
        tap(app.buttons["confirm-share"], "Share")
        pause(30)
        snap("21c-sharing")
        tap(app.buttons["Terms and privacy"], "Terms and privacy")
        pause(1.5)
        snap("21d-terms")
        app.swipeDown(velocity: .fast)
        pause(1)
        app.swipeDown(velocity: .fast)
        pause(1)

        // Deleting a song goes through its menu and asks first; a swipe on its row no longer offers to.
        app.swipeUp(velocity: .slow)
        pause(1)
        let more = app.buttons["More options for Levitating"]
        if more.waitForExistence(timeout: 5) {
            more.tap()
            pause(1)
            snap("22-song-menu")
            tap(app.buttons["Delete from device"], "Delete from device")
            pause(1)
            snap("23-delete-question")
            tap(app.buttons["confirm-delete"], "Delete")
            pause(2)
            XCTAssertFalse(button(startingWith: "Levitating").exists, "the song is gone after deleting")
            snap("24-deleted")
        } else {
            XCTFail("Not on screen: Levitating")
        }

        // A swipe sideways turns the page, from Library to Playlists
        app.swipeLeft()
        pause(1.5)
        let newPlaylist = button(startingWith: "New playlist")
        XCTAssertTrue(newPlaylist.waitForExistence(timeout: 5) && newPlaylist.isHittable, "a swipe left turns from Library to Playlists")
        snap("24b-swiped-to-playlists")

        // After a restart the account is still there, read back from the Keychain.
        app.terminate()
        app.launch()
        tap(tab("Online"), "Online tab", timeout: 20)
        let searchAgain = app.textFields["search-field"]
        XCTAssertTrue(searchAgain.waitForExistence(timeout: 10), "still signed in after a restart")
        type("nobody levitating\n", into: searchAgain)
        XCTAssertTrue(app.staticTexts["Levitating"].waitForExistence(timeout: 35), "a second try with fewer words finds it")
        snap("25-after-restart")
    }
}
