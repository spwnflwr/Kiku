import CryptoKit
import Darwin
import Foundation
import Observation

/*
 * The Online tab: a client for the Soulseek peer-to-peer network, written from the community protocol documentation at
 * https://nicotine-plus.org/doc/SLSKPROTOCOL.html
 *
 * It is outbound only. There is no listening socket, so nothing on the internet can open a connection to the phone;
 * peers reach us by asking the server to tell us to dial them, the same path every firewalled client uses.
 * It only downloads: nothing on the phone is ever shared.
 */

// The documentation reserves major version 177 for new clients; never reuse another client's numbers.
private let clientMajor = 177
private let clientMinor = 19273

private let maxServerMessage = 16 << 20
private let maxPeerMessage = 4 << 20
private let maxResults = 400

private let codeLogin = 1
private let codeSetPort = 2
private let codePeerAddress = 3
private let codeConnectToPeer = 18
private let codeFileSearch = 26
private let codeSetStatus = 28
private let codePing = 32
private let codeSharedCounts = 35
private let codeRelogged = 41
private let codeHaveNoParent = 71
private let codeAcceptChildren = 100
private let codeExcludedPhrases = 160
private let codeCantConnect = 1001

private let peerSearchResponse = 9
private let peerTransferRequest = 40
private let peerTransferResponse = 41
private let peerQueueUpload = 43
private let peerQueuePlace = 44
private let peerUploadFailed = 46
private let peerUploadDenied = 50
private let peerQueuePlaceRequest = 51

private func message(_ code: Int, _ body: (Out) -> Void = { _ in }) -> [UInt8] {
    let payload = Out().u32(code)
    body(payload)
    return Out().u32(payload.bytes.count).bytes + payload.bytes
}

private func pierceFirewall(_ token: Int) -> [UInt8] { Out().u32(5).u8(0).u32(token).bytes }

private func peerInit(_ user: String) -> [UInt8] {
    let payload = Out().u8(1).str(user).str("P").u32(0).bytes
    return Out().u32(payload.count).bytes + payload
}

private func md5(_ text: String) -> String {
    Insecure.MD5.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
}

// MARK: - Sockets

enum SocketError: Error {
    case failed
}

/// A plain blocking TCP socket, for code that reads one thing after another on its own thread.
final class BlockingSocket {
    private let lock = NSLock()
    private let descriptor: Int32
    private var closed = false

    private init(descriptor: Int32) { self.descriptor = descriptor }

    deinit { close() }

    /// Going through getaddrinfo even for raw addresses is what makes IPv4 peers reachable on IPv6-only mobile networks.
    static func open(host: String, port: Int, timeoutSeconds: Int32) throws -> BlockingSocket {
        var hints = addrinfo()
        hints.ai_family = AF_UNSPEC
        hints.ai_socktype = SOCK_STREAM
        var list: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, String(port), &hints, &list) == 0 else { throw SocketError.failed }
        defer { freeaddrinfo(list) }
        var entry = list
        while let address = entry {
            let descriptor = socket(address.pointee.ai_family, address.pointee.ai_socktype, address.pointee.ai_protocol)
            if descriptor >= 0 {
                if connect(descriptor, address.pointee, timeoutSeconds) {
                    var on: Int32 = 1
                    let size = socklen_t(MemoryLayout<Int32>.size)
                    // Without this, writing to a peer that hung up would kill the whole app.
                    setsockopt(descriptor, SOL_SOCKET, SO_NOSIGPIPE, &on, size)
                    setsockopt(descriptor, SOL_SOCKET, SO_KEEPALIVE, &on, size)
                    return BlockingSocket(descriptor: descriptor)
                }
                Darwin.close(descriptor)
            }
            entry = address.pointee.ai_next
        }
        throw SocketError.failed
    }

    private static func connect(_ descriptor: Int32, _ address: addrinfo, _ timeoutSeconds: Int32) -> Bool {
        let flags = fcntl(descriptor, F_GETFL, 0)
        _ = fcntl(descriptor, F_SETFL, flags | O_NONBLOCK)
        var connected = Darwin.connect(descriptor, address.ai_addr, address.ai_addrlen) == 0
        if !connected && errno == EINPROGRESS {
            var waiting = pollfd(fd: descriptor, events: Int16(POLLOUT), revents: 0)
            if poll(&waiting, 1, timeoutSeconds * 1000) == 1 {
                var problem: Int32 = 0
                var size = socklen_t(MemoryLayout<Int32>.size)
                connected = getsockopt(descriptor, SOL_SOCKET, SO_ERROR, &problem, &size) == 0 && problem == 0
            }
        }
        _ = fcntl(descriptor, F_SETFL, flags)
        return connected
    }

    func setTimeout(seconds: Int) {
        var limit = timeval(tv_sec: seconds, tv_usec: 0)
        setsockopt(descriptor, SOL_SOCKET, SO_RCVTIMEO, &limit, socklen_t(MemoryLayout<timeval>.size))
        setsockopt(descriptor, SOL_SOCKET, SO_SNDTIMEO, &limit, socklen_t(MemoryLayout<timeval>.size))
    }

    func write(_ bytes: [UInt8]) throws {
        try bytes.withUnsafeBytes { buffer in
            var sent = 0
            while sent < buffer.count {
                let count = Darwin.send(descriptor, buffer.baseAddress! + sent, buffer.count - sent, 0)
                if count > 0 {
                    sent += count
                } else if errno != EINTR {
                    throw SocketError.failed
                }
            }
        }
    }

    /// Reads whatever has arrived, up to `limit` bytes. Throws when the connection ends.
    func readSome(into buffer: UnsafeMutableRawPointer, limit: Int) throws -> Int {
        while true {
            let count = Darwin.recv(descriptor, buffer, limit, 0)
            if count > 0 { return count }
            if count == 0 || errno != EINTR { throw SocketError.failed }
        }
    }

    func read(_ size: Int) throws -> [UInt8] {
        var out = [UInt8](repeating: 0, count: size)
        try out.withUnsafeMutableBytes { buffer in
            var got = 0
            while got < size { got += try readSome(into: buffer.baseAddress! + got, limit: size - got) }
        }
        return out
    }

    func readU32() throws -> Int {
        let bytes = try read(4)
        return Int(bytes[0]) | Int(bytes[1]) << 8 | Int(bytes[2]) << 16 | Int(bytes[3]) << 24
    }

    func discard(_ size: Int) throws {
        var left = size
        var chunk = [UInt8](repeating: 0, count: min(size, 64 * 1024))
        try chunk.withUnsafeMutableBytes { buffer in
            while left > 0 { left -= try readSome(into: buffer.baseAddress!, limit: min(left, buffer.count)) }
        }
    }

    /// Also wakes any thread blocked reading from it.
    func close() {
        lock.lock()
        defer { lock.unlock() }
        if closed { return }
        closed = true
        shutdown(descriptor, SHUT_RDWR)
        Darwin.close(descriptor)
    }
}

// MARK: - Downloads

enum Stage {
    case connecting, queued, downloading, done, failed
}

/// One download. The worker threads go through the lock; the screen reads the observed copies, which only change on the main thread.
@Observable final class Download: Identifiable {
    let result: SearchResult
    private(set) var stage = Stage.connecting
    private(set) var note: String?
    private(set) var received: Int64 = 0
    private(set) var total: Int64

    private let lock = NSLock()
    @ObservationIgnored private var workerStage = Stage.connecting
    @ObservationIgnored private var workerTotal: Int64
    @ObservationIgnored private var workerCancelled = false

    var id: String { result.key }

    init(result: SearchResult) {
        self.result = result
        total = result.size
        workerTotal = result.size
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }

    var active: Bool { locked { !workerCancelled && workerStage != .done && workerStage != .failed } }
    var cancelled: Bool { locked { workerCancelled } }
    var isConnecting: Bool { locked { workerStage == .connecting } }
    var size: Int64 { locked { workerTotal } }

    func cancel() { locked { workerCancelled = true } }

    func move(to stage: Stage, note: String? = nil) {
        locked { workerStage = stage }
        DispatchQueue.main.async {
            self.stage = stage
            self.note = note
        }
    }

    func say(_ note: String) {
        DispatchQueue.main.async { self.note = note }
    }

    func fail(_ reason: String) {
        if locked({ workerStage == .done }) { return }
        move(to: .failed, note: reason)
    }

    func setTotal(_ size: Int64) {
        locked { workerTotal = size }
        DispatchQueue.main.async { self.total = size }
    }

    func progress(_ count: Int64) {
        DispatchQueue.main.async { self.received = count }
    }
}

enum NetLink {
    case offline, connecting, online, rejected, unreachable, signedInElsewhere
}

// MARK: - Client

@Observable final class Soulseek {
    static let shared = Soulseek()

    private(set) var account: String?
    private(set) var link = NetLink.offline
    private(set) var loginError: String?
    private(set) var searching = false
    private(set) var lastQuery = ""
    private(set) var results = [SearchResult]()
    private(set) var downloads = [Download]()

    private final class AddressWaiter {
        let signal = DispatchSemaphore(value: 0)
        var address: (host: String, port: Int)?
    }

    @ObservationIgnored private var endpoints: [(host: String, port: Int)] = [("server.slsknet.org", 2242), ("server.slsknet.org", 2416)]
    @ObservationIgnored private var allowPrivatePeers = false
    private let loginLock = NSLock()

    // Everything below is shared between worker threads, and guarded by this lock.
    private let state = NSLock()
    @ObservationIgnored private var server: BlockingSocket?
    @ObservationIgnored private var myName = ""
    @ObservationIgnored private var lastUsed = Date()
    @ObservationIgnored private var excludedPhrases = [String]()
    @ObservationIgnored private var addressWaiters = [String: AddressWaiter]()
    @ObservationIgnored private var transfers = [Int: Download]()
    @ObservationIgnored private var incoming = [String: SearchResult]()
    @ObservationIgnored private var incomingChanged = false
    @ObservationIgnored private var searchToken = 0
    @ObservationIgnored private var searchUntil = Date.distantPast
    @ObservationIgnored private var workerDownloads = [Download]()
    @ObservationIgnored private var lastSearchAt = Date.distantPast

    /// Popular searches trigger hundreds of peers at once; past this limit the extras are simply declined.
    private let searchPeers: OperationQueue = {
        let queue = OperationQueue()
        queue.maxConcurrentOperationCount = 24
        return queue
    }()

    private init() {
        account = Secrets.load()?.user
    }

    private func locked<T>(_ body: () -> T) -> T {
        state.lock()
        defer { state.unlock() }
        return body()
    }

    private func ui(_ change: @escaping () -> Void) {
        DispatchQueue.main.async(execute: change)
    }

    private func background(_ work: @escaping () -> Void) {
        Thread.detachNewThread(work)
    }

    /// Debug builds only: "host:port" of a local test server to use instead of the real network.
    func useServer(_ hostAndPort: String) {
        let parts = hostAndPort.split(separator: ":")
        guard parts.count == 2, let port = Int(parts[1]) else { return }
        endpoints = [(String(parts[0]), port)]
        allowPrivatePeers = true
    }

    // MARK: Account and server connection

    /// With no password, Kiku makes a strong one and a free name becomes a new account: most people have no account and
    /// shouldn't have to invent a password. A person still chooses the name, because the network's rules disallow
    /// automatically created accounts. It's only kept once the server accepts it.
    func signIn(user: String, password: String?) {
        background { [self] in
            let secret = password ?? Secrets.newPassword()
            // Before signing in: a new account whose password can't be kept would be lost the moment Kiku closes.
            guard Secrets.save(user: user, password: secret) else {
                ui { self.loginError = "This phone couldn't store your account safely." }
                return
            }
            if login(user: user, password: secret, creating: password == nil) {
                ui { self.account = user }
            } else {
                Secrets.clear()
            }
        }
    }

    func signOut() {
        locked { server }?.close()
        Secrets.clear()
        account = nil
        link = .offline
        loginError = nil
        results = []
        lastQuery = ""
    }

    private func connect() -> Bool {
        if locked({ server }) != nil { return true }
        guard let saved = Secrets.load() else {
            ui { if self.account != nil { self.signOut() } } // the keychain lost it, so this login can never work again
            return false
        }
        return login(user: saved.user, password: saved.password, creating: false)
    }

    private func login(user: String, password: String, creating: Bool) -> Bool {
        loginLock.lock()
        defer { loginLock.unlock() }
        if locked({ server }) != nil { return true }
        ui {
            self.link = .connecting
            self.loginError = nil
        }
        guard let socket = openServerSocket() else {
            ui { self.link = .unreachable }
            return false
        }
        do {
            socket.setTimeout(seconds: 20)
            let checksum = md5(user + password)
            try socket.write(message(codeLogin) {
                $0.str(user)
                $0.str(password)
                $0.u32(clientMajor)
                $0.str(checksum)
                $0.u32(clientMinor)
            })
            let size = try socket.readU32() - 4
            let code = try socket.readU32()
            guard code == codeLogin, (1...maxPeerMessage).contains(size) else { throw SocketError.failed }
            let reply = In(try socket.read(size))
            if try reply.u8() != 1 {
                let reason = try reply.str()
                let detail = reply.remaining > 0 ? readable(try reply.str()) : ""
                let explanation = loginMessage(reason: reason, detail: detail, creating: creating)
                ui {
                    self.loginError = explanation
                    self.link = .rejected
                }
                socket.close()
                return false
            }
            // We never accept connections, so this advertised port stays closed and peers fall back to asking us to dial.
            try socket.write(message(codeSetPort) { $0.u32(2234) })
            try socket.write(message(codeSetStatus) { $0.u32(2) })
            try socket.write(message(codeSharedCounts) {
                $0.u32(0)
                $0.u32(0)
            })
            try socket.write(message(codeHaveNoParent) { $0.u8(1) })
            try socket.write(message(codeAcceptChildren) { $0.u8(0) })
            locked {
                myName = user
                server = socket
                lastUsed = Date()
            }
            ui { self.link = .online }
            background { [self] in readServer(socket) }
            background { [self] in keepAlive(socket) }
            return true
        } catch {
            socket.close()
            ui { self.link = .unreachable }
            return false
        }
    }

    private func loginMessage(reason: String, detail: String, creating: Bool) -> String {
        switch reason {
        case "INVALIDPASS": return creating ? "That name is taken. Try another." : "That name or password is wrong."
        case "INVALIDUSERNAME": return "That name isn't allowed. \(detail)".trimmed
        case "EMPTYPASSWORD": return "Please enter a password."
        case "SVRFULL": return "The network is full right now. Try again soon."
        default: return "The network refused the sign-in (\(reason))."
        }
    }

    private func openServerSocket() -> BlockingSocket? {
        for endpoint in endpoints {
            if let socket = try? BlockingSocket.open(host: endpoint.host, port: endpoint.port, timeoutSeconds: 10) { return socket }
        }
        return nil
    }

    private func send(_ bytes: [UInt8]) {
        guard let socket = locked({ server }) else { return } // offline: whoever is waiting on the reply times out
        do {
            try socket.write(bytes)
        } catch {
            socket.close() // wakes readServer, which cleans up
        }
    }

    private func readServer(_ socket: BlockingSocket) {
        var relogged = false
        socket.setTimeout(seconds: 5 * 60)
        do {
            while true {
                let size = try socket.readU32() - 4
                let code = try socket.readU32()
                guard (0...maxServerMessage).contains(size) else { throw SocketError.failed }
                if code == codeRelogged {
                    relogged = true
                    break
                }
                if code == codePeerAddress || code == codeConnectToPeer || code == codeExcludedPhrases {
                    try handleServer(code: code, reader: In(try socket.read(size)))
                } else {
                    try socket.discard(size)
                }
            }
        } catch {
            // dropped connection: handled below
        }
        socket.close()
        let wasCurrent = locked { () -> Bool in
            let current = server === socket
            if current { server = nil }
            for waiter in addressWaiters.values { waiter.signal.signal() }
            addressWaiters.removeAll()
            return current
        }
        if wasCurrent { ui { self.link = relogged ? .signedInElsewhere : .offline } }
        // Waiting downloads can only start if the server can tell us to dial, so stay connected for them.
        if !relogged {
            while locked({ server == nil && workerDownloads.contains { $0.active } }) {
                Thread.sleep(forTimeInterval: 30)
                _ = connect()
            }
        }
    }

    private func keepAlive(_ socket: BlockingSocket) {
        while locked({ server === socket }) {
            Thread.sleep(forTimeInterval: 60)
            let idle = locked { Date().timeIntervalSince(lastUsed) >= 10 * 60 && !workerDownloads.contains { $0.active } }
            if idle {
                socket.close() // don't sit online for no reason
                return
            }
            send(message(codePing))
        }
    }

    private func handleServer(code: Int, reader: In) throws {
        switch code {
        case codePeerAddress:
            let user = try reader.str()
            let address = try reader.u32()
            let port = try reader.u32()
            let waiter = locked { addressWaiters.removeValue(forKey: user) }
            if port != 0 && mayDial(address) { waiter?.address = (dottedQuad(address), port) }
            waiter?.signal.signal()
        case codeConnectToPeer:
            let user = try reader.str()
            let kind = try reader.str()
            let address = try reader.u32()
            let port = try reader.u32()
            let token = try reader.u32()
            onDialRequest(user: user, kind: kind, address: address, port: port, token: token)
        case codeExcludedPhrases:
            var phrases = [String]()
            for _ in 0..<(try reader.count(minItemBytes: 4)) { phrases.append(readable(try reader.str()).lowercased()) }
            locked { excludedPhrases = phrases }
        default:
            break
        }
    }

    private func octets(_ address: Int) -> (Int, Int, Int, Int) {
        (address >> 24 & 255, address >> 16 & 255, address >> 8 & 255, address & 255)
    }

    private func dottedQuad(_ address: Int) -> String {
        let (a, b, c, d) = octets(address)
        return "\(a).\(b).\(c).\(d)"
    }

    private func mayDial(_ address: Int) -> Bool {
        let (a, b, c, d) = octets(address)
        return allowPrivatePeers || isPublicAddress(a, b, c, d)
    }

    private func declineDial(token: Int, user: String) {
        send(message(codeCantConnect) {
            $0.u32(token)
            $0.raw(user)
        })
    }

    private func hasActiveDownload(_ user: String) -> Bool {
        locked { workerDownloads.contains { $0.active && $0.result.user == user } }
    }

    /// The server says a peer wants to reach us. We only dial when it's for a search or a download of ours.
    private func onDialRequest(user: String, kind: String, address: Int, port: Int, token: Int) {
        let forDownload = hasActiveDownload(user)
        let host = dottedQuad(address)
        if !mayDial(address) {
            declineDial(token: token, user: user)
        } else if kind == "F" && forDownload {
            background { [self] in receiveFile(user: user, host: host, port: port, dialToken: token) }
        } else if kind == "P" && forDownload {
            background { [self] in answerPeer(user: user, host: host, port: port, token: token) }
        } else if kind == "P" && locked({ Date() < searchUntil }) && searchPeers.operationCount < 88 {
            searchPeers.addOperation { [self] in answerPeer(user: user, host: host, port: port, token: token) }
        } else {
            declineDial(token: token, user: user)
        }
    }

    private func dial(host: String, port: Int) throws -> BlockingSocket {
        let socket = try BlockingSocket.open(host: host, port: port, timeoutSeconds: 6)
        socket.setTimeout(seconds: 20)
        return socket
    }

    private func answerPeer(user: String, host: String, port: Int, token: Int) {
        guard let socket = try? dial(host: host, port: port) else {
            declineDial(token: token, user: user)
            return
        }
        defer { socket.close() }
        // A misbehaving peer only ever costs its own connection.
        try? socket.write(pierceFirewall(token))
        try? talkToPeer(user: user, socket: socket)
    }

    private func talkToPeer(user: String, socket: BlockingSocket) throws {
        while true {
            let size = try socket.readU32() - 4
            let code = try socket.readU32()
            guard (0...maxPeerMessage).contains(size) else { return }
            switch code {
            case peerSearchResponse:
                try addResults(try socket.read(size), user: user)
                if !hasActiveDownload(user) { return } // done with this peer: free the slot
            case peerTransferRequest:
                try onTransferRequest(user: user, reader: In(try socket.read(size)), socket: socket)
            case peerQueuePlace:
                let reader = In(try socket.read(size))
                let path = try reader.str()
                let place = try reader.u32()
                findDownload(user: user, path: path)?.say("Number \(place) in line")
            case peerUploadFailed:
                let path = try In(try socket.read(size)).str()
                findDownload(user: user, path: path)?.fail("The upload stopped. Tap to try again.")
            case peerUploadDenied:
                let reader = In(try socket.read(size))
                let path = try reader.str()
                let reason = readable(try reader.str())
                findDownload(user: user, path: path)?.fail("The uploader declined: \(reason)")
            default:
                try socket.discard(size)
            }
        }
    }

    private func findDownload(user: String, path: String) -> Download? {
        locked { workerDownloads.first { $0.active && $0.result.user == user && $0.result.path == path } }
    }

    // MARK: Searching

    func search(_ query: String) {
        let text = query.trimmed
        let now = Date()
        if text.isEmpty || now.timeIntervalSince(lastSearchAt) < 2 { return } // be gentle with a shared network
        lastSearchAt = now
        let token = Int.random(in: 1...Int(Int32.max))
        locked {
            lastUsed = now
            searchToken = token
            incoming.removeAll()
            incomingChanged = false
            searchUntil = now.addingTimeInterval(30)
        }
        results = []
        lastQuery = text
        searching = true
        background { [self] in
            guard connect() else {
                ui { self.searching = false }
                return
            }
            send(message(codeFileSearch) {
                $0.u32(token)
                $0.str(text)
            })
            // Answers trickle in from many peers: refresh in batches so the list doesn't thrash.
            while locked({ searchToken == token && Date() < searchUntil }) {
                Thread.sleep(forTimeInterval: 0.4)
                publishResults()
            }
            if locked({ searchToken == token }) {
                publishResults()
                ui { self.searching = false }
            }
        }
    }

    private func addResults(_ compressed: [UInt8], user: String) throws {
        let response = try parseSearchResponse(compressed, user: user)
        locked {
            guard response.token == searchToken else { return }
            for result in response.results {
                if incoming.count >= maxResults { return }
                // The network publishes phrases that must not appear in search results.
                let path = readable(result.path).lowercased()
                if !excludedPhrases.contains(where: { path.contains($0) }) {
                    incoming[result.key] = result
                    incomingChanged = true
                }
            }
        }
    }

    private func publishResults() {
        let sorted = locked { () -> [SearchResult]? in
            guard incomingChanged else { return nil }
            incomingChanged = false
            return incoming.values.sorted(by: bestFirst)
        }
        if let sorted { ui { self.results = sorted } }
    }

    // MARK: Downloading

    // shortcut: iOS suspends the app soon after it leaves the screen unless music is playing, which pauses downloads;
    // they resume from where they stopped when tapped again. Use a background URLSession-style helper if that matters.
    func download(_ files: [SearchResult]) {
        locked { lastUsed = Date() }
        // A whole album from one person shares one connection: the protocol allows only one per peer.
        for user in Set(files.map(\.user)) {
            var batch = [Download]()
            for result in files where result.user == user {
                let existing = downloads.first { $0.result.key == result.key }
                if let existing, existing.active || existing.stage == .done { continue }
                if let existing { remove(existing) }
                let added = Download(result: result)
                downloads.insert(added, at: 0)
                locked { workerDownloads.insert(added, at: 0) }
                batch.append(added)
            }
            if !batch.isEmpty { background { [self] in requestFiles(batch) } }
        }
    }

    func cancel(_ download: Download) {
        download.cancel()
        remove(download)
        try? FileManager.default.removeItem(at: partFile(download.result))
    }

    private func remove(_ download: Download) {
        downloads.removeAll { $0 === download }
        locked { workerDownloads.removeAll { $0 === download } }
    }

    private func requestFiles(_ batch: [Download]) {
        func failAll(_ reason: String) { batch.forEach { $0.fail(reason) } }
        let user = batch[0].result.user
        guard connect() else { return failAll("Couldn't reach the network. Tap to try again.") }
        let waiter = AddressWaiter()
        locked { addressWaiters[user] = waiter }
        send(message(codePeerAddress) { $0.raw(user) })
        _ = waiter.signal.wait(timeout: .now() + 10)
        locked {
            if addressWaiters[user] === waiter { addressWaiters.removeValue(forKey: user) }
        }
        guard let address = waiter.address else { return failAll("The uploader is offline. Tap to try again.") }
        guard let socket = try? dial(host: address.host, port: address.port) else {
            return failAll("Couldn't reach the uploader. Tap to try again.")
        }
        defer { socket.close() }
        // If the line goes quiet the peer can still start the transfer later by asking the server to have us dial.
        do {
            try socket.write(peerInit(locked { myName }))
            for download in batch {
                try socket.write(message(peerQueueUpload) { $0.raw(download.result.path) })
                try socket.write(message(peerQueuePlaceRequest) { $0.raw(download.result.path) })
                if download.isConnecting { download.move(to: .queued) }
            }
            try talkToPeer(user: user, socket: socket)
        } catch {
            // see above: the transfer can still arrive by another route
        }
    }

    private func onTransferRequest(user: String, reader: In, socket: BlockingSocket) throws {
        let direction = try reader.u32()
        let token = try reader.u32()
        let path = try reader.str()
        if direction == 1, let download = findDownload(user: user, path: path) {
            let size = try reader.u64()
            if (1...maxFileBytes).contains(size) {
                download.setTotal(size)
                locked { transfers[token] = download }
                try socket.write(message(peerTransferResponse) {
                    $0.u32(token)
                    $0.u8(1)
                })
                return
            }
        }
        try socket.write(message(peerTransferResponse) {
            $0.u32(token)
            $0.u8(0)
            $0.str("Cancelled")
        })
    }

    private func partFile(_ result: SearchResult) -> URL {
        Files.partials.appendingPathComponent("\(md5(result.key)).part")
    }

    private func receiveFile(user: String, host: String, port: Int, dialToken: Int) {
        guard let socket = try? dial(host: host, port: port) else {
            declineDial(token: dialToken, user: user)
            return
        }
        defer { socket.close() }
        var current: Download?
        do {
            socket.setTimeout(seconds: 30)
            try socket.write(pierceFirewall(dialToken))
            let token = try socket.readU32()
            // Only a transfer we agreed to, from the person we agreed it with, gets to write anything.
            guard let download = locked({ transfers.removeValue(forKey: token) }), download.active, download.result.user == user else { return }
            current = download
            let part = partFile(download.result)
            var offset = fileSize(part)
            if offset > download.size {
                try? FileManager.default.removeItem(at: part)
                offset = 0
            }
            // Anything already here from an interrupted attempt is kept.
            try socket.write(Out().u64(offset).bytes)
            download.move(to: .downloading)
            download.progress(offset)
            if !FileManager.default.fileExists(atPath: part.path) { FileManager.default.createFile(atPath: part.path, contents: nil) }
            let file = try FileHandle(forWritingTo: part)
            defer { try? file.close() }
            try file.seekToEnd()
            try copy(from: socket, to: file, download: download, offset: offset)
            if !download.cancelled { saveToLibrary(download, part: part) }
        } catch {
            current?.fail("The connection dropped. Tap to resume.")
        }
    }

    private func fileSize(_ url: URL) -> Int64 {
        ((try? FileManager.default.attributesOfItem(atPath: url.path))?[.size] as? NSNumber)?.int64Value ?? 0
    }

    private func copy(from socket: BlockingSocket, to file: FileHandle, download: Download, offset: Int64) throws {
        var chunk = [UInt8](repeating: 0, count: 64 * 1024)
        var got = offset
        var lastUpdate = Date.distantPast
        let total = download.size
        // Stops at the agreed size, whatever the peer tries to send.
        while got < total && !download.cancelled {
            let wanted = Int(min(Int64(chunk.count), total - got))
            let count = try chunk.withUnsafeMutableBytes { try socket.readSome(into: $0.baseAddress!, limit: wanted) }
            try file.write(contentsOf: Data(chunk[0..<count]))
            got += Int64(count)
            let now = Date()
            if now.timeIntervalSince(lastUpdate) > 0.15 {
                download.progress(got)
                lastUpdate = now
            }
        }
    }

    private func saveToLibrary(_ download: Download, part: URL) {
        guard let name = safeAudioFileName(download.result.path) else {
            return download.fail("That file can't be saved.")
        }
        do {
            // The name is whatever the sender says it is, so look at what the file really contains before keeping it.
            let reader = try FileHandle(forReadingFrom: part)
            let header = try reader.read(upToCount: 12) ?? Data()
            try reader.close()
            if !looksLikeAudio(Array(header)) {
                try? FileManager.default.removeItem(at: part)
                return download.fail("That file isn't really music, so it wasn't saved.")
            }
            let target = Files.availableName(for: name, in: Files.music)
            try FileManager.default.moveItem(at: part, to: target)
            download.progress(download.size)
            download.move(to: .done)
            ui { MusicLibrary.shared.reload() }
        } catch {
            download.fail("Couldn't save the file. Is the phone full?")
        }
    }
}
