import AVFoundation
import CryptoKit
import Darwin
import Foundation
import Network
import Observation

/*
 * The Online tab: a client for the Soulseek peer-to-peer network, written from the community protocol documentation at
 * https://nicotine-plus.org/doc/SLSKPROTOCOL.html
 *
 * It is outbound only. There is no listening socket, so nothing on the internet can open a connection to the phone;
 * peers reach us by asking the server to tell us to dial them, the same path every firewalled client uses.
 * Nothing is shared unless the person turns sharing on, and then only what Kiku itself downloaded.
 */

// The documentation reserves major version 177 for new clients; never reuse another client's numbers.
private let clientMajor = 177
private let clientMinor = 19273

private let maxServerMessage = 16 << 20
private let maxPeerMessage = 4 << 20
private let maxSmallMessage = 64 << 10
private let maxResults = 400
private let maxUploadQueue = 20
private let maxUploadsPerPerson = 5
private let maxUploadSeconds: TimeInterval = 30 * 60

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
private let codePossibleParents = 102
private let codeSendUploadSpeed = 121
private let codeBranchLevel = 126
private let codeBranchRoot = 127
private let codeResetDistributed = 130
private let codeExcludedPhrases = 160
private let codeCantConnect = 1001

private let peerGetSharedList = 4
private let peerSharedList = 5
private let peerSearchResponse = 9
private let peerUserInfoRequest = 15
private let peerUserInfo = 16
private let peerFolderRequest = 36
private let peerFolderContents = 37
private let peerTransferRequest = 40
private let peerTransferResponse = 41
private let peerQueueUpload = 43
private let peerQueuePlace = 44
private let peerUploadFailed = 46
private let peerUploadDenied = 50
private let peerQueuePlaceRequest = 51

private let distribSearch = 3
private let distribBranchLevel = 4
private let distribBranchRoot = 5

private func message(_ code: Int, _ body: (Out) -> Void = { _ in }) -> [UInt8] {
    let payload = Out().u32(code)
    body(payload)
    return Out().u32(payload.bytes.count).bytes + payload.bytes
}

private func pierceFirewall(_ token: Int) -> [UInt8] { Out().u32(5).u8(0).u32(token).bytes }

private func peerInit(_ user: String, kind: String = "P") -> [UInt8] {
    let payload = Out().u8(1).str(user).str(kind).u32(0).bytes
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
    private let writing = NSLock() // two threads can answer on one connection; their messages mustn't interleave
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
        writing.lock()
        defer { writing.unlock() }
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
    let id: String
    let others: [SearchResult]
    /// Whose copy this is. It changes if that person can't send it and someone else has the song.
    private(set) var result: SearchResult
    /// Every copy asked for so far, so the screen can follow the download and nobody gets asked twice.
    private(set) var tried: Set<String>
    private(set) var stage = Stage.connecting
    private(set) var note: String?
    private(set) var received: Int64 = 0
    private(set) var total: Int64

    private let lock = NSLock()
    @ObservationIgnored private var workerStage = Stage.connecting
    @ObservationIgnored private var workerTotal: Int64
    @ObservationIgnored private var workerCancelled = false
    @ObservationIgnored private var workerResult: SearchResult
    @ObservationIgnored private var workerTried: Set<String>
    @ObservationIgnored private var workerHeardBack = false
    @ObservationIgnored private var workerRefused = false

    init(result: SearchResult, others: [SearchResult] = []) {
        id = result.key
        self.others = others
        self.result = result
        workerResult = result
        tried = [result.key]
        workerTried = [result.key]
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
    var isQueued: Bool { locked { workerStage == .queued } }
    var size: Int64 { locked { workerTotal } }
    /// The copy the worker threads are fetching. `result` catches up on the main thread.
    var source: SearchResult { locked { workerResult } }
    var heardBack: Bool { locked { workerHeardBack } }
    var refused: Bool { locked { workerRefused } }
    var triedCount: Int { locked { workerTried.count } }
    func hasTried(_ key: String) -> Bool { locked { workerTried.contains(key) } }
    func markHeardBack() { locked { workerHeardBack = true } }
    func markRefused() { locked { workerRefused = true } }

    /// Moves on to someone else's copy of the same song.
    func switchTo(_ next: SearchResult) {
        locked {
            workerResult = next
            workerTried.insert(next.key)
            workerHeardBack = false
            workerTotal = next.size
            workerStage = .connecting
        }
        DispatchQueue.main.async {
            self.result = next
            self.tried.insert(next.key)
            self.total = next.size
            self.received = 0
            self.stage = .connecting
            self.note = "Trying another source…"
        }
    }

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
    /// What Kiku searched for as well, when nothing had every word.
    private(set) var alsoTried: String?
    private(set) var downloads = [Download]()
    /// The person's choice. Off until they turn it on, and it only runs on a connection without data charges.
    private(set) var sharing = false
    /// False while sharing is switched on but waiting for Wi-Fi.
    private(set) var shareRunning = false
    private(set) var sharedCount = 0
    private(set) var sendingNow: String?

    /// An answer any number of threads can wait for.
    private final class Waiter<Value> {
        private let group = DispatchGroup()
        private let lock = NSLock()
        private var answered = false
        private var value: Value?

        init() { group.enter() }

        func finish(_ answer: Value?) {
            lock.lock()
            defer { lock.unlock() }
            if answered { return }
            answered = true
            value = answer
            group.leave()
        }

        func wait(seconds: Double) -> Value? {
            _ = group.wait(timeout: .now() + seconds)
            lock.lock()
            defer { lock.unlock() }
            return value
        }
    }

    private struct Upload {
        let user: String
        let file: SharedFile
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
    @ObservationIgnored private var addressWaiters = [String: Waiter<(host: String, port: Int)>]()
    @ObservationIgnored private var transfers = [Int: Download]()
    @ObservationIgnored private var incoming = [String: SearchResult]()
    @ObservationIgnored private var incomingChanged = false
    @ObservationIgnored private var searchToken = 0
    @ObservationIgnored private var retryToken = 0
    @ObservationIgnored private var searchUntil = Date.distantPast
    @ObservationIgnored private var workerDownloads = [Download]()
    @ObservationIgnored private var lastSearchAt = Date.distantPast
    @ObservationIgnored private var reconnecting = false
    /// A refused login won't fix itself, and taking the account back from another device isn't Kiku's call to make.
    @ObservationIgnored private var mayConnectAlone = true
    @ObservationIgnored private var sharingOn = false
    @ObservationIgnored private var cheapNetwork = false
    @ObservationIgnored private var workerShareRunning = false
    @ObservationIgnored private var announced = 0
    @ObservationIgnored private var index = [SharedFile]()
    @ObservationIgnored private var indexedAt = Date.distantPast
    @ObservationIgnored private var lastSpeed = 0
    @ObservationIgnored private var uploadQueue = [Upload]()
    @ObservationIgnored private var uploaderRunning = false
    @ObservationIgnored private var uploadReplies = [Int: Waiter<Bool>]()
    @ObservationIgnored private var uploadSocket: BlockingSocket?
    @ObservationIgnored private var parent: BlockingSocket?
    @ObservationIgnored private var parentTries = 0
    private let shareLock = NSLock()
    private let network = NWPathMonitor()

    /// Popular searches trigger hundreds of peers at once; past this limit the extras are simply declined.
    private let searchPeers: OperationQueue = {
        let queue = OperationQueue()
        queue.maxConcurrentOperationCount = 24
        return queue
    }()

    private init() {
        account = Secrets.load()?.user
        sharing = account != nil && UserDefaults.standard.bool(forKey: "share_on")
        sharingOn = sharing
    }

    /// Sharing pauses by itself on mobile data or Low Data Mode, and picks up again on Wi-Fi.
    func start() {
        network.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            let cheap = path.status == .satisfied && !path.isExpensive && !path.isConstrained
            if self.locked({ () -> Bool in
                self.cheapNetwork = cheap
                return self.sharingOn
            }) {
                self.background { self.syncShare() }
            }
        }
        network.start(queue: DispatchQueue(label: "kiku.network"))
    }

    private var sharingNow: Bool { locked { sharingOn && cheapNetwork } }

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
        switchSharing(false) // it was agreed to for this account: a new one gets asked again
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
                locked { mayConnectAlone = false }
                socket.close()
                return false
            }
            // We never accept connections, so this advertised port stays closed and peers fall back to asking us to dial.
            try socket.write(message(codeSetPort) { $0.u32(2234) })
            try socket.write(message(codeSetStatus) { $0.u32(2) })
            let shared = sharingNow ? shareIndex(fresh: true).count : 0
            locked { announced = shared }
            try socket.write(message(codeSharedCounts) {
                $0.u32(shared > 0 ? 1 : 0)
                $0.u32(shared)
            })
            try socket.write(message(codeHaveNoParent) { $0.u8(1) })
            try socket.write(message(codeAcceptChildren) { $0.u8(0) })
            locked {
                myName = user
                server = socket
                lastUsed = Date()
                mayConnectAlone = true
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
        #if DEBUG
        // With sharing on, a debug build would sign in by itself at launch. Without a test server it must never reach the real network.
        if !allowPrivatePeers { return nil }
        #endif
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
                if [codePeerAddress, codeConnectToPeer, codeExcludedPhrases, codePossibleParents, codeResetDistributed, codeFileSearch].contains(code) {
                    try handleServer(code: code, reader: In(try socket.read(size)))
                } else {
                    try socket.discard(size)
                }
            }
        } catch {
            // dropped connection: handled below
        }
        socket.close()
        let (wasCurrent, oldParent) = locked { () -> (Bool, BlockingSocket?) in
            let current = server === socket
            if current { server = nil }
            for waiter in addressWaiters.values { waiter.finish(nil) }
            addressWaiters.removeAll()
            if relogged { mayConnectAlone = false }
            return (current, parent)
        }
        oldParent?.close() // a new login starts the search tree over
        if wasCurrent { ui { self.link = relogged ? .signedInElsewhere : .offline } }
        if !relogged { stayConnected() }
    }

    /// Waiting downloads and sharing both depend on the server, the only way anyone can reach the phone.
    private func stayConnected() {
        let first = locked { () -> Bool in
            if reconnecting { return false }
            reconnecting = true
            return true
        }
        guard first else { return }
        defer { locked { reconnecting = false } }
        while locked({ server == nil && (workerDownloads.contains { $0.active } || (sharingOn && cheapNetwork && mayConnectAlone)) }) {
            Thread.sleep(forTimeInterval: 30)
            _ = connect()
        }
    }

    private func keepAlive(_ socket: BlockingSocket) {
        while locked({ server === socket }) {
            Thread.sleep(forTimeInterval: 60)
            let idle = locked { Date().timeIntervalSince(lastUsed) >= 10 * 60 && !workerDownloads.contains { $0.active } && !(sharingOn && cheapNetwork) }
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
            let found: (host: String, port: Int)? = port != 0 && mayDial(address) ? (dottedQuad(address), port) : nil
            waiter?.finish(found)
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
        case codePossibleParents:
            var offers = [(address: Int, port: Int)]()
            for _ in 0..<(try reader.count(minItemBytes: 12)) {
                _ = try reader.str()
                let address = try reader.u32()
                let port = try reader.u32()
                offers.append((address, port))
            }
            if sharingNow && locked({ parent == nil }) { tryParents(Array(offers.prefix(10))) }
        case codeResetDistributed:
            locked { parent }?.close()
        case codeFileSearch:
            let user = try reader.str()
            let token = try reader.u32()
            onNetworkSearch(user: user, token: token, query: try reader.str())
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
        locked { workerDownloads.contains { $0.active && $0.source.user == user } }
    }

    /// The server says a peer wants to reach us. We only dial for a search or download of ours, or when sharing is on.
    private func onDialRequest(user: String, kind: String, address: Int, port: Int, token: Int) {
        let forDownload = hasActiveDownload(user)
        let host = dottedQuad(address)
        if !mayDial(address) {
            declineDial(token: token, user: user)
        } else if kind == "F" && forDownload {
            background { [self] in receiveFile(user: user, host: host, port: port, dialToken: token) }
        } else if kind == "P" && forDownload {
            background { [self] in answerPeer(user: user, host: host, port: port, token: token) }
        } else if kind == "P" && (locked({ Date() < searchUntil }) || sharingNow) && searchPeers.operationCount < 88 {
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
            // Only search results are ever big. Setting aside megabytes for anything else, on a stranger's say-so, would be a free way to exhaust memory.
            if size > maxSmallMessage && code != peerSearchResponse {
                try socket.discard(size)
                continue
            }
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
                if let download = findDownload(user: user, path: path) {
                    download.markHeardBack()
                    download.say("Number \(place) in line")
                }
            case peerUploadFailed:
                let path = try In(try socket.read(size)).str()
                if let download = findDownload(user: user, path: path) { moveOn(download, reason: "The upload stopped. Tap to try again.") }
            case peerUploadDenied:
                let reader = In(try socket.read(size))
                let path = try reader.str()
                let reason = readable(try reader.str())
                if let download = findDownload(user: user, path: path) {
                    download.markRefused()
                    moveOn(download, reason: "The uploader declined: \(reason)")
                }
            case peerTransferResponse:
                let reader = In(try socket.read(size))
                let token = try reader.u32()
                let allowed = try reader.u8() != 0
                locked { uploadReplies[token] }?.finish(allowed)
            case peerGetSharedList:
                try socket.discard(size)
                if sharingNow { try socket.write(message(peerSharedList) { $0.blob(deflate(sharedListBody(self.shareIndex()))) }) }
            case peerFolderRequest:
                let reader = In(try socket.read(size))
                let token = try reader.u32()
                let folder = try reader.str()
                if sharingNow {
                    try socket.write(message(peerFolderContents) { $0.blob(deflate(folderContentsBody(token: token, folder: folder, files: self.shareIndex()))) })
                }
            case peerUserInfoRequest:
                try socket.discard(size)
                if sharingNow {
                    let (waiting, free) = locked { (uploadQueue.count, uploadSocket == nil) }
                    try socket.write(message(peerUserInfo) {
                        $0.str("")
                        $0.u8(0) // no picture
                        $0.u32(1)
                        $0.u32(waiting)
                        $0.u8(free ? 1 : 0)
                    })
                }
            case peerQueueUpload:
                try onQueueUpload(user: user, path: try In(try socket.read(size)).str(), socket: socket)
            case peerQueuePlaceRequest:
                let path = try In(try socket.read(size)).str()
                let place = locked { (uploadQueue.firstIndex { $0.user == user && $0.file.path == path } ?? -1) + 1 }
                if place > 0 {
                    try socket.write(message(peerQueuePlace) {
                        $0.raw(path)
                        $0.u32(place)
                    })
                }
            default:
                try socket.discard(size)
            }
        }
    }

    private func findDownload(user: String, path: String) -> Download? {
        locked {
            workerDownloads.first {
                let source = $0.source
                return $0.active && source.user == user && source.path == path
            }
        }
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
            retryToken = 0
            incoming.removeAll()
            incomingChanged = false
            searchUntil = now.addingTimeInterval(45) // some people's apps take a while to answer
        }
        results = []
        lastQuery = text
        alsoTried = nil
        searching = true
        let words = networkQuery(text)
        background { [self] in
            guard connect() else {
                ui { self.searching = false }
                return
            }
            send(message(codeFileSearch) {
                $0.u32(token)
                $0.str(words)
            })
            var retried = false
            // Answers trickle in from many peers: refresh in batches so the list doesn't thrash.
            while locked({ searchToken == token && Date() < searchUntil }) {
                Thread.sleep(forTimeInterval: 0.4)
                publishResults()
                if !retried && locked({ incoming.isEmpty }) && Date().timeIntervalSince(now) > 15 {
                    retried = true
                    if let fewer = fewerWords(words) {
                        let second = Int.random(in: 1...Int(Int32.max))
                        locked { retryToken = second }
                        ui { self.alsoTried = fewer }
                        send(message(codeFileSearch) {
                            $0.u32(second)
                            $0.str(fewer)
                        })
                    }
                }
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
            guard response.token == searchToken || (retryToken != 0 && response.token == retryToken) else { return }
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
                let existing = downloadOf(result)
                if let existing, existing.active || existing.stage == .done { continue }
                if let existing { remove(existing) }
                let added = Download(result: result, others: otherSources(result, all: results))
                downloads.insert(added, at: 0)
                locked { workerDownloads.insert(added, at: 0) }
                batch.append(added)
            }
            if !batch.isEmpty { background { [self] in requestFiles(batch) } }
        }
    }

    /// This copy's download, even if it has since moved on to someone else's copy.
    func downloadOf(_ result: SearchResult) -> Download? {
        downloads.first { $0.tried.contains(result.key) }
    }

    func cancel(_ download: Download) {
        download.cancel()
        remove(download)
        try? FileManager.default.removeItem(at: partFile(download.source))
    }

    /// One person not sending a song isn't the end of it: someone else usually has it. A nil `reason` means they've only
    /// gone quiet, which isn't a refusal, so with nobody else to ask it keeps waiting for them.
    private func moveOn(_ download: Download, reason: String?) {
        guard download.active else { return }
        let old = download.source
        let next = locked { () -> SearchResult? in
            // Results still arriving count too: more people may have answered since the download started.
            let candidates = otherSources(old, all: download.others + incoming.values.sorted(by: bestFirst))
            guard let next = candidates.first(where: { other in !workerDownloads.contains { $0.hasTried(other.key) } }) else { return nil }
            download.switchTo(next)
            return next
        }
        guard next != nil else {
            if let reason {
                let shareBack = download.refused && !locked({ sharingOn }) ? " Some people only send to those who share back: you can turn that on in Settings." : ""
                download.fail((download.triedCount > 1 ? "Nobody who has this could send it. Tap to try again." : reason) + shareBack)
            }
            return
        }
        try? FileManager.default.removeItem(at: partFile(old)) // half of one person's copy can't be finished from another's
        // shortcut: a whole album moving on opens one connection per song, not one per person; group them if peers object.
        background { [self] in requestFiles([download]) }
    }

    private func peerAddress(_ user: String) -> (host: String, port: Int)? {
        let (waiter, asking) = locked { () -> (Waiter<(host: String, port: Int)>, Bool) in
            if let waiting = addressWaiters[user] { return (waiting, false) }
            let fresh = Waiter<(host: String, port: Int)>()
            addressWaiters[user] = fresh
            return (fresh, true)
        }
        if asking { send(message(codePeerAddress) { $0.raw(user) }) }
        let address = waiter.wait(seconds: 10)
        locked {
            if addressWaiters[user] === waiter { addressWaiters.removeValue(forKey: user) }
        }
        return address
    }

    private func remove(_ download: Download) {
        downloads.removeAll { $0 === download }
        locked { workerDownloads.removeAll { $0 === download } }
    }

    private func requestFiles(_ batch: [Download]) {
        let user = batch[0].source.user
        // Our own connection is the problem here, so nobody else could send it either.
        guard connect() else { return batch.forEach { $0.fail("Couldn't reach the network. Tap to try again.") } }
        guard let address = peerAddress(user) else {
            return batch.forEach { moveOn($0, reason: "The uploader is offline. Tap to try again.") }
        }
        guard let socket = try? dial(host: address.host, port: address.port) else {
            return batch.forEach { moveOn($0, reason: "Couldn't reach the uploader. Tap to try again.") }
        }
        // If the line goes quiet the peer can still start the transfer later by asking the server to have us dial.
        do {
            try socket.write(peerInit(locked { myName }))
            for download in batch {
                let path = download.source.path
                try socket.write(message(peerQueueUpload) { $0.raw(path) })
                try socket.write(message(peerQueuePlaceRequest) { $0.raw(path) })
                if download.isConnecting { download.move(to: .queued) }
            }
            try talkToPeer(user: user, socket: socket)
        } catch {
            // see above: the transfer can still arrive by another route
        }
        socket.close()
        // Some people block others without a word. Silence isn't a refusal, but someone else may simply send it.
        for download in batch where download.isQueued && !download.heardBack && download.source.user == user {
            moveOn(download, reason: nil)
        }
    }

    private func onTransferRequest(user: String, reader: In, socket: BlockingSocket) throws {
        let direction = try reader.u32()
        let token = try reader.u32()
        let path = try reader.str()
        if direction == 1, let download = findDownload(user: user, path: path) {
            let size = try reader.u64()
            if (1...maxFileBytes).contains(size) {
                download.markHeardBack()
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
            guard let download = locked({ transfers.removeValue(forKey: token) }), download.active, download.source.user == user else { return }
            current = download
            let part = partFile(download.source)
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
        guard let name = safeAudioFileName(download.source.path) else {
            return download.fail("That file can't be saved.")
        }
        do {
            // The name is whatever the sender says it is, so look at what the file really contains before keeping it.
            let reader = try FileHandle(forReadingFrom: part)
            let header = try reader.read(upToCount: 12) ?? Data()
            try reader.close()
            // Apple's decoder goes by the name's extension, so it gets the file under its real one.
            let checked = part.deletingPathExtension().appendingPathExtension(name.afterLast("."))
            try? FileManager.default.removeItem(at: checked)
            try FileManager.default.moveItem(at: part, to: checked)
            if !looksLikeAudio(Array(header)) || !holdsRealAudio(checked) {
                try? FileManager.default.removeItem(at: checked)
                return moveOn(download, reason: "That file isn't really music, so it wasn't saved.")
            }
            let target = Files.availableName(for: name, in: Files.downloads)
            try FileManager.default.moveItem(at: checked, to: target)
            download.progress(download.size)
            download.move(to: .done)
            ui { MusicLibrary.shared.reload() }
            locked { indexedAt = .distantPast }
            if locked({ sharingOn }) { syncShare() }
        } catch {
            download.fail("Couldn't save the file. Is the phone full?")
        }
    }

    /// First bytes are easy to fake, so Apple's own decoder has to read real sound out of it too. This isn't a virus scan.
    private func holdsRealAudio(_ url: URL) -> Bool {
        guard let file = try? AVAudioFile(forReading: url), file.length > 0,
              let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: 4096) else { return false }
        return (try? file.read(into: buffer, frameCount: 4096)) != nil && buffer.frameLength > 0
    }

    // MARK: Sharing
    //
    // Still no listening socket: peers ask the server to have us dial them, and we dial out to deliver a file. So people
    // whose own connection accepts nothing can't receive from a phone, which is the price of keeping every door closed.
    // shortcut: iOS suspends Kiku off screen unless music is playing, so sharing stops then; nothing can fix that short of
    // another way of running in the background.

    func switchSharing(_ on: Bool) {
        sharing = on
        UserDefaults.standard.set(on, forKey: "share_on")
        locked {
            sharingOn = on
            indexedAt = .distantPast
        }
        background { [self] in syncShare() }
    }

    /// Brings what the network is told, and what's running, into line with the switch and the current connection.
    private func syncShare() {
        shareLock.lock()
        defer { shareLock.unlock() }
        let on = sharingNow
        let (wasRunning, mayConnect) = locked { (workerShareRunning, mayConnectAlone) }
        if !on && wasRunning {
            let (upload, oldParent) = locked { () -> (BlockingSocket?, BlockingSocket?) in
                uploadQueue.removeAll()
                return (uploadSocket, parent)
            }
            upload?.close()
            oldParent?.close()
        }
        locked { workerShareRunning = on }
        ui { self.shareRunning = on }
        if on && mayConnect && !connect() {
            background { [self] in stayConnected() }
            return
        }
        let count = on ? shareIndex().count : 0
        ui { self.sharedCount = count }
        let changed = locked { () -> Bool in
            defer { announced = count }
            return announced != count
        }
        if changed {
            send(message(codeSharedCounts) {
                $0.u32(count > 0 ? 1 : 0)
                $0.u32(count)
            })
        }
        if on && !wasRunning && locked({ parent == nil }) { send(message(codeHaveNoParent) { $0.u8(1) }) }
    }

    /// Only what Kiku itself downloaded, never the rest of the phone.
    private func shareIndex(fresh: Bool = false) -> [SharedFile] {
        let current = locked { () -> [SharedFile]? in fresh || Date().timeIntervalSince(indexedAt) > 60 ? nil : index }
        if let current { return current }
        let keys: [URLResourceKey] = [.fileSizeKey, .isRegularFileKey]
        let urls = (try? FileManager.default.contentsOfDirectory(at: Files.downloads, includingPropertiesForKeys: keys)) ?? []
        let files = urls
            .filter { audioExtensions.contains($0.pathExtension.lowercased()) }
            .compactMap { url -> SharedFile? in
                let values = try? url.resourceValues(forKeys: Set(keys))
                guard values?.isRegularFile == true, let size = values?.fileSize, size > 0 else { return nil }
                return SharedFile(url: url, size: Int64(size))
            }
            .sorted { $0.url.lastPathComponent < $1.url.lastPathComponent }
        locked {
            index = files
            indexedAt = Date()
        }
        return files
    }

    /// What a peer asks for is only ever compared with the list Kiku gave out. It's never opened as a path.
    private func onQueueUpload(user: String, path: String, socket: BlockingSocket) throws {
        let shared = sharingNow ? shareIndex().first { $0.path == path && FileManager.default.fileExists(atPath: $0.url.path) } : nil
        guard let shared else {
            return try socket.write(message(peerUploadDenied) {
                $0.raw(path)
                $0.str("File not shared.")
            })
        }
        let (place, startWorker) = locked { () -> (Int, Bool) in
            if let waiting = uploadQueue.firstIndex(where: { $0.user == user && $0.file.path == path }) { return (waiting + 1, false) }
            if uploadQueue.count >= maxUploadQueue || uploadQueue.filter({ $0.user == user }).count >= maxUploadsPerPerson { return (0, false) }
            uploadQueue.append(Upload(user: user, file: shared))
            let start = !uploaderRunning
            uploaderRunning = true
            return (uploadQueue.count, start)
        }
        if startWorker { background { [self] in runUploads() } }
        if place == 0 {
            try socket.write(message(peerUploadDenied) {
                $0.raw(path)
                $0.str("Too many files")
            })
        } else {
            try socket.write(message(peerQueuePlace) {
                $0.raw(path)
                $0.u32(place)
            })
        }
    }

    /// One at a time, however many people are waiting: this is a phone.
    private func runUploads() {
        while let next = locked({ () -> Upload? in
            if let first = uploadQueue.first { return first }
            uploaderRunning = false
            return nil
        }) {
            upload(next)
            locked {
                if let done = uploadQueue.firstIndex(where: { $0.user == next.user && $0.file.path == next.file.path }) { uploadQueue.remove(at: done) }
            }
        }
    }

    private func upload(_ item: Upload) {
        guard let address = peerAddress(item.user), let talk = try? dial(host: address.host, port: address.port) else { return }
        let token = Int.random(in: 1...Int(Int32.max))
        let answer = Waiter<Bool>()
        locked { uploadReplies[token] = answer }
        defer { locked { uploadReplies[token] = nil } }
        background { [self] in
            try? talkToPeer(user: item.user, socket: talk)
            talk.close()
        }
        do {
            try talk.write(peerInit(locked { myName }))
            try talk.write(message(peerTransferRequest) {
                $0.u32(1)
                $0.u32(token)
                $0.raw(item.file.path)
                $0.u64(item.file.size)
            })
            if answer.wait(seconds: 60) == true { try sendFile(item, address: address, token: token) }
        } catch {
            try? talk.write(message(peerUploadFailed) { $0.raw(item.file.path) })
        }
    }

    private func sendFile(_ item: Upload, address: (host: String, port: Int), token: Int) throws {
        let socket = try dial(host: address.host, port: address.port)
        locked { uploadSocket = socket }
        defer {
            locked { uploadSocket = nil }
            socket.close()
        }
        socket.setTimeout(seconds: 30)
        try socket.write(peerInit(locked { myName }, kind: "F"))
        try socket.write(Out().u32(token).bytes)
        let offset = try In(try socket.read(8)).u64()
        let size = item.file.size
        guard (0...size).contains(offset) else { throw SocketError.failed } // also the -1 that old clients send
        let file = try FileHandle(forReadingFrom: item.file.url)
        defer { try? file.close() }
        try file.seek(toOffset: UInt64(offset))
        let started = Date()
        ui { self.sendingNow = item.file.url.deletingPathExtension().lastPathComponent }
        defer { ui { self.sendingNow = nil } }
        var sent = offset
        while sent < size {
            if Date().timeIntervalSince(started) > maxUploadSeconds { throw SocketError.failed } // one person can't hold the only slot
            guard let chunk = try file.read(upToCount: Int(min(64 * 1024, size - sent))), !chunk.isEmpty else { throw SocketError.failed }
            try socket.write([UInt8](chunk))
            sent += Int64(chunk.count)
        }
        let speed = Int(Double(size - offset) / max(Date().timeIntervalSince(started), 1))
        locked { lastSpeed = speed }
        send(message(codeSendUploadSpeed) { $0.u32(speed) })
        _ = try? socket.read(1) // the downloader closes first once it has everything
    }

    /// Joins the network's search tree as a leaf, so searches can find what's shared. The first offer to send a search stays.
    private func tryParents(_ offers: [(address: Int, port: Int)]) {
        let starting = locked { () -> Bool in
            guard parentTries == 0 else { return false }
            parentTries = offers.count
            return true
        }
        guard starting else { return }
        for offer in offers {
            background { [self] in
                listenToParent(address: offer.address, port: offer.port)
                let nobody = locked { () -> Bool in
                    parentTries -= 1
                    return parentTries == 0 && parent == nil
                }
                if nobody && sharingNow {
                    Thread.sleep(forTimeInterval: 60) // nobody stayed: ask for more, gently
                    send(message(codeHaveNoParent) { $0.u8(1) })
                }
            }
        }
    }

    private func listenToParent(address: Int, port: Int) {
        guard mayDial(address), let socket = try? dial(host: dottedQuad(address), port: port) else { return }
        defer {
            socket.close()
            let wasParent = locked { () -> Bool in
                guard parent === socket else { return false }
                parent = nil
                return true
            }
            if wasParent {
                send(message(codeHaveNoParent) { $0.u8(1) })
                send(message(codeBranchRoot) { $0.str(self.locked { self.myName }) })
                send(message(codeBranchLevel) { $0.u32(0) })
            }
        }
        var level = -1
        var root: String?
        do {
            try socket.write(peerInit(locked { myName }, kind: "D"))
            while locked({ workerShareRunning && (parent == nil || parent === socket) }) {
                let size = try socket.readU32()
                guard (1...maxPeerMessage).contains(size) else { return }
                let reader = In(try socket.read(size))
                switch try reader.u8() {
                case distribBranchLevel:
                    level = try reader.u32()
                case distribBranchRoot:
                    root = try reader.str()
                case distribSearch:
                    _ = try reader.u32()
                    let user = try reader.str()
                    let token = try reader.u32()
                    let query = try reader.str()
                    if adoptParent(socket, level: level, root: root) { onNetworkSearch(user: user, token: token, query: query) }
                default:
                    break
                }
            }
        } catch {
            // the parent left: the defer above asks for another
        }
    }

    private func adoptParent(_ socket: BlockingSocket, level: Int, root: String?) -> Bool {
        let (isParent, isNew) = locked { () -> (Bool, Bool) in
            if let parent { return (parent === socket, false) }
            guard level >= 0, root != nil else { return (false, false) }
            parent = socket
            return (true, true)
        }
        if isNew, let root {
            socket.setTimeout(seconds: 5 * 60)
            send(message(codeHaveNoParent) { $0.u8(0) })
            send(message(codeBranchRoot) { $0.raw(root) })
            send(message(codeBranchLevel) { $0.u32(level + 1) })
        }
        return isParent
    }

    private func onNetworkSearch(user: String, token: Int, query: String) {
        let (running, me, phrases) = locked { (workerShareRunning, myName, excludedPhrases) }
        guard running, user != me else { return }
        let search = NetworkSearch(readable(query))
        let hits = Array(shareIndex().lazy.filter { file in
            search.matches(file.words) && !phrases.contains { file.url.lastPathComponent.lowercased().contains($0) }
        }.prefix(maxResultsPerPeer))
        // Too busy: past this limit a search simply goes unanswered.
        guard !hits.isEmpty, searchPeers.operationCount < 88 else { return }
        searchPeers.addOperation { [self] in sendResults(user: user, token: token, hits: hits) }
    }

    private func sendResults(user: String, token: Int, hits: [SharedFile]) {
        guard let address = peerAddress(user), let socket = try? dial(host: address.host, port: address.port) else { return }
        defer { socket.close() }
        let (me, waiting, speed) = locked { (myName, uploadQueue.count, lastSpeed) }
        let answer = searchResultBody(me: me, token: token, files: hits, slotFree: waiting == 0, speed: speed, queue: waiting)
        try? socket.write(peerInit(me))
        try? socket.write(message(peerSearchResponse) { $0.blob(deflate(answer)) })
        try? talkToPeer(user: user, socket: socket) // they often ask for the file straight away, on this same connection
    }
}
